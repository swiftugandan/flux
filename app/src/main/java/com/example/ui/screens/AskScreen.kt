package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.AssistantModeEntity
import com.example.data.local.ConversationEntity
import com.example.ui.components.AppleMarkdownText
import com.example.ui.components.AuroraAmbientBackdrop
import com.example.ui.components.GentleApprovalSheet
import com.example.ui.components.MagicStatusPill
import com.example.ui.components.RichCardView
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.LuminousPeriwinkle
import com.example.ui.theme.SoftCoral
import com.example.ui.theme.WarmChampagne
import com.example.ui.viewmodel.AskViewModel
import com.example.ui.viewmodel.MagicTurnUi
import com.example.ui.viewmodel.PendingAttachment
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class StarterMoment(
    val title: String,
    val subtitle: String,
    val prompt: String,
    val icon: ImageVector
)

private val starterMoments = listOf(
    StarterMoment(
        title = "Interactive visual",
        subtitle = "Rent vs. buy with live sliders",
        prompt = "Compare renting at $2,600/mo vs buying a $550,000 home over 10 years. Compute the exact numbers on-device and build a sleek interactive card with sliders so I can adjust rent and interest rate.",
        icon = Icons.Rounded.AutoAwesome
    ),
    StarterMoment(
        title = "Focus sprint",
        subtitle = "Start a 15-min timer & plan",
        prompt = "Start a 15 minute focus timer called 'Deep Work' and give me a calm 3-step plan to stay focused.",
        icon = Icons.Rounded.PlayArrow
    ),
    StarterMoment(
        title = "Read a web link",
        subtitle = "Fetch & save a briefing",
        prompt = "Read https://fx.sh/docs/lib and save a short plain-English summary note to my Library.",
        icon = Icons.Rounded.Language
    ),
    StarterMoment(
        title = "Remember for me",
        subtitle = "Save a personal detail",
        prompt = "Remember that I prefer concise bullet-point summaries and morning planning check-ins, and confirm what you saved.",
        icon = Icons.Rounded.FolderOpen
    )
)

@Composable
fun AskScreen(
    viewModel: AskViewModel,
    onOpenNote: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenMemory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var inputText by rememberSaveable { mutableStateOf("") }
    var showConversationsSheet by remember { mutableStateOf(false) }
    var showModesSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let { viewModel.attachPhoto(it) }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.attachDocument(it) }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    LaunchedEffect(uiState.turns.size, uiState.liveStreamingText.length, uiState.isRunning) {
        if (uiState.turns.isNotEmpty()) {
            listState.animateScrollToItem(uiState.turns.size - 1)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AuroraAmbientBackdrop(isActive = uiState.isRunning)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AskTopHeader(
                activeMode = uiState.activeMode,
                conversationCount = uiState.conversations.size,
                customEngineLabel = if (uiState.customEngineActive) uiState.customEngineLabel else null,
                onOpenHistory = { showConversationsSheet = true },
                onOpenModes = { showModesSheet = true },
                onNewChat = { viewModel.startNewConversation() }
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 780.dp)
            ) {
                if (uiState.turns.isEmpty()) {
                    SereneZeroState(
                        activeMode = uiState.activeMode,
                        interruptedConversation = uiState.interruptedConversation,
                        onResumeInterrupted = { convId -> viewModel.selectConversation(convId) },
                        onSelectStarter = { prompt ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.sendPrompt(prompt)
                        },
                        onPickPhoto = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
                        items(uiState.turns, key = { it.turnId }) { turn ->
                            val isLastRunning = uiState.isRunning && turn.turnId == uiState.turns.lastOrNull()?.turnId
                            MagicTurnBlock(
                                turn = turn,
                                isLive = isLastRunning,
                                liveNarration = if (isLastRunning) uiState.liveNarration else "",
                                liveStreamingText = if (isLastRunning) uiState.liveStreamingText else "",
                                showSubtleActivity = uiState.showSubtleActivityDetails,
                                onResume = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.resumeInterruptedTurn(turn.turnId)
                                },
                                onOpenNote = onOpenNote,
                                onOpenFile = onOpenFile,
                                onOpenMemory = onOpenMemory,
                                onSaveInteractiveHtml = { title, html ->
                                    viewModel.saveInteractiveHtml(title, html)
                                }
                            )
                        }
                        item { Spacer(modifier = Modifier.height(12.dp)) }
                    }
                }
            }

            FloatingGlassComposer(
                text = inputText,
                onTextChange = { inputText = it },
                isRunning = uiState.isRunning,
                pendingAttachment = uiState.pendingAttachment,
                onClearAttachment = { viewModel.clearPendingAttachment() },
                onPickPhoto = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onPickDocument = {
                    documentPickerLauncher.launch(arrayOf("text/*", "application/json", "application/pdf", "*/*"))
                },
                onSend = {
                    if (inputText.isNotBlank() || uiState.pendingAttachment != null) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.sendPrompt(inputText)
                        inputText = ""
                    }
                },
                onStop = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.stopActiveTurn()
                }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 64.dp, start = 16.dp, end = 16.dp)
        )
    }

    uiState.pendingApproval?.let { request ->
        GentleApprovalSheet(
            request = request,
            onDecision = { decision ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                viewModel.resolveApproval(decision)
            }
        )
    }

    if (showConversationsSheet) {
        ConversationsSheet(
            conversations = uiState.conversations,
            activeId = uiState.activeConversationId,
            onSelect = { id ->
                viewModel.selectConversation(id)
                showConversationsSheet = false
            },
            onShare = { id ->
                viewModel.exportConversationTranscript(id) { title, transcript ->
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title)
                        putExtra(Intent.EXTRA_TEXT, transcript)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share conversation"))
                }
            },
            onDelete = { id -> viewModel.deleteConversation(id) },
            onNewChat = {
                viewModel.startNewConversation()
                showConversationsSheet = false
            },
            onDismiss = { showConversationsSheet = false }
        )
    }

    if (showModesSheet) {
        ModePickerSheet(
            modes = uiState.modes,
            activeModeId = uiState.activeMode.id,
            onSelect = { modeId ->
                viewModel.selectMode(modeId)
                showModesSheet = false
            },
            onDismiss = { showModesSheet = false }
        )
    }
}

