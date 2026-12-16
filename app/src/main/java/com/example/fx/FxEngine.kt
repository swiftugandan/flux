package com.example.fx

import android.util.Log
import com.example.data.local.AssistantModeEntity
import com.example.data.local.CapabilityTrustLevel
import com.example.data.local.ConversationEntity
import com.example.data.local.FluxDao
import com.example.data.local.FluxPreferences
import com.example.data.local.FxEventEntity
import com.example.data.local.TurnCheckpointEntity
import com.example.data.local.TurnEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

private const val TAG = "FxEngine"
private const val MAX_HISTORY_MESSAGES = 24
private const val HISTORY_EPOCH_STEP = 8

/**
 * Live transient execution telemetry observed by the UI's Magic Narrator.
 * Durable state always lives in Room (`conversations`, `turns`, `fx_events`, `turn_checkpoints`).
 */
data class FxLiveTurnState(
    val activeConversationId: String? = null,
    val activeTurnId: String? = null,
    val isRunning: Boolean = false,
    val narration: String = "",
    val streamingText: String = "",
    val pendingApproval: FxApprovalRequest? = null,
    val currentStep: Int = 0
)

/**
 * Pure Kotlin port of the `libfx` durable agent loop:
 * - Persists prompts & every turn step atomically to Room before/after execution.
 * - Streams live text deltas and tool activity without blocking the UI.
 * - Supports human-in-the-loop approval gates, mid-turn steering, cooperative aborts,
 *   and idempotency-aware recovery from interrupted checkpoints.
 */
