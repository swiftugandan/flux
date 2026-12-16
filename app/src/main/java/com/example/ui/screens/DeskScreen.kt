package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HomeWork
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.LivingCardEntity
import com.example.ui.components.AuroraAmbientBackdrop
import com.example.ui.components.GentleApprovalSheet
import com.example.ui.components.livingCardAccentColor
import com.example.ui.components.livingCardIconFor
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.LuminousPeriwinkle
import com.example.ui.theme.WarmChampagne
import com.example.ui.viewmodel.DeskViewModel
import com.example.ui.viewmodel.PendingAttachment

private data class DeskStarterCard(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val prompt: String,
    val triggersPhotoPicker: Boolean = false
)

private val CURATED_STARTERS = listOf(
    DeskStarterCard(
        title = "Split a Receipt",
        subtitle = "Snap a bill & tap to assign items",
        icon = Icons.Rounded.ReceiptLong,
        accent = AuroraMint,
        prompt = "Read every item, tax, and tip from this receipt photo and create an interactive Living Card receipt splitter where we can tap items to assign them to people and adjust tip % live.",
        triggersPhotoPicker = true
    ),
    DeskStarterCard(
        title = "Trip Budget",
        subtitle = "Track flights, hotels & daily spend",
        icon = Icons.Rounded.FlightTakeoff,
        accent = LuminousPeriwinkle,
        prompt = "Create an interactive Living Card trip budget tracker for a 5-day getaway with editable categories (Flights, Stay, Food, Activities), a quick expense entry row, and a live remaining budget meter."
    ),
    DeskStarterCard(
        title = "Rent vs. Buy",
        subtitle = "Interactive sliders & break-even year",
        icon = Icons.Rounded.HomeWork,
        accent = WarmChampagne,
        prompt = "Create an interactive Living Card Rent vs. Buy comparison tool with smooth sliders for monthly rent, home price, down payment, and mortgage rate, showing the 10-year net difference and break-even year."
    ),
    DeskStarterCard(
        title = "Focus Sprint",
        subtitle = "Checklist + calm session timer",
        icon = Icons.Rounded.Timer,
        accent = Color(0xFF6BCBFF),
        prompt = "Create an interactive Living Card daily focus sprint board with a 25/50 min timer toggle, checkable top-3 priorities, and a live completion counter."
    )
)

