package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.fx.FxApprovalDecision
import com.example.fx.FxApprovalRequest
import com.example.fx.FxRichCard
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.LuminousPeriwinkle
import com.example.ui.theme.WarmChampagne
import kotlinx.coroutines.delay

/**
 * Calm, atmospheric obsidian backdrop with a luminous aurora light field that gently
 * breathes when Flux is actively thinking or working.
 */
@Composable
fun AuroraAmbientBackdrop(
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "aurora_pulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "aurora_wave"
    )
    val bgColor = MaterialTheme.colorScheme.background

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = bgColor)
        val intensity = if (isActive) 0.16f + (pulse * 0.10f) else 0.08f
        val driftX = size.width * (0.25f + pulse * 0.50f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    LuminousPeriwinkle.copy(alpha = intensity),
                    Color.Transparent
                ),
                center = Offset(driftX, size.height * 0.08f),
                radius = size.width * 0.85f
            ),
            radius = size.width * 0.85f,
            center = Offset(driftX, size.height * 0.08f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    AuroraMint.copy(alpha = intensity * 0.65f),
                    Color.Transparent
                ),
                center = Offset(size.width - driftX * 0.6f, size.height * 0.14f),
                radius = size.width * 0.65f
            ),
            radius = size.width * 0.65f,
            center = Offset(size.width - driftX * 0.6f, size.height * 0.14f)
        )
    }
}

/**
 * Fluid frosted-glass capsule showing plain-English activity choreography as Flux works.
 */
@Composable
fun MagicStatusPill(
    narration: String,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pill_glow")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot_alpha"
    )

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.86f),
        border = BorderStroke(1.dp, LuminousPeriwinkle.copy(alpha = 0.32f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                LuminousPeriwinkle.copy(alpha = alpha),
                                AuroraMint.copy(alpha = alpha)
                            )
                        )
                    )
            )
            AnimatedContent(
                targetState = narration.ifBlank { "Thinking…" },
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) },
                label = "narration_morph"
            ) { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/**
 * Tactile dark-glass result cards materialized inline when Flux completes real Android actions.
 */
@Composable
fun RichCardView(
    card: FxRichCard,
    onOpenNote: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenMemory: () -> Unit,
    onSaveInteractiveHtml: (String, String) -> Unit,
    onOpenLivingCard: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    when (card) {
        is FxRichCard.TimerCard -> LiveTimerRichCard(card = card, modifier = modifier)
        is FxRichCard.NoteCard -> ActionRichCardShell(
            icon = Icons.Rounded.Bookmark,
            accent = AuroraMint,
            eyebrow = "Saved to Library · Tap to open",
            title = card.title,
            subtitle = card.preview,
            onClick = { onOpenNote(card.noteId) },
            modifier = modifier
        )
        is FxRichCard.FileCard -> ActionRichCardShell(
            icon = Icons.Rounded.Description,
            accent = LuminousPeriwinkle,
            eyebrow = "Document · ${formatCompactSize(card.sizeBytes)} · Tap to open",
            title = card.fileName,
            subtitle = card.summary,
            onClick = { onOpenFile(card.fileName) },
            modifier = modifier
        )
        is FxRichCard.MemoryCard -> ActionRichCardShell(
            icon = Icons.Rounded.Psychology,
            accent = LuminousPeriwinkle,
            eyebrow = "Remembered · ${card.category}",
            title = card.factKey,
            subtitle = card.factValue,
            onClick = onOpenMemory,
            modifier = modifier
        )
        is FxRichCard.WebSummaryCard -> ActionRichCardShell(
            icon = Icons.Rounded.Language,
            accent = AuroraMint,
            eyebrow = card.url.removePrefix("https://").removePrefix("http://").substringBefore("/"),
            title = card.title,
            subtitle = card.snippet,
            onClick = null,
            modifier = modifier
        )
        is FxRichCard.ClipboardCard -> ActionRichCardShell(
            icon = Icons.Rounded.ContentCopy,
            accent = AuroraMint,
            eyebrow = card.actionLabel,
            title = card.preview,
            subtitle = null,
            onClick = null,
            modifier = modifier
        )
        is FxRichCard.CalculationCard -> ActionRichCardShell(
            icon = Icons.Rounded.Calculate,
            accent = LuminousPeriwinkle,
            eyebrow = card.expression,
            title = card.result,
            subtitle = null,
            onClick = null,
            modifier = modifier
        )
        is FxRichCard.PhotoInsightCard -> ActionRichCardShell(
            icon = Icons.Rounded.PhotoCamera,
            accent = WarmChampagne,
            eyebrow = "Photo Insight",
            title = card.title,
            subtitle = card.detail,
            onClick = null,
            modifier = modifier
        )
        is FxRichCard.CodeResultCard -> CodeResultRichCard(
            card = card,
            modifier = modifier
        )
        is FxRichCard.InteractiveVisualCard -> InteractiveVisualRichCard(
            card = card,
            onSaveToLibrary = onSaveInteractiveHtml,
            modifier = modifier
        )
        is FxRichCard.LivingCardRef -> ActionRichCardShell(
            icon = Icons.Rounded.AutoAwesome,
            accent = LuminousPeriwinkle,
            eyebrow = buildString {
                append(if (card.isUpdate) "Living Card updated" else "Living Card on Desk")
                if (card.metricValue.isNotBlank()) {
                    append(" · ")
                    append(card.metricValue)
                }
                if (onOpenLivingCard != null) append(" · Tap to open")
            },
            title = card.title,
            subtitle = card.subtitle.ifBlank { card.metricLabel.ifBlank { null } },
            onClick = onOpenLivingCard?.let { open -> { open(card.cardId) } },
            modifier = modifier
        )
    }
}

@Composable
private fun ActionRichCardShell(
    icon: ImageVector,
    accent: Color,
    eyebrow: String,
    title: String,
    subtitle: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = eyebrow,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = eyebrow,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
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
    }
}