class FxEngine(
    private val dao: FluxDao,
    private val preferences: FluxPreferences,
    private val tools: List<FxTool>,
    private val geminiProvider: FirebaseGeminiProvider = FirebaseGeminiProvider()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val toolsByName: Map<String, FxTool> = tools.associateBy { it.name }

    private val _liveState = MutableStateFlow(FxLiveTurnState())
    val liveState: StateFlow<FxLiveTurnState> = _liveState.asStateFlow()

    private val sessionAllowedTools = ConcurrentHashMap<String, MutableSet<String>>()
    private val steerQueue = ConcurrentLinkedQueue<String>()

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var pendingApprovalDeferred: CompletableDeferred<FxApprovalDecision>? = null

    fun registeredTools(): List<FxTool> = tools

    suspend fun initializeCrashRecovery() {
        dao.markStaleRunningTurnsInterrupted()
        dao.markStaleRunningConversationsInterrupted()
    }

    fun sendTurn(
        conversationId: String,
        mode: AssistantModeEntity,
        promptText: String,
        attachmentImagePath: String? = null,
        attachmentDocumentName: String? = null,
        documentTextPreview: String? = null,
        modelContextSuffix: String? = null
    ) {
        if (_liveState.value.isRunning) {
            // If Flux is already thinking, treat follow-up text as a gentle mid-turn steer
            if (promptText.isNotBlank()) {
                steerActiveTurn(promptText)
            }
            return
        }

        val turnId = "turn_${UUID.randomUUID().toString().take(12)}"
        activeJob = scope.launch {
            executeNewTurn(
                conversationId = conversationId,
                turnId = turnId,
                mode = mode,
                promptText = promptText,
                attachmentImagePath = attachmentImagePath,
                attachmentDocumentName = attachmentDocumentName,
                documentTextPreview = documentTextPreview,
                modelContextSuffix = modelContextSuffix
            )
        }
    }

    fun resumeInterruptedTurn(conversationId: String, turnId: String, mode: AssistantModeEntity) {
        if (_liveState.value.isRunning) return
        activeJob = scope.launch {
            executeResumeTurn(conversationId, turnId, mode)
        }
    }

    fun steerActiveTurn(guidance: String) {
        val cleaned = guidance.trim()
        if (cleaned.isEmpty()) return
        steerQueue.add(cleaned)
        val live = _liveState.value
        if (live.activeConversationId != null && live.activeTurnId != null) {
            scope.launch {
                appendEvent(
                    conversationId = live.activeConversationId,
                    turnId = live.activeTurnId,
                    stepIndex = live.currentStep,
                    type = "STEER_INJECTED",
                    payload = JSONObject().put("text", cleaned)
                )
            }
            _liveState.update { it.copy(narration = "Adjusting based on your note…") }
        }
    }

    fun resolveApproval(decision: FxApprovalDecision) {
        pendingApprovalDeferred?.complete(decision)
    }

    fun abortActiveTurn() {
        pendingApprovalDeferred?.complete(FxApprovalDecision.DENY)
        activeJob?.cancel()
    }

    private suspend fun executeNewTurn(
        conversationId: String,
        turnId: String,
        mode: AssistantModeEntity,
        promptText: String,
        attachmentImagePath: String?,
        attachmentDocumentName: String?,
        documentTextPreview: String?,
        modelContextSuffix: String?
    ) {
        steerQueue.clear()
        val now = System.currentTimeMillis()
        val existingConv = dao.getConversation(conversationId)
        val convTitle = if (existingConv == null || existingConv.title == "New conversation") {
            deriveFriendlyTitle(promptText, attachmentImagePath != null, attachmentDocumentName)
        } else {
            existingConv.title
        }

        dao.upsertConversation(
            (existingConv ?: ConversationEntity(
                id = conversationId,
                title = convTitle,
                modeId = mode.id,
                createdAt = now
            )).copy(
                title = convTitle,
                modeId = mode.id,
                status = "RUNNING",
                updatedAt = now
            )
        )

        val turn = TurnEntity(
            id = turnId,
            conversationId = conversationId,
            promptText = promptText,
            attachmentPath = attachmentImagePath,
            attachmentType = when {
                attachmentImagePath != null -> "image"
                attachmentDocumentName != null -> "document"
                else -> null
            },
            attachmentName = attachmentDocumentName,
            status = "RUNNING",
            currentStep = 0,
            startedAt = now
        )
        dao.upsertTurn(turn)

        appendEvent(
            conversationId = conversationId,
            turnId = turnId,
            stepIndex = 0,
            type = "TURN_STARTED",
            payload = JSONObject().apply {
                put("prompt", promptText)
                put("mode", mode.name)
            }
        )

        val historyMessages = buildConversationHistory(conversationId, excludeTurnId = turnId).toMutableList()
        val memoryContextBlock = buildDeterministicMemoryBlock()
        val enrichedPrompt = buildString {
            append(promptText.ifBlank {
                if (attachmentImagePath != null) "Please inspect this photo and tell me what stands out."
                else "Please help me with the attached document."
            })
            if (!attachmentDocumentName.isNullOrBlank() && !documentTextPreview.isNullOrBlank()) {
                append("\n\n[Attached document saved in workspace as '")
                append(attachmentDocumentName)
                append("'. Excerpt:]\n")
                append(documentTextPreview.take(4000))
            }
            if (!modelContextSuffix.isNullOrBlank()) {
                append("\n\n")
                append(modelContextSuffix.trim())
            }
            if (memoryContextBlock.isNotEmpty()) {
                append("\n\n")
                append(memoryContextBlock)
            }
        }
        historyMessages.add(FxMessage.User(text = enrichedPrompt, attachmentImagePath = attachmentImagePath))

        saveCheckpoint(
            turnId = turnId,
            conversationId = conversationId,
            stepIndex = 0,
            messages = historyMessages,
            pendingCalls = emptyList()
        )

        runAgentLoop(
            conversationId = conversationId,
            turnId = turnId,
            mode = mode,
            messages = historyMessages,
            startStep = 0,
            initialPendingCalls = emptyList(),
            attachmentImagePath = attachmentImagePath,
            attachmentDocumentName = attachmentDocumentName
        )
    }

    private suspend fun executeResumeTurn(
        conversationId: String,
        turnId: String,
        mode: AssistantModeEntity
    ) {
        steerQueue.clear()
        val turn = dao.getTurn(turnId) ?: return
        val checkpoint = dao.getCheckpoint(turnId)

        val messages = if (checkpoint != null) {
            FxMessage.listFromJson(checkpoint.serializedMessagesJson).toMutableList()
        } else {
            buildConversationHistory(conversationId, excludeTurnId = turnId).toMutableList().apply {
                add(FxMessage.User(text = turn.promptText, attachmentImagePath = turn.attachmentPath))
            }
        }

        val pendingCalls = mutableListOf<FxToolCall>()
        if (checkpoint != null) {
            val arr = runCatching { JSONArray(checkpoint.pendingToolCallsJson) }.getOrNull()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { pendingCalls.add(FxToolCall.fromJson(it)) }
                }
            }
        }

        dao.upsertTurn(turn.copy(status = "RUNNING", errorMessage = null))
        dao.getConversation(conversationId)?.let {
            dao.upsertConversation(it.copy(status = "RUNNING", updatedAt = System.currentTimeMillis()))
        }

        appendEvent(
            conversationId = conversationId,
            turnId = turnId,
            stepIndex = checkpoint?.stepIndex ?: turn.currentStep,
            type = "TURN_RESUMED",
            payload = JSONObject().put("fromStep", checkpoint?.stepIndex ?: turn.currentStep)
        )

        runAgentLoop(
            conversationId = conversationId,
            turnId = turnId,
            mode = mode,
            messages = messages,
            startStep = checkpoint?.stepIndex ?: turn.currentStep,
            initialPendingCalls = pendingCalls,
            attachmentImagePath = turn.attachmentPath,
            attachmentDocumentName = turn.attachmentName
        )
    }

    private suspend fun runAgentLoop(
        conversationId: String,
        turnId: String,
        mode: AssistantModeEntity,
        messages: MutableList<FxMessage>,
        startStep: Int,
        initialPendingCalls: List<FxToolCall>,
        attachmentImagePath: String?,
        attachmentDocumentName: String?
    ) {
        val settings = preferences.currentSettings()
        val provider: FxModelProvider = if (settings.customEngine.enabled) {
            OpenAiCompatibleProvider(settings.customEngine)
        } else {
            geminiProvider
        }

        // Deterministic tool order + immutable system instruction maximize KV-prefix cache hit rate
        val activeTools = tools
            .filter { tool -> effectivePolicy(tool, settings.capabilityPolicies) != CapabilityTrustLevel.DISABLED }
            .sortedBy { it.name }

        val stableSystemInstruction = buildStableSystemInstruction(mode)

        _liveState.value = FxLiveTurnState(
            activeConversationId = conversationId,
            activeTurnId = turnId,
            isRunning = true,
            narration = if (attachmentImagePath != null) "Looking closely at your photo…" else "Thinking…",
            streamingText = "",
            pendingApproval = null,
            currentStep = startStep
        )

        var step = startStep
        try {
            // If resuming from a checkpoint that had pending tool calls, finish them safely first!
            if (initialPendingCalls.isNotEmpty()) {
                executeToolBatch(
                    conversationId = conversationId,
                    turnId = turnId,
                    stepIndex = step,
                    calls = initialPendingCalls,
                    messages = messages,
                    policies = settings.capabilityPolicies,
                    isRecovery = true,
                    attachmentImagePath = attachmentImagePath,
                    attachmentDocumentName = attachmentDocumentName
                )
                step++
            }

            var completedNormally = false
            while (step < mode.maxSteps) {
                drainSteerQueueInto(messages)

                _liveState.update {
                    it.copy(
                        currentStep = step,
                        streamingText = "",
                        narration = if (step == 0 && attachmentImagePath != null) {
                            "Looking closely at your photo…"
                        } else if (step == 0) {
                            "Thinking…"
                        } else {
                            "Putting it all together…"
                        }
                    )
                }

                val stepStreamBuilder = StringBuilder()
                val stepResult = provider.streamStep(
                    systemInstruction = stableSystemInstruction,
                    messages = messages,
                    tools = activeTools,
                    onTextDelta = { delta ->
                        stepStreamBuilder.append(delta)
                        _liveState.update {
                            it.copy(
                                streamingText = stepStreamBuilder.toString(),
                                narration = ""
                            )
                        }
                    },
                    onFailover = { fallbackModel ->
                        // Reset partial buffer so failover never concatenates partial text from the timed-out attempt
                        stepStreamBuilder.clear()
                        appendEvent(
                            conversationId = conversationId,
                            turnId = turnId,
                            stepIndex = step,
                            type = "PROVIDER_FAILOVER",
                            payload = JSONObject().put("model", fallbackModel)
                        )
                        _liveState.update {
                            it.copy(
                                streamingText = "",
                                narration = "Switching to a faster lane…"
                            )
                        }
                    }
                )

                if (stepResult.usage.hasData) {
                    preferences.recordTokenUsage(stepResult.usage)
                }

                messages.add(
                    FxMessage.Assistant(
                        text = stepResult.text,
                        toolCalls = stepResult.toolCalls
                    )
                )

                if (stepResult.text.isNotBlank()) {
                    appendEvent(
                        conversationId = conversationId,
                        turnId = turnId,
                        stepIndex = step,
                        type = "TEXT_COMPLETE",
                        payload = JSONObject().apply {
                            put("text", stepResult.text)
                            put("model", stepResult.modelUsed)
                            if (stepResult.usage.hasData) {
                                put("promptTokens", stepResult.usage.promptTokens)
                                put("cachedPromptTokens", stepResult.usage.cachedPromptTokens)
                                put("outputTokens", stepResult.usage.outputTokens)
                            }
                        }
                    )
                }

                // Checkpoint before running tool calls so crash recovery knows exactly what was requested
                saveCheckpoint(
                    turnId = turnId,
                    conversationId = conversationId,
                    stepIndex = step,
                    messages = messages,
                    pendingCalls = stepResult.toolCalls
                )

                updateTurnProgress(conversationId, turnId, step + 1, "RUNNING")

                if (stepResult.toolCalls.isEmpty()) {
                    completeTurnCleanly(conversationId, turnId, step + 1)
                    completedNormally = true
                    break
                }

                // Execute requested tools with policy & gentle human-in-the-loop confirmation
                executeToolBatch(
                    conversationId = conversationId,
                    turnId = turnId,
                    stepIndex = step,
                    calls = stepResult.toolCalls,
                    messages = messages,
                    policies = settings.capabilityPolicies,
                    isRecovery = false,
                    attachmentImagePath = attachmentImagePath,
                    attachmentDocumentName = attachmentDocumentName
                )

                step++
            }

            if (!completedNormally) {
                // Reached maxSteps after a tool call — run one final tool-free synthesis step so the user always gets a warm closing reply
                _liveState.update { it.copy(streamingText = "", narration = "Wrapping up…") }
                val wrapBuilder = StringBuilder()
                val wrapResult = provider.streamStep(
                    systemInstruction = stableSystemInstruction,
                    messages = messages,
                    tools = emptyList(),
                    onTextDelta = { delta ->
                        wrapBuilder.append(delta)
                        _liveState.update { it.copy(streamingText = wrapBuilder.toString(), narration = "") }
                    },
                    onFailover = {
                        wrapBuilder.clear()
                        _liveState.update { it.copy(streamingText = "", narration = "Wrapping up…") }
                    }
                )
                if (wrapResult.usage.hasData) {
                    preferences.recordTokenUsage(wrapResult.usage)
                }
                if (wrapResult.text.isNotBlank()) {
                    appendEvent(
                        conversationId = conversationId,
                        turnId = turnId,
                        stepIndex = step,
                        type = "TEXT_COMPLETE",
                        payload = JSONObject().apply {
                            put("text", wrapResult.text)
                            put("model", wrapResult.modelUsed)
                            if (wrapResult.usage.hasData) {
                                put("promptTokens", wrapResult.usage.promptTokens)
                                put("cachedPromptTokens", wrapResult.usage.cachedPromptTokens)
                                put("outputTokens", wrapResult.usage.outputTokens)
                            }
                        }
                    )
                }
                completeTurnCleanly(conversationId, turnId, step + 1)
            }
        } catch (e: CancellationException) {
            Log.i(TAG, "Turn $turnId aborted by user")
            dao.getTurn(turnId)?.let {
                dao.upsertTurn(it.copy(status = "INTERRUPTED", errorMessage = null))
            }
            dao.getConversation(conversationId)?.let {
                dao.upsertConversation(it.copy(status = "INTERRUPTED", updatedAt = System.currentTimeMillis()))
            }
            appendEvent(
                conversationId = conversationId,
                turnId = turnId,
                stepIndex = step,
                type = "TURN_ABORTED",
                payload = JSONObject().put("reason", "Stopped by user")
            )
            throw e
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Turn $turnId timed out", e)
            val friendly = "That took longer than expected. Tap Continue to pick right back up."
            markTurnFailed(conversationId, turnId, step, friendly, recoverable = true)
        } catch (e: Exception) {
            Log.e(TAG, "Turn $turnId failed", e)
            val raw = e.localizedMessage ?: "Something interrupted that request."
            markTurnFailed(conversationId, turnId, step, raw, recoverable = true)
        } finally {
            pendingApprovalDeferred = null
            _liveState.value = FxLiveTurnState()
        }
    }

    private suspend fun executeToolBatch(
        conversationId: String,
        turnId: String,
        stepIndex: Int,
        calls: List<FxToolCall>,
        messages: MutableList<FxMessage>,
        policies: Map<String, CapabilityTrustLevel>,
        isRecovery: Boolean,
        attachmentImagePath: String?,
        attachmentDocumentName: String?
    ) {
        val remaining = calls.toMutableList()
        for (call in calls) {
            val tool = toolsByName[call.name]
            val argsObj = runCatching { JSONObject(call.argsJson) }.getOrElse { JSONObject() }

            if (tool == null) {
                val errJson = JSONObject().put("error", "Capability '${call.name}' is not available.")
                messages.add(FxMessage.ToolResult(call.id, call.name, errJson.toString()))
                remaining.remove(call)
                continue
            }

            val policy = effectivePolicy(tool, policies)
            val sessionApproved = sessionAllowedTools[conversationId]?.contains(tool.name) == true
            val needsConfirmation = when {
                policy == CapabilityTrustLevel.DISABLED -> false
                isRecovery && !tool.idempotent -> true
                policy == CapabilityTrustLevel.ASK && !sessionApproved -> true
                else -> false
            }

            appendEvent(
                conversationId = conversationId,
                turnId = turnId,
                stepIndex = stepIndex,
                type = "TOOL_CALL_REQUESTED",
                payload = JSONObject().apply {
                    put("callId", call.id)
                    put("toolName", tool.name)
                    put("friendlyTitle", tool.friendlyTitle)
                    put("narration", tool.activeNarration)
                    put("args", argsObj)
                }
            )

            if (policy == CapabilityTrustLevel.DISABLED) {
                val denied = JSONObject().put("status", "disabled").put(
                    "message",
                    "The user turned off '${tool.friendlyTitle}' in Settings."
                )
                messages.add(FxMessage.ToolResult(call.id, tool.name, denied.toString()))
                remaining.remove(call)
                continue
            }

            if (needsConfirmation) {
                updateTurnProgress(conversationId, turnId, stepIndex, "AWAITING_APPROVAL")
                val approvalReq = FxApprovalRequest(
                    callId = call.id,
                    toolName = tool.name,
                    friendlyTitle = tool.friendlyTitle,
                    promptMessage = if (isRecovery) {
                        "Resume and ${tool.approvalPrompt(argsObj).replaceFirstChar { it.lowercase() }}"
                    } else {
                        tool.approvalPrompt(argsObj)
                    },
                    detailPreview = summarizeArgsForHuman(argsObj)
                )

                val deferred = CompletableDeferred<FxApprovalDecision>()
                pendingApprovalDeferred = deferred
                _liveState.update {
                    it.copy(
                        narration = "Waiting for your go-ahead…",
                        pendingApproval = approvalReq
                    )
                }

                val decision = deferred.await()
                pendingApprovalDeferred = null
                _liveState.update { it.copy(pendingApproval = null) }
                updateTurnProgress(conversationId, turnId, stepIndex, "RUNNING")

                appendEvent(
                    conversationId = conversationId,
                    turnId = turnId,
                    stepIndex = stepIndex,
                    type = "TOOL_APPROVAL_RESOLVED",
                    payload = JSONObject().apply {
                        put("callId", call.id)
                        put("decision", decision.name)
                    }
                )

                if (decision == FxApprovalDecision.ALLOW_IN_SESSION) {
                    sessionAllowedTools.getOrPut(conversationId) { mutableSetOf() }.add(tool.name)
                } else if (decision == FxApprovalDecision.DENY) {
                    val deniedJson = JSONObject().apply {
                        put("status", "declined_by_user")
                        put("message", "The user chose not to allow this action right now.")
                    }
                    messages.add(FxMessage.ToolResult(call.id, tool.name, deniedJson.toString()))
                    appendEvent(
                        conversationId = conversationId,
                        turnId = turnId,
                        stepIndex = stepIndex,
                        type = "TOOL_RESULT",
                        payload = JSONObject().apply {
                            put("callId", call.id)
                            put("toolName", tool.name)
                            put("friendlyTitle", tool.friendlyTitle)
                            put("narration", "Skipped by you")
                            put("isError", false)
                        }
                    )
                    remaining.remove(call)
                    saveCheckpoint(turnId, conversationId, stepIndex, messages, remaining)
                    continue
                }
            }

            _liveState.update { it.copy(narration = tool.activeNarration) }

            val toolResult = try {
                tool.execute(
                    args = argsObj,
                    context = FxToolContext(
                        conversationId = conversationId,
                        turnId = turnId,
                        stepIndex = stepIndex,
                        attachmentImagePath = attachmentImagePath,
                        attachmentDocumentName = attachmentDocumentName,
                        onProgressNarration = { msg ->
                            if (msg.isNotBlank()) {
                                _liveState.update { it.copy(narration = msg) }
                            }
                        }
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Tool ${tool.name} failed", e)
                FxToolResult(
                    outputJson = JSONObject().put("error", e.localizedMessage ?: "Tool execution failed"),
                    isError = true
                )
            }

            messages.add(
                FxMessage.ToolResult(
                    callId = call.id,
                    toolName = tool.name,
                    outputJson = toolResult.outputJson.toString()
                )
            )

            appendEvent(
                conversationId = conversationId,
                turnId = turnId,
                stepIndex = stepIndex,
                type = "TOOL_RESULT",
                payload = JSONObject().apply {
                    put("callId", call.id)
                    put("toolName", tool.name)
                    put("friendlyTitle", tool.friendlyTitle)
                    put("narration", toolResult.completedNarration ?: tool.activeNarration.removeSuffix("…"))
                    put("isError", toolResult.isError)
                    toolResult.richCard?.let { put("richCard", it.toJson()) }
                }
            )

            remaining.remove(call)
            saveCheckpoint(turnId, conversationId, stepIndex, messages, remaining)
        }
    }

    private fun drainSteerQueueInto(messages: MutableList<FxMessage>) {
        val pending = mutableListOf<String>()
        while (true) {
            val next = steerQueue.poll() ?: break
            pending.add(next)
        }
        if (pending.isNotEmpty()) {
            messages.add(
                FxMessage.User(
                    text = "Quick update from me while you're working: ${pending.joinToString(" ")}"
                )
            )
        }
    }

    /**
     * Pure, byte-immutable system prompt for maximum implicit KV-prefix cache hits across
     * every step, turn, and conversation using this assistant mode.
     */
    private fun buildStableSystemInstruction(mode: AssistantModeEntity): String {
        return mode.systemInstructions.trim()
    }

    /**
     * Deterministically sorted personal memory block attached to the active user turn
     * (never inside the immutable system prompt, preventing global cache invalidation).
     */
    private suspend fun buildDeterministicMemoryBlock(): String {
        val memories = dao.getAllMemoryFactsOnce()
            .sortedBy { it.factKey.lowercase() }
            .take(15)
        if (memories.isEmpty()) return ""
        return buildString {
            append("[Personal context the user asked you to remember:\n")
            memories.forEach { m ->
                append("- ${m.factKey}: ${m.factValue}\n")
            }
            append("]")
        }
    }

    /**
     * Cache-friendly conversation history builder:
     * 1. Never re-uploads historical photo bitmaps (keeps vision tokens lean & prefix byte-identical).
     * 2. Uses epoch-aligned chunk trimming (drops blocks of 8 instead of a 1-by-1 sliding window)
     *    so long chats preserve an identical KV-cache prefix across consecutive turns.
     */
    private suspend fun buildConversationHistory(
        conversationId: String,
        excludeTurnId: String
    ): List<FxMessage> {
        val turns = dao.getAllTurnsOnce()
            .filter { it.conversationId == conversationId && it.id != excludeTurnId }
        val result = mutableListOf<FxMessage>()
        for (turn in turns) {
            val historicalUserText = buildString {
                if (turn.attachmentType == "image") {
                    append("[Photo shared earlier] ")
                } else if (turn.attachmentType == "document" && !turn.attachmentName.isNullOrBlank()) {
                    append("[Document shared: ${turn.attachmentName}] ")
                }
                append(turn.promptText)
            }.trim()
            if (historicalUserText.isNotEmpty()) {
                result.add(FxMessage.User(text = historicalUserText, attachmentImagePath = null))
            }
            val events = dao.getEventsForTurnOnce(turn.id)
            val actionNotes = events
                .filter { it.eventType == "TOOL_RESULT" }
                .mapNotNull { evt ->
                    runCatching {
                        val obj = JSONObject(evt.payloadJson)
                        val narration = obj.optString("narration").trim()
                        val isError = obj.optBoolean("isError", false)
                        if (narration.isNotBlank() && !isError) narration else null
                    }.getOrNull()
                }
            val assistantTexts = events
                .filter { it.eventType == "TEXT_COMPLETE" }
                .mapNotNull { runCatching { JSONObject(it.payloadJson).optString("text") }.getOrNull() }
                .filter { it.isNotBlank() }
            val combinedAssistant = buildString {
                if (actionNotes.isNotEmpty()) {
                    append("[Completed earlier: ")
                    append(actionNotes.distinct().take(4).joinToString("; "))
                    append("]")
                }
                if (assistantTexts.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append(assistantTexts.joinToString("\n\n"))
                }
            }
            if (combinedAssistant.isNotBlank()) {
                result.add(FxMessage.Assistant(text = combinedAssistant))
            }
        }
        return if (result.size > MAX_HISTORY_MESSAGES) {
            val dropCount =
                ((result.size - MAX_HISTORY_MESSAGES + HISTORY_EPOCH_STEP - 1) / HISTORY_EPOCH_STEP) *
                    HISTORY_EPOCH_STEP
            result.drop(dropCount)
        } else {
            result
        }
    }

    private suspend fun saveCheckpoint(
        turnId: String,
        conversationId: String,
        stepIndex: Int,
        messages: List<FxMessage>,
        pendingCalls: List<FxToolCall>
    ) {
        val callsArr = JSONArray().apply {
            pendingCalls.forEach { put(it.toJson()) }
        }
        dao.upsertCheckpoint(
            TurnCheckpointEntity(
                turnId = turnId,
                conversationId = conversationId,
                stepIndex = stepIndex,
                serializedMessagesJson = FxMessage.listToJson(messages),
                pendingToolCallsJson = callsArr.toString(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private suspend fun updateTurnProgress(
        conversationId: String,
        turnId: String,
        step: Int,
        status: String
    ) {
        dao.getTurn(turnId)?.let {
            dao.upsertTurn(it.copy(status = status, currentStep = step))
        }
        dao.getConversation(conversationId)?.let {
            dao.upsertConversation(it.copy(status = status, updatedAt = System.currentTimeMillis()))
        }
    }

    private suspend fun completeTurnCleanly(
        conversationId: String,
        turnId: String,
        totalSteps: Int
    ) {
        val completedAt = System.currentTimeMillis()
        dao.getTurn(turnId)?.let {
            dao.upsertTurn(
                it.copy(
                    status = "COMPLETED",
                    currentStep = totalSteps,
                    finishedAt = completedAt,
                    errorMessage = null
                )
            )
        }
        dao.getConversation(conversationId)?.let {
            dao.upsertConversation(
                it.copy(
                    status = "IDLE",
                    totalSteps = it.totalSteps + totalSteps,
                    updatedAt = completedAt
                )
            )
        }
        appendEvent(
            conversationId = conversationId,
            turnId = turnId,
            stepIndex = totalSteps,
            type = "TURN_COMPLETED",
            payload = JSONObject().put("steps", totalSteps)
        )
    }

    private suspend fun markTurnFailed(
        conversationId: String,
        turnId: String,
        step: Int,
        message: String,
        recoverable: Boolean
    ) {
        val status = if (recoverable) "INTERRUPTED" else "FAILED"
        dao.getTurn(turnId)?.let {
            dao.upsertTurn(it.copy(status = status, currentStep = step, errorMessage = message))
        }
        dao.getConversation(conversationId)?.let {
            dao.upsertConversation(it.copy(status = status, updatedAt = System.currentTimeMillis()))
        }
        appendEvent(
            conversationId = conversationId,
            turnId = turnId,
            stepIndex = step,
            type = "TURN_FAILED",
            payload = JSONObject().put("message", message)
        )
    }

    private suspend fun appendEvent(
        conversationId: String,
        turnId: String,
        stepIndex: Int,
        type: String,
        payload: JSONObject
    ) {
        dao.appendEvent(
            FxEventEntity(
                conversationId = conversationId,
                turnId = turnId,
                stepIndex = stepIndex,
                eventType = type,
                payloadJson = payload.toString(),
                timestamp = System.currentTimeMillis()
            )
        )
    }

    private fun effectivePolicy(
        tool: FxTool,
        overrides: Map<String, CapabilityTrustLevel>
    ): CapabilityTrustLevel {
        return overrides[tool.name] ?: overrides[tool.packId] ?: tool.defaultPolicy
    }

    private fun deriveFriendlyTitle(
        prompt: String,
        hasImage: Boolean,
        docName: String?
    ): String {
        val cleaned = prompt.trim().replace(Regex("\\s+"), " ")
        return when {
            cleaned.isNotEmpty() -> cleaned.take(44).let { if (cleaned.length > 44) "$it…" else it }
            hasImage -> "Photo analysis"
            !docName.isNullOrBlank() -> docName.take(40)
            else -> "New conversation"
        }
    }

    private fun summarizeArgsForHuman(args: JSONObject): String {
        val parts = mutableListOf<String>()
        val keys = args.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = args.optString(k).trim()
            if (v.isNotBlank()) {
                val niceKey = k.replace('_', ' ').replaceFirstChar { it.uppercase() }
                val preview = if (v.length > 90) "${v.take(90)}…" else v
                parts.add("$niceKey: $preview")
            }
        }
        return parts.joinToString("\n").ifBlank { "Ready to proceed." }
    }
}