@Composable
fun DeskScreen(
    viewModel: DeskViewModel,
    onOpenSettings: () -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenMemory: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var promptText by rememberSaveable { mutableStateOf("") }
    var showRecentSheet by rememberSaveable { mutableStateOf(false) }
    var quickActionCard by remember { mutableStateOf<LivingCardEntity?>(null) }
    var pendingDeleteCard by remember { mutableStateOf<LivingCardEntity?>(null) }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) viewModel.attachDeskPhoto(uri) }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.attachDeskDocument(uri) }

    fun shareConversation(conversationId: String) {
        viewModel.exportConversationTranscript(conversationId) { title, transcript ->
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, transcript)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share Moment"))
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AuroraAmbientBackdrop(isActive = uiState.isRunning)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            // Minimal Apple Desk Top Bar
            DeskTopBar(
                cardCount = uiState.totalCardCount,
                isActive = uiState.isRunning,
                hasInterruptedSession = uiState.interruptedConversation != null,
                onOpenRecent = { showRecentSheet = true },
                onOpenSettings = onOpenSettings
            )

            // Quiet search filter that appears organically once the Desk has 5+ Living Cards
            if (uiState.totalCardCount >= 5) {
                DeskSearchPill(
                    query = uiState.searchQuery,
                    onQueryChange = { viewModel.updateSearchQuery(it) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 4.dp, bottom = 6.dp)
                )
            }

            // Main Desk Surface
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val columns = if (maxWidth >= 600.dp) 3 else 2

                if (uiState.totalCardCount == 0) {
                    DeskZeroState(
                        columns = columns,
                        interruptedTitle = uiState.interruptedConversation?.title,
                        onResumeInterrupted = {
                            uiState.interruptedConversation?.let { viewModel.openRecentMoment(it.id) }
                        },
                        onSelectStarter = { starter ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (starter.triggersPhotoPicker) {
                                viewModel.preparePhotoStarter(starter.prompt)
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            } else {
                                viewModel.submitFromDesk(starter.prompt)
                            }
                        }
                    )
                } else if (uiState.livingCards.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No Living Cards match \"${uiState.searchQuery.trim()}\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = 16.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("desk_living_cards_grid")
                    ) {
                        val interrupted = uiState.interruptedConversation
                        if (interrupted != null) {
                            item(span = { GridItemSpan(columns) }) {
                                InterruptedContinuityBanner(
                                    title = interrupted.title,
                                    onClick = { viewModel.openRecentMoment(interrupted.id) }
                                )
                            }
                        }

                        items(
                            items = uiState.livingCards,
                            key = { it.id }
                        ) { card ->
                            LivingCardBentoTile(
                                card = card,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.openCard(card.id)
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    quickActionCard = card
                                }
                            )
                        }
                    }
                }
            }

            // Dynamic-Island-style Live Sculpting Capsule while Flux works
            AnimatedVisibility(
                visible = uiState.isRunning && uiState.focusedCard == null,
                enter = fadeIn(tween(220)) + slideInVertically { it / 2 },
                exit = fadeOut(tween(180)) + slideOutVertically { it / 2 }
            ) {
                LiveSculptingCapsule(
                    narration = uiState.liveNarration.ifBlank { "Thinking…" },
                    onTapOpenLive = { viewModel.openQuickMomentSheet() },
                    onStop = { viewModel.stopActiveTurn() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp)
                )
            }

            // Universal Floating Glass Pill: "Ask or drop anything…"
            DeskUniversalComposer(
                text = promptText,
                onTextChange = { promptText = it },
                isRunning = uiState.isRunning,
                attachment = uiState.deskAttachment,
                onClearAttachment = { viewModel.clearDeskAttachment() },
                onPickPhoto = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onPickDocument = {
                    documentPicker.launch(
                        arrayOf("text/*", "application/json", "application/csv", "application/pdf")
                    )
                },
                onSubmit = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val trimmed = promptText
                    promptText = ""
                    viewModel.submitFromDesk(trimmed)
                },
                onStop = { viewModel.stopActiveTurn() }
            )
        }

        // Snackbar Host
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 86.dp)
        )

        // Calm Recent Moments Sheet (replaces competing second chat app)
        if (showRecentSheet) {
            RecentMomentsSheet(
                conversations = uiState.recentConversations,
                onDismiss = { showRecentSheet = false },
                onSelectConversation = { convId ->
                    showRecentSheet = false
                    viewModel.openRecentMoment(convId)
                },
                onShareConversation = { convId -> shareConversation(convId) },
                onDeleteConversation = { convId -> viewModel.deleteConversation(convId) }
            )
        }

        // Long-press Quick Actions Sheet for any Living Card tile
        quickActionCard?.let { card ->
            CardQuickActionsSheet(
                card = card,
                onDismiss = { quickActionCard = null },
                onTogglePin = {
                    quickActionCard = null
                    viewModel.togglePinCard(card)
                },
                onSaveToLibrary = {
                    quickActionCard = null
                    viewModel.saveCardSnapshotToLibrary(card)
                },
                onRequestDelete = {
                    quickActionCard = null
                    pendingDeleteCard = card
                }
            )
        }

        pendingDeleteCard?.let { card ->
            AlertDialog(
                onDismissRequest = { pendingDeleteCard = null },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                title = { Text("Remove Living Card?") },
                text = {
                    Text(
                        "\"${card.title}\" and its saved interactive state will be removed from your Desk.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingDeleteCard = null
                            viewModel.deleteCard(card.id)
                        }
                    ) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteCard = null }) {
                        Text("Cancel")
                    }
                }
            )
        }

        // Unified Multi-Turn Moment Sheet for answers, timers, notes, and follow-ups
        if (uiState.showQuickMoment) {
            MomentSheet(
                title = uiState.activeConversationTitle,
                turns = uiState.activeTurns,
                isRunning = uiState.isRunning,
                liveNarration = uiState.liveNarration,
                liveStreamingText = uiState.liveStreamingText,
                showSubtleActivityDetails = uiState.showSubtleActivityDetails,
                pendingAttachment = uiState.momentAttachment,
                onDismiss = { viewModel.dismissQuickMomentSheet() },
                onSendFollowUp = { prompt -> viewModel.sendMomentFollowUp(prompt) },
                onStop = { viewModel.stopActiveTurn() },
                onResumeTurn = { turnId -> viewModel.resumeMomentTurn(turnId) },
                onKeepAsCard = { viewModel.materializeQuickMomentAsCard() },
                onShareTranscript = {
                    uiState.activeConversationId?.let { shareConversation(it) }
                },
                onCopyText = { text ->
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Flux Answer", text))
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    viewModel.showMessage("Copied answer to clipboard.")
                },
                onPickPhoto = { uri -> viewModel.attachMomentPhoto(uri) },
                onPickDocument = { uri -> viewModel.attachMomentDocument(uri) },
                onClearAttachment = { viewModel.clearMomentAttachment() },
                onOpenNote = { noteId ->
                    viewModel.dismissQuickMomentSheet()
                    onOpenNote(noteId)
                },
                onOpenFile = { fileName ->
                    viewModel.dismissQuickMomentSheet()
                    onOpenFile(fileName)
                },
                onOpenMemory = {
                    viewModel.dismissQuickMomentSheet()
                    onOpenMemory()
                },
                onSaveInteractiveHtml = { title, html ->
                    viewModel.saveInteractiveHtml(title, html)
                },
                onOpenLivingCard = { cardId ->
                    viewModel.openCard(cardId)
                }
            )
        }

        // Full-Screen Living Card Focus Sheet
        val focused = uiState.focusedCard
        if (focused != null) {
            LivingCardFocusSheet(
                card = focused,
                isRefining = uiState.isRefiningFocusedCard,
                liveNarration = uiState.liveNarration,
                refinementError = uiState.refinementError,
                pendingAttachment = uiState.focusAttachment,
                onClose = { viewModel.closeFocusedCard() },
                onStateChanged = { json -> viewModel.persistCardState(focused.id, json) },
                onMetricChanged = { label, value -> viewModel.persistCardMetric(focused.id, label, value) },
                onTogglePin = { viewModel.togglePinCard(focused) },
                onSaveToLibrary = { viewModel.saveCardSnapshotToLibrary(focused) },
                onDelete = { viewModel.deleteCard(focused.id) },
                onRefine = { prompt -> viewModel.refineFocusedCard(focused, prompt) },
                onStopRefining = { viewModel.stopActiveTurn() },
                onRetryRefinement = { viewModel.retryFocusedCardRefinement() },
                onDismissError = { viewModel.dismissRefinementError() },
                onPickPhoto = { uri -> viewModel.attachFocusPhoto(uri) },
                onPickDocument = { uri -> viewModel.attachFocusDocument(uri) },
                onClearAttachment = { viewModel.clearFocusAttachment() }
            )
        }

        // Gentle Confirmation Sheet when a sensitive tool needs approval
        uiState.pendingApproval?.let { approval ->
            GentleApprovalSheet(
                request = approval,
                onDecision = { viewModel.resolveApproval(it) }
            )
        }
    }
}