@Composable
private fun LiveTimerRichCard(
    card: FxRichCard.TimerCard,
    modifier: Modifier = Modifier
) {
    var remainingMs by remember(card.timerId, card.endsAtMillis) {
        mutableLongStateOf((card.endsAtMillis - System.currentTimeMillis()).coerceAtLeast(0L))
    }

    LaunchedEffect(card.timerId, card.endsAtMillis) {
        while (remainingMs > 0L) {
            delay(500L)
            remainingMs = (card.endsAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        }
    }

    val totalMs = (card.durationSeconds * 1000L).coerceAtLeast(1000L)
    val progress = (remainingMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    val finished = remainingMs <= 0L
    val accent = if (finished) AuroraMint else LuminousPeriwinkle

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = { if (finished) 1f else progress },
                    modifier = Modifier.fillMaxSize(),
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeWidth = 3.5.dp
                )
                Icon(
                    imageVector = if (finished) Icons.Rounded.CheckCircle else Icons.Rounded.Timer,
                    contentDescription = card.label,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (finished) "Timer complete" else "Live timer",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent
                )
                Text(
                    text = card.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = if (finished) "00:00" else formatCountdown(remainingMs),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Calm, plain-English Apple-style confirmation sheet whenever Flux requests a sensitive action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GentleApprovalSheet(
    request: FxApprovalRequest,
    onDecision: (FxApprovalDecision) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var allowForSession by remember(request.callId) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = { onDecision(FxApprovalDecision.DENY) },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(WarmChampagne.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = "Confirmation required",
                    tint = WarmChampagne,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = request.promptMessage,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (request.detailPreview.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = request.detailPreview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = allowForSession,
                    onCheckedChange = { allowForSession = it },
                    modifier = Modifier.testTag("approval_always_checkbox")
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Always allow this in this conversation",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { onDecision(FxApprovalDecision.DENY) },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("approval_deny_button"),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text("Not Now")
                }
                Button(
                    onClick = {
                        onDecision(
                            if (allowForSession) FxApprovalDecision.ALLOW_IN_SESSION
                            else FxApprovalDecision.ALLOW_ONCE
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("approval_allow_button"),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text("Allow")
                }
            }
        }
    }
}

private fun formatCountdown(millis: Long): String {
    val totalSeconds = (millis + 999L) / 1000L
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

private fun formatCompactSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.1f MB", bytes / (1024f * 1024f))
    }
}
