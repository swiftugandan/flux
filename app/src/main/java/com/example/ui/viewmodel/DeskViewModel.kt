package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AssistantModeEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.FluxDatabase
import com.example.data.local.FxEventEntity
import com.example.data.local.LivingCardEntity
import com.example.data.local.TurnEntity
import com.example.di.FluxContainer
import com.example.fx.FxApprovalDecision
import com.example.fx.FxApprovalRequest
import com.example.fx.FxRichCard
import com.example.ui.components.buildStandaloneExportHtml
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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

data class DeskUiState(
    val livingCards: List<LivingCardEntity> = emptyList(),
    val totalCardCount: Int = 0,
    val searchQuery: String = "",
    val focusedCard: LivingCardEntity? = null,
    val activeConversationId: String? = null,
    val activeConversationTitle: String = "",
    val activeTurns: List<MagicTurnUi> = emptyList(),
    val recentConversations: List<ConversationEntity> = emptyList(),
    val showQuickMoment: Boolean = false,
    val isRunning: Boolean = false,
    val isRefiningFocusedCard: Boolean = false,
    val refinementError: String? = null,
    val retryableTurnId: String? = null,
    val liveNarration: String = "",
    val liveStreamingText: String = "",
    val pendingApproval: FxApprovalRequest? = null,
    val deskAttachment: PendingAttachment? = null,
    val focusAttachment: PendingAttachment? = null,
    val momentAttachment: PendingAttachment? = null,
    val showSubtleActivityDetails: Boolean = false,
    val interruptedConversation: ConversationEntity? = null,
    val activeMode: AssistantModeEntity = FluxDatabase.builtInModes.first(),
    val snackbarMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class DeskViewModel(private val container: FluxContainer) : ViewModel() {

    private val dao = container.dao
    private val engine = container.engine
    private val preferences = container.preferences
    private val fileManager = container.fileManager

    private val _focusedCardId = MutableStateFlow<String?>(null)
    private val _activeConversationId = MutableStateFlow<String?>(null)
    private val _showQuickMoment = MutableStateFlow(false)
    private val _searchQuery = MutableStateFlow("")
    private val _deskAttachment = MutableStateFlow<PendingAttachment?>(null)
    private val _focusAttachment = MutableStateFlow<PendingAttachment?>(null)
    private val _momentAttachment = MutableStateFlow<PendingAttachment?>(null)
    private val _snackbarMessage = MutableStateFlow<String?>(null)
    private val _dismissedErrorTurnId = MutableStateFlow<String?>(null)

    private var lastHandledCardSeq: Long = -1L
    private var awaitingQuickOutcomeForConvId: String? = null
    private var autoSubmitPhotoPrompt: String? = null

    private val activeTurnsFlow = _activeConversationId.flatMapLatest { id ->
        if (id.isNullOrBlank()) flowOf(emptyList()) else dao.observeTurnsForConversation(id)
    }

    private val activeEventsFlow = _activeConversationId.flatMapLatest { id ->
        if (id.isNullOrBlank()) flowOf(emptyList()) else dao.observeEventsForConversation(id)
    }

    private val attachmentsFlow = combine(
        _deskAttachment,
        _focusAttachment,
        _momentAttachment
    ) { deskAtt, focusAtt, momentAtt ->
        DeskAttachments(deskAtt, focusAtt, momentAtt)
    }

    val uiState: StateFlow<DeskUiState> = combine(
        combine(
            dao.observeLivingCards(),
            _focusedCardId,
            _activeConversationId,
            _showQuickMoment,
            dao.observeConversations()
        ) { cards, focusedId, activeConvId, showQuick, conversations ->
            DeskLeft(cards, focusedId, activeConvId, showQuick, conversations)
        },
        combine(
            activeTurnsFlow,
            activeEventsFlow,
            engine.liveState,
            dao.observeModes(),
            preferences.settingsFlow
        ) { turns, events, live, modes, settings ->
            DeskMid(turns, events, live, modes.ifEmpty { FluxDatabase.builtInModes }, settings)
        },
        combine(
            attachmentsFlow,
            _snackbarMessage,
            _searchQuery,
            _dismissedErrorTurnId
        ) { attachments, snack, query, dismissedErrTurn ->
            DeskRight(attachments, snack, query, dismissedErrTurn)
        }
    ) { left, mid, right ->
        val focusedCard = left.focusedId?.let { id -> left.cards.firstOrNull { it.id == id } }
        val activeMode = mid.modes.firstOrNull { it.id == mid.settings.activeModeId } ?: mid.modes.first()
        val isDeskRunning = mid.live.isRunning && (
            left.activeConvId != null && mid.live.activeConversationId == left.activeConvId ||
                focusedCard != null && mid.live.activeConversationId == focusedCard.conversationId
            )
        val isRefining = focusedCard != null &&
            mid.live.isRunning &&
            mid.live.activeConversationId == focusedCard.conversationId

        val mappedTurns = mapTurnsToMagicUi(mid.turns, mid.events)
        val activeConversationTitle = left.conversations
            .firstOrNull { it.id == left.activeConvId }
            ?.title
            .orEmpty()
        val interrupted = left.conversations.firstOrNull { it.status == "INTERRUPTED" }

        val queryTrim = right.searchQuery.trim()
        val filteredCards = if (queryTrim.isEmpty()) {
            left.cards
        } else {
            left.cards.filter { card ->
                card.title.contains(queryTrim, ignoreCase = true) ||
                    card.subtitle.contains(queryTrim, ignoreCase = true) ||
                    card.metricLabel.contains(queryTrim, ignoreCase = true) ||
                    card.metricValue.contains(queryTrim, ignoreCase = true)
            }
        }

        // Surface any recoverable refinement error gently inside Focus Sheet
        val latestFocusTurn = if (focusedCard != null && left.activeConvId == focusedCard.conversationId) {
            mid.turns.lastOrNull()
        } else null
        val focusErrorTurn = latestFocusTurn?.takeIf { turn ->
            !isRefining &&
                (turn.status == "INTERRUPTED" || turn.status == "FAILED") &&
                !turn.errorMessage.isNullOrBlank() &&
                turn.id != right.dismissedErrorTurnId
        }

        DeskUiState(
            livingCards = filteredCards,
            totalCardCount = left.cards.size,
            searchQuery = right.searchQuery,
            focusedCard = focusedCard,
            activeConversationId = left.activeConvId,
            activeConversationTitle = activeConversationTitle,
            activeTurns = mappedTurns,
            recentConversations = left.conversations,
            showQuickMoment = left.showQuick && focusedCard == null,
            isRunning = isDeskRunning,
            isRefiningFocusedCard = isRefining,
            refinementError = focusErrorTurn?.errorMessage,
            retryableTurnId = focusErrorTurn?.id,
            liveNarration = if (isDeskRunning) mid.live.narration else "",
            liveStreamingText = if (isDeskRunning) mid.live.streamingText else "",
            pendingApproval = if (isDeskRunning) mid.live.pendingApproval else null,
            deskAttachment = right.attachments.desk,
            focusAttachment = right.attachments.focus,
            momentAttachment = right.attachments.moment,
            showSubtleActivityDetails = mid.settings.showSubtleActivityDetails,
            interruptedConversation = interrupted,
            activeMode = activeMode,
            snackbarMessage = right.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = DeskUiState()
    )

    init {
        // Watch active Desk conversation events so newly created Living Cards materialize directly into Focus
        viewModelScope.launch {
            activeEventsFlow.collect { events ->
                val convId = _activeConversationId.value ?: return@collect
                if (awaitingQuickOutcomeForConvId != convId) return@collect

                val latestCardEvent = events.lastOrNull { ev ->
                    if (ev.eventType != "TOOL_RESULT" || ev.seq <= lastHandledCardSeq) return@lastOrNull false
                    val payload = runCatching { JSONObject(ev.payloadJson) }.getOrNull() ?: return@lastOrNull false
                    FxRichCard.fromJson(payload.optJSONObject("richCard")) is FxRichCard.LivingCardRef
                }

                if (latestCardEvent != null) {
                    val payload = runCatching { JSONObject(latestCardEvent.payloadJson) }.getOrNull()
                    val ref = FxRichCard.fromJson(payload?.optJSONObject("richCard")) as? FxRichCard.LivingCardRef
                    if (ref != null && ref.cardId.isNotBlank()) {
                        lastHandledCardSeq = latestCardEvent.seq
                        awaitingQuickOutcomeForConvId = null
                        _showQuickMoment.value = false
                        _momentAttachment.value = null
                        _focusedCardId.value = ref.cardId
                    }
                }
            }
        }

        // If a Desk ask finishes without creating a Living Card, glide open the serene Moment Sheet
        viewModelScope.launch {
            engine.liveState.collect { live ->
                val awaitingConv = awaitingQuickOutcomeForConvId ?: return@collect
                if (!live.isRunning && _activeConversationId.value == awaitingConv && _focusedCardId.value == null) {
                    val conv = dao.getConversation(awaitingConv)
                    if (conv != null && conv.status != "RUNNING") {
                        awaitingQuickOutcomeForConvId = null
                        _showQuickMoment.value = true
                    }
                }
            }
        }
    }

    fun submitFromDesk(rawText: String) {
        val text = rawText.trim()
        val attachment = _deskAttachment.value
        if (text.isEmpty() && attachment == null) return

        val state = uiState.value
        if (state.isRunning) {
            if (text.isNotEmpty()) {
                engine.steerActiveTurn(text)
            }
            return
        }

        val convId = newConversationId()
        _deskAttachment.value = null
        _momentAttachment.value = null
        _focusedCardId.value = null
        _showQuickMoment.value = false
        _activeConversationId.value = convId
        awaitingQuickOutcomeForConvId = convId

        val effectivePrompt = text.ifBlank {
            when {
                attachment?.imagePath != null ->
                    "Analyze this photo and turn any items, numbers, or structure into an interactive Living Card."
                attachment?.documentName != null ->
                    "Analyze '${attachment.documentName}' and turn the key findings or data into an interactive Living Card."
                else -> ""
            }
        }

        engine.sendTurn(
            conversationId = convId,
            mode = state.activeMode,
            promptText = effectivePrompt,
            attachmentImagePath = attachment?.imagePath,
            attachmentDocumentName = attachment?.documentName,
            documentTextPreview = attachment?.documentPreview
        )
    }

    fun sendMomentFollowUp(rawText: String) {
        val text = rawText.trim()
        val attachment = _momentAttachment.value
        if (text.isEmpty() && attachment == null) return

        val state = uiState.value
        if (state.isRunning) {
            if (text.isNotEmpty()) {
                engine.steerActiveTurn(text)
            }
            return
        }

        val convId = _activeConversationId.value ?: newConversationId().also {
            _activeConversationId.value = it
        }
        _momentAttachment.value = null
        awaitingQuickOutcomeForConvId = convId

        val effectivePrompt = text.ifBlank {
            when {
                attachment?.imagePath != null -> "Look at this photo in the context of our conversation."
                attachment?.documentName != null -> "Review '${attachment.documentName}' in the context of our conversation."
                else -> ""
            }
        }

        engine.sendTurn(
            conversationId = convId,
            mode = state.activeMode,
            promptText = effectivePrompt,
            attachmentImagePath = attachment?.imagePath,
            attachmentDocumentName = attachment?.documentName,
            documentTextPreview = attachment?.documentPreview
        )
    }

    fun openRecentMoment(conversationId: String) {
        _focusedCardId.value = null
        _momentAttachment.value = null
        awaitingQuickOutcomeForConvId = null
        _activeConversationId.value = conversationId
        _showQuickMoment.value = true
    }

    fun resumeMomentTurn(turnId: String) {
        val convId = _activeConversationId.value ?: return
        val state = uiState.value
        if (state.isRunning) return
        awaitingQuickOutcomeForConvId = convId
        engine.resumeInterruptedTurn(
            conversationId = convId,
            turnId = turnId,
            mode = state.activeMode
        )
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            dao.deleteCheckpointsForConversation(conversationId)
            dao.deleteEventsForConversation(conversationId)
            dao.deleteTurnsForConversation(conversationId)
            dao.deleteConversation(conversationId)
            if (_activeConversationId.value == conversationId) {
                _showQuickMoment.value = false
                _momentAttachment.value = null
                _activeConversationId.value = null
            }
            _snackbarMessage.value = "Removed moment from recent history."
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

    fun refineFocusedCard(card: LivingCardEntity, rawPrompt: String) {
        val text = rawPrompt.trim()
        val attachment = _focusAttachment.value
        if (text.isEmpty() && attachment == null) return

        if (uiState.value.isRefiningFocusedCard) {
            if (text.isNotEmpty()) {
                engine.steerActiveTurn(text)
            }
            return
        }

        val convId = card.conversationId.ifBlank { newConversationId() }
        if (card.conversationId.isBlank()) {
            viewModelScope.launch {
                dao.upsertLivingCard(card.copy(conversationId = convId))
            }
        }

        _focusAttachment.value = null
        _dismissedErrorTurnId.value = null
        _activeConversationId.value = convId
        awaitingQuickOutcomeForConvId = null

        val cleanHumanPrompt = text.ifBlank {
            when {
                attachment?.imagePath != null -> "Add this photo into '${card.title}'."
                attachment?.documentName != null -> "Incorporate '${attachment.documentName}' into '${card.title}'."
                else -> "Refine '${card.title}'."
            }
        }

        val internalCardContext = buildString {
            appendLine("[Active Living Card id='${card.id}' title='${card.title}' revision=${card.revision}]")
            appendLine("Current saved state JSON:")
            appendLine(card.stateJson.take(4000))
            appendLine()
            appendLine("Current HTML body:")
            appendLine(card.htmlBody.take(6500))
            appendLine()
            append("Instruction: Call update_living_card with card_id='${card.id}' to apply the user's request while preserving existing user state unless asked to reset.")
        }

        engine.sendTurn(
            conversationId = convId,
            mode = uiState.value.activeMode,
            promptText = cleanHumanPrompt,
            attachmentImagePath = attachment?.imagePath,
            attachmentDocumentName = attachment?.documentName,
            documentTextPreview = attachment?.documentPreview,
            modelContextSuffix = internalCardContext
        )
    }

    fun retryFocusedCardRefinement() {
        val state = uiState.value
        val card = state.focusedCard ?: return
        val turnId = state.retryableTurnId ?: return
        if (state.isRefiningFocusedCard) return
        _dismissedErrorTurnId.value = null
        engine.resumeInterruptedTurn(
            conversationId = card.conversationId,
            turnId = turnId,
            mode = state.activeMode
        )
    }

    fun dismissRefinementError() {
        _dismissedErrorTurnId.value = uiState.value.retryableTurnId
    }

    fun materializeQuickMomentAsCard() {
        val convId = _activeConversationId.value ?: return
        if (uiState.value.isRunning) return
        _showQuickMoment.value = false
        _momentAttachment.value = null
        awaitingQuickOutcomeForConvId = convId
        engine.sendTurn(
            conversationId = convId,
            mode = uiState.value.activeMode,
            promptText = "Keep this as a Living Card on my Desk.",
            modelContextSuffix = "Materialize your previous answer into an interactive, dark-glass Living Card on the user's Desk using create_living_card with useful touch controls and FluxCard state persistence."
        )
    }

    fun openCard(cardId: String) {
        _showQuickMoment.value = false
        _focusAttachment.value = null
        _momentAttachment.value = null
        _dismissedErrorTurnId.value = null
        _focusedCardId.value = cardId
        viewModelScope.launch {
            dao.getLivingCard(cardId)?.conversationId?.takeIf { it.isNotBlank() }?.let { convId ->
                if (!uiState.value.isRunning) {
                    _activeConversationId.value = convId
                }
            }
        }
    }

    fun closeFocusedCard() {
        _focusAttachment.value = null
        _focusedCardId.value = null
    }

    fun openQuickMomentSheet() {
        if (_activeConversationId.value != null) {
            _showQuickMoment.value = true
        }
    }

    fun dismissQuickMomentSheet() {
        _showQuickMoment.value = false
        _momentAttachment.value = null
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun persistCardState(cardId: String, stateJson: String) {
        viewModelScope.launch {
            dao.updateLivingCardState(
                id = cardId,
                stateJson = stateJson,
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    fun persistCardMetric(cardId: String, label: String, value: String) {
        viewModelScope.launch {
            dao.updateLivingCardMetric(
                id = cardId,
                metricLabel = label,
                metricValue = value,
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    fun togglePinCard(card: LivingCardEntity) {
        viewModelScope.launch {
            val nextPinned = !card.pinned
            dao.updateLivingCardPinned(
                id = card.id,
                pinned = nextPinned,
                updatedAt = System.currentTimeMillis()
            )
            _snackbarMessage.value = if (nextPinned) "Pinned '${card.title}' to top." else "Unpinned '${card.title}'."
        }
    }

    fun deleteCard(cardId: String) {
        viewModelScope.launch {
            if (_focusedCardId.value == cardId) {
                _focusedCardId.value = null
            }
            dao.deleteLivingCard(cardId)
            _snackbarMessage.value = "Removed card from Desk."
        }
    }

    fun saveCardSnapshotToLibrary(card: LivingCardEntity) {
        viewModelScope.launch {
            val slug = card.title.lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .ifBlank { "living-card" }
                .take(40)
            val fileName = "$slug.html"
            fileManager.writeFile(fileName, buildStandaloneExportHtml(container.appContext, card))
            _snackbarMessage.value = "Saved '$fileName' to Library."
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

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun preparePhotoStarter(prompt: String) {
        autoSubmitPhotoPrompt = prompt
    }

    fun attachDeskPhoto(uri: Uri) {
        viewModelScope.launch {
            fileManager.cachePhotoFromUri(uri)
                .onSuccess { path ->
                    _deskAttachment.value = PendingAttachment(imagePath = path)
                    val pendingPrompt = autoSubmitPhotoPrompt
                    autoSubmitPhotoPrompt = null
                    if (pendingPrompt != null) {
                        submitFromDesk(pendingPrompt)
                    }
                }
                .onFailure { err ->
                    autoSubmitPhotoPrompt = null
                    _snackbarMessage.value = err.localizedMessage ?: "Couldn't load that photo."
                }
        }
    }

    fun attachDeskDocument(uri: Uri) {
        viewModelScope.launch {
            fileManager.importDocumentFromUri(uri)
                .onSuccess { doc ->
                    _deskAttachment.value = PendingAttachment(
                        documentName = doc.fileName,
                        documentPreview = doc.textPreview
                    )
                    _snackbarMessage.value = "Attached '${doc.fileName}'."
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Couldn't read that file."
                }
        }
    }

    fun attachFocusPhoto(uri: Uri) {
        viewModelScope.launch {
            fileManager.cachePhotoFromUri(uri)
                .onSuccess { path ->
                    _focusAttachment.value = PendingAttachment(imagePath = path)
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Couldn't load that photo."
                }
        }
    }

    fun attachFocusDocument(uri: Uri) {
        viewModelScope.launch {
            fileManager.importDocumentFromUri(uri)
                .onSuccess { doc ->
                    _focusAttachment.value = PendingAttachment(
                        documentName = doc.fileName,
                        documentPreview = doc.textPreview
                    )
                    _snackbarMessage.value = "Attached '${doc.fileName}' to card."
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Couldn't read that file."
                }
        }
    }

    fun attachMomentPhoto(uri: Uri) {
        viewModelScope.launch {
            fileManager.cachePhotoFromUri(uri)
                .onSuccess { path ->
                    _momentAttachment.value = PendingAttachment(imagePath = path)
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Couldn't load that photo."
                }
        }
    }

    fun attachMomentDocument(uri: Uri) {
        viewModelScope.launch {
            fileManager.importDocumentFromUri(uri)
                .onSuccess { doc ->
                    _momentAttachment.value = PendingAttachment(
                        documentName = doc.fileName,
                        documentPreview = doc.textPreview
                    )
                    _snackbarMessage.value = "Attached '${doc.fileName}'."
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Couldn't read that file."
                }
        }
    }

    fun clearDeskAttachment() {
        _deskAttachment.value = null
    }

    fun clearFocusAttachment() {
        _focusAttachment.value = null
    }

    fun clearMomentAttachment() {
        _momentAttachment.value = null
    }

    fun stopActiveTurn() {
        awaitingQuickOutcomeForConvId = null
        engine.abortActiveTurn()
    }

    fun resolveApproval(decision: FxApprovalDecision) {
        engine.resolveApproval(decision)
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

    private data class DeskAttachments(
        val desk: PendingAttachment?,
        val focus: PendingAttachment?,
        val moment: PendingAttachment?
    )

    private data class DeskLeft(
        val cards: List<LivingCardEntity>,
        val focusedId: String?,
        val activeConvId: String?,
        val showQuick: Boolean,
        val conversations: List<ConversationEntity>
    )

    private data class DeskMid<A, B, C, D, E>(
        val turns: A,
        val events: B,
        val live: C,
        val modes: D,
        val settings: E
    )

    private data class DeskRight(
        val attachments: DeskAttachments,
        val snackbarMessage: String?,
        val searchQuery: String,
        val dismissedErrorTurnId: String?
    )

    companion object {
        fun factory(container: FluxContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    DeskViewModel(container) as T
            }
    }
}