@Composable
private fun DeskTopBar(
    cardCount: Int,
    isActive: Boolean,
    hasInterruptedSession: Boolean,
    onOpenRecent: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            if (isActive) listOf(AuroraMint, LuminousPeriwinkle)
                            else listOf(LuminousPeriwinkle, AuroraMint.copy(alpha = 0.7f))
                        )
                    )
            )
            Text(
                text = "Flux",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (cardCount > 0) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = if (cardCount == 1) "1 card" else "$cardCount cards",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        IconButton(
            onClick = onOpenRecent,
            modifier = Modifier.testTag("desk_history_button")
        ) {
            Box {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = "Recent moments",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (hasInterruptedSession) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .align(Alignment.TopEnd)
                            .clip(CircleShape)
                            .background(WarmChampagne)
                    )
                }
            }
        }
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier.testTag("desk_settings_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = "Settings",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DeskSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Filter Desk cards",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Filter your Desk…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    singleLine = true,
                    cursorBrush = SolidColor(LuminousPeriwinkle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("desk_search_input")
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear filter",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LivingCardBentoTile(
    card: LivingCardEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val accent = livingCardAccentColor(card.accentKey)
    val hasMetric = card.metricValue.isNotBlank()
    val freshness = remember(card.updatedAt) { formatRelativeTime(card.updatedAt) }
    val shape = RoundedCornerShape(24.dp)

    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        border = BorderStroke(
            width = 1.dp,
            color = accent.copy(alpha = if (card.pinned) 0.48f else 0.24f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = "Card options"
            )
            .testTag("living_card_tile_${card.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.12f),
                            Color.Transparent
                        )
                    )
                )
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = livingCardIconFor(card.iconKey),
                            contentDescription = card.title,
                            tint = accent,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = freshness,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        )
                        if (card.pinned) {
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = "Pinned",
                                tint = accent.copy(alpha = 0.9f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                if (hasMetric) {
                    Column {
                        Text(
                            text = card.metricValue,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (card.metricLabel.isNotBlank()) {
                            Text(
                                text = card.metricLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Column {
                    Text(
                        text = card.title,
                        style = (if (hasMetric) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
                            .copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (hasMetric) 1 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (card.subtitle.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = card.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (hasMetric) 1 else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeskZeroState(
    columns: Int,
    interruptedTitle: String?,
    onResumeInterrupted: () -> Unit,
    onSelectStarter: (DeskStarterCard) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(span = { GridItemSpan(columns) }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    LuminousPeriwinkle.copy(alpha = 0.22f),
                                    AuroraMint.copy(alpha = 0.18f)
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = LuminousPeriwinkle,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Software for your moment.",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Ask anything or drop a photo to craft a Living Card that stays alive offline on your Desk.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .padding(horizontal = 8.dp),
                    textAlign = TextAlign.Center
                )

                if (!interruptedTitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    InterruptedContinuityBanner(
                        title = interruptedTitle,
                        onClick = onResumeInterrupted
                    )
                }
            }
        }

        items(CURATED_STARTERS) { starter ->
            Surface(
                onClick = { onSelectStarter(starter) },
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, starter.accent.copy(alpha = 0.24f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(136.dp)
                    .testTag("desk_starter_${starter.title.lowercase().replace(" ", "_")}")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(15.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(starter.accent.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = starter.icon,
                            contentDescription = starter.title,
                            tint = starter.accent,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Column {
                        Text(
                            text = starter.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = starter.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InterruptedContinuityBanner(
    title: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = WarmChampagne.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, WarmChampagne.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("desk_resume_interrupted_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Paused moment ready to resume",
                    style = MaterialTheme.typography.labelMedium,
                    color = WarmChampagne
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Resume",
                style = MaterialTheme.typography.labelLarge,
                color = WarmChampagne
            )
        }
    }
}

@Composable
private fun LiveSculptingCapsule(
    narration: String,
    onTapOpenLive: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pulseTransition = rememberInfiniteTransition(label = "sculpt_dot")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot_pulse"
    )

    Surface(
        onClick = onTapOpenLive,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, LuminousPeriwinkle.copy(alpha = 0.45f)),
        modifier = modifier.testTag("desk_live_sculpting_capsule")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                LuminousPeriwinkle.copy(alpha = dotAlpha),
                                AuroraMint.copy(alpha = dotAlpha)
                            )
                        )
                    )
            )
            Text(
                text = narration,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onStop,
                modifier = Modifier.testTag("desk_live_stop_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = "Stop",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun DeskUniversalComposer(
    text: String,
    onTextChange: (String) -> Unit,
    isRunning: Boolean,
    attachment: PendingAttachment?,
    onClearAttachment: () -> Unit,
    onPickPhoto: () -> Unit,
    onPickDocument: () -> Unit,
    onSubmit: () -> Unit,
    onStop: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(top = 4.dp, bottom = 12.dp)
    ) {
        AnimatedVisibility(visible = attachment != null) {
            val label = when {
                attachment?.imagePath != null -> "Photo attached"
                attachment?.documentName != null -> attachment.documentName
                else -> ""
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, LuminousPeriwinkle.copy(alpha = 0.4f)),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = LuminousPeriwinkle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = onClearAttachment) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove attachment",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        val canSend = text.isNotBlank() || attachment != null

        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
            border = BorderStroke(
                1.dp,
                if (isRunning) LuminousPeriwinkle.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onPickPhoto,
                    modifier = Modifier.testTag("desk_attach_photo_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = "Attach photo",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(21.dp)
                    )
                }
                IconButton(
                    onClick = onPickDocument,
                    modifier = Modifier.testTag("desk_attach_doc_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AttachFile,
                        contentDescription = "Attach file",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(21.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = if (isRunning) "Guide Flux…" else "Ask or drop anything…",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(LuminousPeriwinkle),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (canSend) onSubmit()
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("desk_composer_input")
                    )
                }

                IconButton(
                    onClick = {
                        if (isRunning && text.isBlank()) onStop()
                        else if (canSend) onSubmit()
                    },
                    enabled = isRunning || canSend,
                    modifier = Modifier.testTag("desk_composer_send_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isRunning && text.isBlank() -> MaterialTheme.colorScheme.errorContainer
                                    canSend -> LuminousPeriwinkle
                                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isRunning && text.isBlank()) {
                                Icons.Rounded.Stop
                            } else {
                                Icons.AutoMirrored.Rounded.Send
                            },
                            contentDescription = if (isRunning && text.isBlank()) "Stop" else "Send",
                            tint = when {
                                isRunning && text.isBlank() -> MaterialTheme.colorScheme.onErrorContainer
                                canSend -> MaterialTheme.colorScheme.onPrimary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}
