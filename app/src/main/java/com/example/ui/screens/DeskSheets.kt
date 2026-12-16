package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.ConversationEntity
import com.example.data.local.LivingCardEntity
import com.example.fx.FxRichCard
import com.example.ui.components.AppleMarkdownText
import com.example.ui.components.MagicStatusPill
import com.example.ui.components.RichCardView
import com.example.ui.components.livingCardAccentColor
import com.example.ui.components.livingCardIconFor
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.LuminousPeriwinkle
import com.example.ui.theme.WarmChampagne
import com.example.ui.viewmodel.MagicTurnUi
import com.example.ui.viewmodel.PendingAttachment
import kotlinx.coroutines.delay
import java.io.File

/**
 * Unified multi-turn Moment Sheet.
 * Replaces the competing second chat screen so quick answers, follow-ups, rich cards,
 * interrupted-turn recovery, and "Keep as Living Card" all live seamlessly over Desk.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MomentSheet(
    title: String,
    turns: List<MagicTurnUi>,
    isRunning: Boolean,
    liveNarration: String,
    liveStreamingText: String,
    showSubtleActivityDetails: Boolean,
    pendingAttachment: PendingAttachment?,
    onDismiss: () -> Unit,
    onSendFollowUp: (String) -> Unit,
    onStop: () -> Unit,
    onResumeTurn: (String) -> Unit,
    onKeepAsCard: () -> Unit,
    onShareTranscript: () -> Unit,
    onCopyText: (String) -> Unit,
    onPickPhoto: (Uri) -> Unit,
    onPickDocument: (Uri) -> Unit,
    onClearAttachment: () -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenMemory: () -> Unit,
    onSaveInteractiveHtml: (String, String) -> Unit,
    onOpenLivingCard: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    var followUpText by rememberSaveable { mutableStateOf("") }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onPickPhoto(uri) }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onPickDocument(uri) }

    LaunchedEffect(turns.size, liveStreamingText.length, isRunning) {
        if (turns.isNotEmpty()) {
            listState.animateScrollToItem(turns.lastIndex)
        }
    }

    val latestTurn = turns.lastOrNull()
    val canKeepAsCard = !isRunning &&
        latestTurn != null &&
        (latestTurn.assistantText.isNotBlank() || latestTurn.richCards.isNotEmpty()) &&
        latestTurn.richCards.none { it is FxRichCard.LivingCardRef }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .imePadding()
                .testTag("moment_sheet")
        ) {
            // Subtle pill handle + Clean Sheet Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title.ifBlank { "Moment" },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (turns.isNotEmpty()) {
                    IconButton(
                        onClick = onShareTranscript,
                        modifier = Modifier.testTag("moment_share_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share transcript",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("moment_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close moment",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            // Scrollable Conversation Thread
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                itemsIndexed(
                    items = turns,
                    key = { _, t -> t.turnId }
                ) { index, turn ->
                    val isLastTurn = index == turns.lastIndex
                    val showStreamingHere = isLastTurn && isRunning

                    MomentTurnItem(
                        turn = turn,
                        isLiveTurn = showStreamingHere,
                        liveNarration = if (showStreamingHere) liveNarration else "",
                        liveStreamingText = if (showStreamingHere) liveStreamingText else "",
                        showSubtleActivityDetails = showSubtleActivityDetails,
                        onResume = { onResumeTurn(turn.turnId) },
                        onCopyText = onCopyText,
                        onOpenNote = onOpenNote,
                        onOpenFile = onOpenFile,
                        onOpenMemory = onOpenMemory,
                        onSaveInteractiveHtml = onSaveInteractiveHtml,
                        onOpenLivingCard = onOpenLivingCard
                    )
                }

                if (turns.isEmpty() && isRunning) {
                    item {
                        MagicStatusPill(narration = liveNarration.ifBlank { "Thinking…" })
                    }
                }
            }

            // Optional Restrained "Keep as Living Card" Pill
            AnimatedVisibility(visible = canKeepAsCard) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onKeepAsCard()
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = LuminousPeriwinkle.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, LuminousPeriwinkle.copy(alpha = 0.42f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("quick_moment_keep_as_card_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = LuminousPeriwinkle,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = "Keep as Living Card",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                color = LuminousPeriwinkle
                            )
                        }
                    }
                }
            }

            // Inline Follow-Up Composer Pill
            MomentFollowUpBar(
                text = followUpText,
                onTextChange = { followUpText = it },
                isRunning = isRunning,
                attachment = pendingAttachment,
                onClearAttachment = onClearAttachment,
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
                    val prompt = followUpText
                    followUpText = ""
                    onSendFollowUp(prompt)
                },
                onStop = onStop
            )
        }
    }
}

@Composable
private fun MomentTurnItem(
    turn: MagicTurnUi,
    isLiveTurn: Boolean,
    liveNarration: String,
    liveStreamingText: String,
    showSubtleActivityDetails: Boolean,
    onResume: () -> Unit,
    onCopyText: (String) -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenMemory: () -> Unit,
    onSaveInteractiveHtml: (String, String) -> Unit,
    onOpenLivingCard: (String) -> Unit
) {
    var copiedFeedback by remember(turn.turnId) { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1600)
            copiedFeedback = false
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // User Prompt Bubble (right-aligned)
        if (turn.promptText.isNotBlank() || !turn.attachmentPath.isNullOrBlank() || !turn.attachmentName.isNullOrBlank()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (turn.attachmentType == "IMAGE" && !turn.attachmentPath.isNullOrBlank()) {
                    AsyncImage(
                        model = File(turn.attachmentPath),
                        contentDescription = "Attached photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(148.dp)
                            .clip(RoundedCornerShape(18.dp))
                    )
                } else if (!turn.attachmentName.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = LuminousPeriwinkle,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = turn.attachmentName,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (turn.promptText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, LuminousPeriwinkle.copy(alpha = 0.25f)),
                        modifier = Modifier.widthIn(max = 300.dp)
                    ) {
                        Text(
                            text = turn.promptText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        // Optional Subtle Activity Steps (if user enabled in Settings)
        if (showSubtleActivityDetails && turn.activitySteps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                turn.activitySteps.forEach { step ->
                    Text(
                        text = "• ${step.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (step.isError) WarmChampagne else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Live Narration Pill while streaming
        if (isLiveTurn) {
            MagicStatusPill(narration = liveNarration.ifBlank { "Thinking…" })
        }

        // Rich Cards (live timers, notes, files, memory, compute results, Living Card links)
        turn.richCards.forEach { card ->
            RichCardView(
                card = card,
                onOpenNote = onOpenNote,
                onOpenFile = onOpenFile,
                onOpenMemory = onOpenMemory,
                onSaveInteractiveHtml = onSaveInteractiveHtml,
                onOpenLivingCard = onOpenLivingCard
            )
        }

        // Assistant Editorial Markdown Reply
        val displayAnswer = buildString {
            if (turn.assistantText.isNotBlank()) append(turn.assistantText)
            if (isLiveTurn && liveStreamingText.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(liveStreamingText)
            }
        }.trim()

        if (displayAnswer.isNotBlank()) {
            AppleMarkdownText(text = displayAnswer)

            if (!isLiveTurn) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start
                ) {
                    IconButton(
                        onClick = {
                            onCopyText(displayAnswer)
                            copiedFeedback = true
                        },
                        modifier = Modifier.testTag("moment_copy_${turn.turnId}")
                    ) {
                        Icon(
                            imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = if (copiedFeedback) "Copied" else "Copy answer",
                            tint = if (copiedFeedback) AuroraMint else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Serene Interrupted / Error Recovery Banner with 1-tap Continue
        val isRecoverable = !isLiveTurn && (turn.status == "INTERRUPTED" || turn.status == "FAILED")
        if (isRecoverable) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = WarmChampagne.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, WarmChampagne.copy(alpha = 0.36f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (turn.status == "INTERRUPTED") "Paused unexpectedly" else "Couldn't finish",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = WarmChampagne
                        )
                        val detail = turn.errorMessage.orEmpty().ifBlank { "Tap continue to pick up cleanly." }
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onResume,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WarmChampagne,
                            contentColor = Color(0xFF1A1407)
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("moment_resume_${turn.turnId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Continue", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun MomentFollowUpBar(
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
            .padding(top = 6.dp, bottom = 14.dp)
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
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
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
                    modifier = Modifier.testTag("moment_attach_photo_button")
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
                    modifier = Modifier.testTag("moment_attach_doc_button")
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
                            text = if (isRunning) "Guide Flux…" else "Ask a follow-up…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(LuminousPeriwinkle),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = { if (canSend) onSubmit() }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("moment_followup_input")
                    )
                }

                IconButton(
                    onClick = {
                        if (isRunning && text.isBlank()) onStop()
                        else if (canSend) onSubmit()
                    },
                    enabled = isRunning || canSend,
                    modifier = Modifier.testTag("moment_followup_send_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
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
                            contentDescription = if (isRunning && text.isBlank()) "Stop" else "Send follow-up",
                            tint = when {
                                isRunning && text.isBlank() -> MaterialTheme.colorScheme.onErrorContainer
                                canSend -> MaterialTheme.colorScheme.onPrimary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Calm Recent Moments sheet triggered from Desk's History icon.
 * Tapping any session opens it straight into MomentSheet — zero second chat app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecentMomentsSheet(
    conversations: List<ConversationEntity>,
    onDismiss: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onShareConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .padding(bottom = 24.dp)
                .testTag("recent_moments_sheet")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent Moments",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("recent_moments_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close recent moments",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (conversations.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 42.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = "No recent moments yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Quick answers, timers, notes, and follow-up sessions appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = conversations,
                        key = { _, conv -> conv.id }
                    ) { _, conv ->
                        val isInterrupted = conv.status == "INTERRUPTED"
                        Surface(
                            onClick = { onSelectConversation(conv.id) },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                1.dp,
                                if (isInterrupted) WarmChampagne.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("recent_moment_row_${conv.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = conv.title.ifBlank { "Untitled moment" },
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = formatRelativeTime(conv.updatedAt),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (isInterrupted) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = WarmChampagne.copy(alpha = 0.16f)
                                            ) {
                                                Text(
                                                    text = "Paused",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = WarmChampagne,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { onShareConversation(conv.id) },
                                    modifier = Modifier.testTag("recent_moment_share_${conv.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = "Share transcript",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteConversation(conv.id) },
                                    modifier = Modifier.testTag("recent_moment_delete_${conv.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete moment",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(19.dp)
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
internal fun CardQuickActionsSheet(
    card: LivingCardEntity,
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onSaveToLibrary: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val accent = livingCardAccentColor(card.accentKey)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(bottom = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = livingCardIconFor(card.iconKey),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (card.subtitle.isNotBlank()) {
                        Text(
                            text = card.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            QuickActionRow(
                icon = if (card.pinned) Icons.Outlined.PushPin else Icons.Rounded.PushPin,
                label = if (card.pinned) "Unpin from top" else "Pin to top",
                tint = accent,
                onClick = onTogglePin
            )
            QuickActionRow(
                icon = Icons.Rounded.BookmarkAdd,
                label = "Save snapshot to Library",
                tint = AuroraMint,
                onClick = onSaveToLibrary
            )
            QuickActionRow(
                icon = Icons.Rounded.DeleteOutline,
                label = "Remove from Desk",
                tint = MaterialTheme.colorScheme.error,
                onClick = onRequestDelete
            )
        }
    }
}

@Composable
private fun QuickActionRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(21.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (tint == MaterialTheme.colorScheme.error) tint else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

internal fun formatRelativeTime(timestampMs: Long): String {
    val diff = (System.currentTimeMillis() - timestampMs).coerceAtLeast(0L)
    val mins = diff / 60_000L
    val hours = diff / 3_600_000L
    val days = diff / 86_400_000L
    return when {
        mins < 1L -> "Now"
        mins < 60L -> "${mins}m"
        hours < 24L -> "${hours}h"
        days == 1L -> "1d"
        else -> "${days}d"
    }
}
