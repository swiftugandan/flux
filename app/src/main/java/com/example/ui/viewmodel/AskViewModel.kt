package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AssistantModeEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.FluxDatabase
import com.example.data.local.FxEventEntity
import com.example.data.local.TurnEntity
import com.example.di.FluxContainer
import com.example.fx.FxApprovalDecision
import com.example.fx.FxApprovalRequest
import com.example.fx.FxRichCard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

data class PendingAttachment(
    val imagePath: String? = null,
    val documentName: String? = null,
    val documentPreview: String? = null
)

data class MagicActivityStep(
    val label: String,
    val isError: Boolean = false
)

data class MagicTurnUi(
    val turnId: String,
    val promptText: String,
    val attachmentPath: String?,
    val attachmentType: String?,
    val attachmentName: String?,
    val assistantText: String,
    val richCards: List<FxRichCard>,
    val activitySteps: List<MagicActivityStep>,
    val status: String, // RUNNING, AWAITING_APPROVAL, COMPLETED, INTERRUPTED, FAILED
    val errorMessage: String?
)

data class AskUiState(
    val activeConversationId: String = "",
    val conversations: List<ConversationEntity> = emptyList(),
    val interruptedConversation: ConversationEntity? = null,
    val modes: List<AssistantModeEntity> = FluxDatabase.builtInModes,
    val activeMode: AssistantModeEntity = FluxDatabase.builtInModes.first(),
    val turns: List<MagicTurnUi> = emptyList(),
    val isRunning: Boolean = false,
    val liveNarration: String = "",
    val liveStreamingText: String = "",
    val pendingApproval: FxApprovalRequest? = null,
    val pendingAttachment: PendingAttachment? = null,
    val showSubtleActivityDetails: Boolean = false,
    val customEngineActive: Boolean = false,
    val customEngineLabel: String = "",
    val snackbarMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class AskViewModel(private val container: FluxContainer) : ViewModel() {

    private val dao = container.dao
    private val engine = container.engine
    private val preferences = container.preferences
    private val fileManager = container.fileManager

    private val _activeConversationId = MutableStateFlow(newConversationId())
    private val _pendingAttachment = MutableStateFlow<PendingAttachment?>(null)
    private val _snackbarMessage = MutableStateFlow<String?>(null)

    private val turnsFlow = _activeConversationId.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else dao.observeTurnsForConversation(id)
    }

    private val eventsFlow = _activeConversationId.flatMapLatest { id ->
        if (id.isBlank()) flowOf(emptyList()) else dao.observeEventsForConversation(id)
    }

    val uiState: StateFlow<AskUiState> = combine(
        combine(
            _activeConversationId,
            dao.observeConversations(),
            dao.observeModes(),
            preferences.settingsFlow
        ) { convId, conversations, modes, settings ->
            Quad(convId, conversations, modes.ifEmpty { FluxDatabase.builtInModes }, settings)
        },
        combine(
            turnsFlow,
            eventsFlow,
            engine.liveState,
            _pendingAttachment,
            _snackbarMessage
        ) { turns, events, live, attachment, snackbar ->
            Quint(turns, events, live, attachment, snackbar)
        }
    ) { left, right ->
        val (convId, conversations, modes, settings) = left
        val (turns, events, live, attachment, snackbar) = right

        val activeMode = modes.firstOrNull { it.id == settings.activeModeId } ?: modes.first()
        val isCurrentConvRunning = live.isRunning && live.activeConversationId == convId
        val mappedTurns = mapTurnsToMagicUi(turns, events)
        val interrupted = conversations.firstOrNull {
            it.status == "INTERRUPTED" && it.id != convId
        }

        AskUiState(
            activeConversationId = convId,
            conversations = conversations,
            interruptedConversation = interrupted,
            modes = modes,
            activeMode = activeMode,
            turns = mappedTurns,
            isRunning = isCurrentConvRunning,
            liveNarration = if (isCurrentConvRunning) live.narration else "",
            liveStreamingText = if (isCurrentConvRunning) live.streamingText else "",
            pendingApproval = if (isCurrentConvRunning) live.pendingApproval else null,
            pendingAttachment = attachment,
            showSubtleActivityDetails = settings.showSubtleActivityDetails,
            customEngineActive = settings.customEngine.enabled,
            customEngineLabel = settings.customEngine.label,
            snackbarMessage = snackbar
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AskUiState(activeConversationId = _activeConversationId.value)
    )

    fun sendPrompt(rawText: String) {
        val text = rawText.trim()
        val attachment = _pendingAttachment.value
        if (text.isEmpty() && attachment == null) return

        val state = uiState.value
        if (state.isRunning) {
            if (text.isNotEmpty()) {
                engine.steerActiveTurn(text)
            }
            return
        }

        _pendingAttachment.value = null
        engine.sendTurn(
            conversationId = state.activeConversationId,
            mode = state.activeMode,
            promptText = text,
            attachmentImagePath = attachment?.imagePath,
            attachmentDocumentName = attachment?.documentName,
            documentTextPreview = attachment?.documentPreview
        )
    }

    fun resumeInterruptedTurn(turnId: String) {
        val state = uiState.value
        engine.resumeInterruptedTurn(
            conversationId = state.activeConversationId,
            turnId = turnId,
            mode = state.activeMode
        )
    }

    fun stopActiveTurn() {
        engine.abortActiveTurn()
    }

    fun resolveApproval(decision: FxApprovalDecision) {
        engine.resolveApproval(decision)
    }

    fun selectMode(modeId: String) {
        viewModelScope.launch {
            preferences.setActiveMode(modeId)
        }
    }

    fun selectConversation(conversationId: String) {
        _pendingAttachment.value = null
        _activeConversationId.value = conversationId
    }

    fun startNewConversation() {
        _pendingAttachment.value = null
        _activeConversationId.value = newConversationId()
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            dao.deleteCheckpointsForConversation(conversationId)
            dao.deleteEventsForConversation(conversationId)
            dao.deleteTurnsForConversation(conversationId)
            dao.deleteConversation(conversationId)
            if (_activeConversationId.value == conversationId) {
                _activeConversationId.value = newConversationId()
            }
        }
    }

    fun attachPhoto(uri: Uri) {
        viewModelScope.launch {
            fileManager.cachePhotoFromUri(uri)
                .onSuccess { path ->
                    _pendingAttachment.value = PendingAttachment(imagePath = path)
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Couldn't load that photo."
                }
        }
    }

    fun attachDocument(uri: Uri) {
        viewModelScope.launch {
            fileManager.importDocumentFromUri(uri)
                .onSuccess { doc ->
                    _pendingAttachment.value = PendingAttachment(
                        documentName = doc.fileName,
                        documentPreview = doc.textPreview
                    )
                    _snackbarMessage.value = "Added '${doc.fileName}' to your message."
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Couldn't read that document."
                }
        }
    }

    fun saveInteractiveHtml(title: String, html: String) {
        viewModelScope.launch {
            val slug = title.lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .ifBlank { "interactive-visual" }
                .take(40)
            val fileName = "$slug.html"
            fileManager.writeFile(fileName, html)
            _snackbarMessage.value = "Saved '$fileName' to Library."
        }
    }

    fun exportConversationTranscript(
        conversationId: String,
        onReady: (title: String, transcript: String) -> Unit
    ) {
        viewModelScope.launch {
            val conv = dao.getConversation(conversationId) ?: return@launch
            val turns = dao.getAllTurnsOnce().filter { it.conversationId == conversationId }
            val transcript = buildString {
                appendLine(conv.title)
                appendLine("─".repeat(24))
                appendLine()
                for (turn in turns) {
                    if (turn.promptText.isNotBlank()) {
                        appendLine("You:")
                        appendLine(turn.promptText)
                        appendLine()
                    }
                    val texts = dao.getEventsForTurnOnce(turn.id)
                        .filter { it.eventType == "TEXT_COMPLETE" }
                        .mapNotNull { runCatching { JSONObject(it.payloadJson).optString("text").trim() }.getOrNull() }
                        .filter { it.isNotEmpty() }
                    if (texts.isNotEmpty()) {
                        appendLine("Flux:")
                        appendLine(texts.joinToString("\n\n"))
                        appendLine()
                    }
                }
            }.trim()
            onReady(conv.title, transcript.ifBlank { conv.title })
        }
    }

    fun clearPendingAttachment() {
        _pendingAttachment.value = null
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    private fun mapTurnsToMagicUi(
        turns: List<TurnEntity>,
        events: List<FxEventEntity>
    ): List<MagicTurnUi> {
        val eventsByTurn = events.groupBy { it.turnId }
        return turns.map { turn ->
            val turnEvents = eventsByTurn[turn.id].orEmpty()
            val textParts = mutableListOf<String>()
            val cards = mutableListOf<FxRichCard>()
            val steps = mutableListOf<MagicActivityStep>()

            turnEvents.forEach { ev ->
                val payload = runCatching { JSONObject(ev.payloadJson) }.getOrNull() ?: return@forEach
                when (ev.eventType) {
                    "TEXT_COMPLETE" -> {
                        val txt = payload.optString("text").trim()
                        if (txt.isNotEmpty()) textParts.add(txt)
                    }
                    "TOOL_RESULT" -> {
                        val narration = payload.optString("narration").trim()
                        val isError = payload.optBoolean("isError", false)
                        if (narration.isNotEmpty()) {
                            steps.add(MagicActivityStep(label = narration, isError = isError))
                        }
                        FxRichCard.fromJson(payload.optJSONObject("richCard"))?.let { cards.add(it) }
                    }
                    "STEER_INJECTED" -> {
                        val steerText = payload.optString("text").trim()
                        if (steerText.isNotEmpty()) {
                            steps.add(MagicActivityStep(label = "Guided: $steerText"))
                        }
                    }
                }
            }

            MagicTurnUi(
                turnId = turn.id,
                promptText = turn.promptText,
                attachmentPath = turn.attachmentPath,
                attachmentType = turn.attachmentType,
                attachmentName = turn.attachmentName,
                assistantText = textParts.joinToString("\n\n"),
                richCards = cards,
                activitySteps = steps,
                status = turn.status,
                errorMessage = turn.errorMessage
            )
        }
    }

    private fun newConversationId(): String = "conv_${UUID.randomUUID().toString().take(12)}"

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
    private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    companion object {
        fun factory(container: FluxContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    AskViewModel(container) as T
            }
    }
}