@Composable
private fun AskTopHeader(
    activeMode: AssistantModeEntity,
    conversationCount: Int,
    customEngineLabel: String?,
    onOpenHistory: () -> Unit,
    onOpenModes: () -> Unit,
    onNewChat: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 780.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = onOpenHistory,
            modifier = Modifier.testTag("open_conversations_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = "Past conversations ($conversationCount)",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }

        Surface(
            onClick = onOpenModes,
            modifier = Modifier.testTag("mode_switcher_pill"),
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = modeIconFor(activeMode.iconKey),
                    contentDescription = activeMode.name,
                    tint = LuminousPeriwinkle,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (customEngineLabel != null) "${activeMode.name} · $customEngineLabel" else activeMode.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Switch assistant mode",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        IconButton(
            onClick = onNewChat,
            modifier = Modifier.testTag("new_conversation_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "New conversation",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun SereneZeroState(
    activeMode: AssistantModeEntity,
    interruptedConversation: ConversationEntity?,
    onResumeInterrupted: (String) -> Unit,
    onSelectStarter: (String) -> Unit,
    onPickPhoto: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .clip(RoundedCornerShape(28.dp)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_flux_aura_hero_1797451114740),
                contentDescription = "Flux ambient light wave",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.background.copy(alpha = 0.35f),
                                Color.Transparent,
                                MaterialTheme.colorScheme.background.copy(alpha = 0.85f)
                            )
                        )
                    )
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "What can I handle for you?",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = activeMode.tagline,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (interruptedConversation != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
                onClick = { onResumeInterrupted(interruptedConversation.id) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("zero_state_resume_pill"),
                shape = RoundedCornerShape(20.dp),
                color = WarmChampagne.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, WarmChampagne.copy(alpha = 0.36f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Resume paused task",
                        tint = WarmChampagne,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pick up where you left off",
                            style = MaterialTheme.typography.labelMedium,
                            color = WarmChampagne
                        )
                        Text(
                            text = interruptedConversation.title,
                            style = MaterialTheme.typography.bodySmall,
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

        Spacer(modifier = Modifier.height(22.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 4.dp)
        ) {
            item {
                StarterMomentCard(
                    title = "Look at a photo",
                    subtitle = "Receipts, notes, or scenes",
                    icon = Icons.Rounded.PhotoCamera,
                    onClick = onPickPhoto
                )
            }
            items(starterMoments) { moment ->
                StarterMomentCard(
                    title = moment.title,
                    subtitle = moment.subtitle,
                    icon = moment.icon,
                    onClick = { onSelectStarter(moment.prompt) }
                )
            }
        }
    }
}

@Composable
private fun StarterMomentCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .width(178.dp)
            .testTag("starter_${title.lowercase().replace(' ', '_')}"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.82f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LuminousPeriwinkle.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = LuminousPeriwinkle,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MagicTurnBlock(
    turn: MagicTurnUi,
    isLive: Boolean,
    liveNarration: String,
    liveStreamingText: String,
    showSubtleActivity: Boolean,
    onResume: () -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenMemory: () -> Unit,
    onSaveInteractiveHtml: (String, String) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var copiedReply by remember(turn.turnId) { mutableStateOf(false) }

    LaunchedEffect(copiedReply) {
        if (copiedReply) {
            delay(1800)
            copiedReply = false
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // User message aligned cleanly right
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (turn.attachmentType == "image" && turn.attachmentPath != null && File(turn.attachmentPath).exists()) {
                AsyncImage(
                    model = File(turn.attachmentPath),
                    contentDescription = "Shared photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 210.dp, height = 160.dp)
                        .clip(RoundedCornerShape(22.dp))
                )
            } else if (turn.attachmentType == "document" && !turn.attachmentName.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = turn.attachmentName,
                            tint = LuminousPeriwinkle,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = turn.attachmentName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (turn.promptText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(
                        topStart = 22.dp,
                        topEnd = 22.dp,
                        bottomStart = 22.dp,
                        bottomEnd = 6.dp
                    ),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.82f),
                    border = BorderStroke(1.dp, LuminousPeriwinkle.copy(alpha = 0.28f))
                ) {
                    Text(
                        text = turn.promptText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .widthIn(max = 310.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }
        }

        // Optional subtle activity pills (hidden by default unless enabled in Settings -> Advanced)
        if (showSubtleActivity && turn.activitySteps.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(turn.activitySteps) { step ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = step.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (step.isError) SoftCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Live morphing activity pill when Flux is actively thinking / executing an ability
        AnimatedVisibility(
            visible = isLive && (liveNarration.isNotBlank() || liveStreamingText.isBlank()),
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut()
        ) {
            MagicStatusPill(narration = liveNarration)
        }

        // Inline tactile rich cards (live timers, saved notes, files, memories, interactive visuals, computations)
        turn.richCards.forEach { card ->
            RichCardView(
                card = card,
                onOpenNote = onOpenNote,
                onOpenFile = onOpenFile,
                onOpenMemory = onOpenMemory,
                onSaveInteractiveHtml = onSaveInteractiveHtml
            )
        }

        // Streamed or completed assistant prose rendered with Apple-editorial typography
        val combinedText = buildString {
            if (turn.assistantText.isNotBlank()) append(turn.assistantText)
            if (isLive && liveStreamingText.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(liveStreamingText)
            }
        }

        if (combinedText.isNotBlank()) {
            AppleMarkdownText(
                text = combinedText,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            )
        }

        // Quiet tactile Copy & Share actions beneath completed assistant prose
        if (!isLive && combinedText.isNotBlank() && turn.status == "COMPLETED") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Flux reply", combinedText))
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        copiedReply = true
                    },
                    modifier = Modifier.testTag("copy_reply_button")
                ) {
                    Icon(
                        imageVector = if (copiedReply) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = if (copiedReply) "Copied reply" else "Copy reply",
                        tint = if (copiedReply) AuroraMint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        modifier = Modifier.size(17.dp)
                    )
                }
                IconButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, combinedText)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share reply"))
                    },
                    modifier = Modifier.testTag("share_reply_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share reply",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        // Gentle continuity pill if interrupted by app close, stop, or network hiccup
        if (!isLive && (turn.status == "INTERRUPTED" || turn.status == "FAILED")) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = WarmChampagne.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, WarmChampagne.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (turn.errorMessage != null) "Paused unexpectedly" else "Continue where we left off",
                            style = MaterialTheme.typography.titleSmall,
                            color = WarmChampagne
                        )
                        Text(
                            text = turn.errorMessage ?: "Everything up to this point is safely saved.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onResume,
                        modifier = Modifier.testTag("resume_turn_button"),
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WarmChampagne,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Continue",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Continue")
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingGlassComposer(
    text: String,
    onTextChange: (String) -> Unit,
    isRunning: Boolean,
    pendingAttachment: PendingAttachment?,
    onClearAttachment: () -> Unit,
    onPickPhoto: () -> Unit,
    onPickDocument: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 780.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (pendingAttachment != null) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, LuminousPeriwinkle.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (pendingAttachment.imagePath != null) {
                        AsyncImage(
                            model = File(pendingAttachment.imagePath),
                            contentDescription = "Selected photo preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Text(
                            text = "Photo ready",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else if (pendingAttachment.documentName != null) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = pendingAttachment.documentName,
                            tint = LuminousPeriwinkle,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = pendingAttachment.documentName,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 220.dp)
                        )
                    }
                    IconButton(onClick = onClearAttachment) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove attachment",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
            border = BorderStroke(
                width = 1.dp,
                color = if (isRunning) LuminousPeriwinkle.copy(alpha = 0.45f)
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
                    modifier = Modifier.testTag("attach_photo_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = "Attach photo",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }

                IconButton(
                    onClick = onPickDocument,
                    modifier = Modifier.testTag("attach_document_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AttachFile,
                        contentDescription = "Attach document",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(21.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = if (isRunning) "Guide Flux mid-thought…" else "Ask Flux anything…",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(LuminousPeriwinkle),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Send
                        ),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (text.isNotBlank() || pendingAttachment != null) {
                                    onSend()
                                }
                            }
                        ),
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ask_input_field")
                    )
                }

                if (isRunning && text.isBlank()) {
                    IconButton(
                        onClick = onStop,
                        modifier = Modifier.testTag("stop_turn_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(SoftCoral.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Stop",
                                tint = SoftCoral,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                } else {
                    val canSend = text.isNotBlank() || pendingAttachment != null
                    IconButton(
                        onClick = onSend,
                        enabled = canSend,
                        modifier = Modifier.testTag("send_prompt_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    if (canSend) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceContainerHighest
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Send",
                                tint = if (canSend) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationsSheet(
    conversations: List<ConversationEntity>,
    activeId: String,
    onSelect: (String) -> Unit,
    onShare: (String) -> Unit,
    onDelete: (String) -> Unit,
    onNewChat: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Conversations",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(onClick = onNewChat) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New")
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (conversations.isEmpty()) {
                Text(
                    text = "Your conversations will appear here automatically and stay saved on your phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.height(340.dp)
                ) {
                    items(conversations, key = { it.id }) { conv ->
                        val selected = conv.id == activeId
                        Surface(
                            onClick = { onSelect(conv.id) },
                            shape = RoundedCornerShape(18.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                1.dp,
                                if (selected) LuminousPeriwinkle.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = conv.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val statusSuffix = if (conv.status == "INTERRUPTED") " · Paused" else ""
                                    Text(
                                        text = formatFriendlyTime(conv.updatedAt) + statusSuffix,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (conv.status == "INTERRUPTED") WarmChampagne
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onShare(conv.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = "Share conversation",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                IconButton(onClick = { onDelete(conv.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete conversation",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModePickerSheet(
    modes: List<AssistantModeEntity>,
    activeModeId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Choose an Assistant",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            modes.forEach { mode ->
                val selected = mode.id == activeModeId
                Surface(
                    onClick = { onSelect(mode.id) },
                    shape = RoundedCornerShape(20.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        1.dp,
                        if (selected) LuminousPeriwinkle.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(LuminousPeriwinkle.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = modeIconFor(mode.iconKey),
                                contentDescription = mode.name,
                                tint = LuminousPeriwinkle,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mode.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = mode.tagline,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun modeIconFor(iconKey: String): ImageVector = when (iconKey) {
    "globe" -> Icons.Rounded.Language
    "folder" -> Icons.Rounded.FolderOpen
    "camera" -> Icons.Rounded.PhotoCamera
    "custom" -> Icons.Rounded.Refresh
    else -> Icons.Rounded.AutoAwesome
}

private fun formatFriendlyTime(timestamp: Long): String {
    return SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(timestamp))
}
