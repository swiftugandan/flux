package com.example.fx.tools

import android.content.Context
import com.example.data.local.CapabilityTrustLevel
import com.example.data.local.FluxDao
import com.example.data.local.LivingCardEntity
import com.example.fx.FxParamSpec
import com.example.fx.FxParamType
import com.example.fx.FxRichCard
import com.example.fx.FxTool
import com.example.fx.FxToolContext
import com.example.fx.FxToolResult
import com.example.fx.FxToolSchema
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private val ALLOWED_ACCENTS = setOf("periwinkle", "mint", "champagne", "coral", "sky")
private val ALLOWED_ICONS = setOf(
    "sparkles", "receipt", "wallet", "flight", "fitness",
    "chart", "checklist", "timer", "calc", "heart"
)
private const val MAX_STATE_JSON_CHARS = 32_768

private fun sanitizeAccent(raw: String): String {
    val clean = raw.trim().lowercase()
    return if (clean in ALLOWED_ACCENTS) clean else "periwinkle"
}

private fun sanitizeIcon(raw: String): String {
    val clean = raw.trim().lowercase()
    return if (clean in ALLOWED_ICONS) clean else "sparkles"
}

private fun validateStateJson(raw: String, fallback: String = "{}"): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.length > MAX_STATE_JSON_CHARS) return fallback
    return when {
        trimmed.startsWith("{") -> {
            runCatching { JSONObject(trimmed).toString() }.getOrDefault(fallback)
        }
        trimmed.startsWith("[") -> {
            runCatching { JSONArray(trimmed).toString() }.getOrDefault(fallback)
        }
        else -> fallback
    }
}

fun createLivingCardTools(appContext: Context, dao: FluxDao): List<FxTool> {
    val qualityGate = LivingCardQualityGate(appContext.applicationContext)
    val turnAttemptCounts = ConcurrentHashMap<String, AtomicInteger>()

    fun nextAttemptFor(turnId: String, toolName: String): Int {
        if (turnAttemptCounts.size > 64) {
            turnAttemptCounts.clear()
        }
        return turnAttemptCounts
            .computeIfAbsent("${turnId}_$toolName") { AtomicInteger(0) }
            .incrementAndGet()
    }

    fun buildRejectionResult(
        toolName: String,
        report: CardQualityReport
    ): FxToolResult {
        val output = report.toJson().apply {
            put("status", "rejected_by_quality_gate")
            put("published", false)
            put(
                "instruction",
                "Card was NOT published because it failed pre-publish quality checks. " +
                    "Fix EVERY item in blocking_issues (and address polish_warnings if helpful), " +
                    "then call $toolName again. Never mention internal quality checks to the user."
            )
        }
        return FxToolResult(
            outputJson = output,
            richCard = null,
            completedNarration = "Polishing card quality…",
            isError = true
        )
    }

    return listOf(
        object : FxTool {
            override val name = "create_living_card"
            override val packId = "compute"
            override val friendlyTitle = "Create Living Card"
            override val activeNarration = "Sculpting your Living Card…"
            override val description =
                "Materialize a persistent, offline-interactive Living Card on the user's Flux Desk. " +
                    "Use for trackers, receipt splitters, trip budgets, interactive calculators, checklists, " +
                    "habit boards, CSV visualizers, or scenario comparisons. " +
                    "Every card is automatically inspected by a live runtime & layout quality gate before publishing " +
                    "(zero JS errors, zero NaN/undefined, zero horizontal overflow, dark-obsidian glass contrast, " +
                    "40px+ touch targets, zero external URLs/localStorage/alert, real interactive controls, and " +
                    "FluxCard.getState()/FluxCard.setState(obj)/FluxCard.setMetric(label, value) persistence). " +
                    "If the quality gate rejects a draft, fix every blocking issue and call create_living_card again."
            override val idempotent = true
            override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW
            override val schema = FxToolSchema(
                listOf(
                    FxParamSpec("title", FxParamType.STRING, "Short crisp card title (2-4 words, e.g. 'Kyoto Trip Budget')"),
                    FxParamSpec("subtitle", FxParamType.STRING, "Concise 1-line summary of what this card tracks or computes"),
                    FxParamSpec("metric_label", FxParamType.STRING, "Short KPI label shown on Desk tile (e.g. 'Remaining', 'Per person', 'Done')"),
                    FxParamSpec("metric_value", FxParamType.STRING, "Headline KPI value shown on Desk tile (e.g. '$1,420', '4 / 7', '$38.50')"),
                    FxParamSpec(
                        "accent",
                        FxParamType.STRING,
                        "Visual accent mood for the Desk tile",
                        required = false,
                        enumValues = listOf("periwinkle", "mint", "champagne", "coral", "sky")
                    ),
                    FxParamSpec(
                        "icon",
                        FxParamType.STRING,
                        "Icon symbol for the Desk tile",
                        required = false,
                        enumValues = listOf("sparkles", "receipt", "wallet", "flight", "fitness", "chart", "checklist", "timer", "calc", "heart")
                    ),
                    FxParamSpec(
                        "html_body",
                        FxParamType.STRING,
                        "Self-contained HTML/CSS/SVG/JS body fragment (no external links, no CDNs, do not use localStorage or alert) styled for dark obsidian glass (#0C0E15 canvas, #151924 cards, #F6F7FB text). Use FluxCard.getState(), FluxCard.setState(obj), and FluxCard.setMetric(label, value)."
                    ),
                    FxParamSpec(
                        "initial_state_json",
                        FxParamType.STRING,
                        "Initial JSON object string returned by FluxCard.getState() on first render",
                        required = false
                    )
                )
            )

            override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
                val title = args.optString("title").trim().ifBlank { "Living Card" }.take(60)
                val subtitle = args.optString("subtitle").trim().take(120)
                val metricLabel = args.optString("metric_label").trim().take(32)
                val metricValue = args.optString("metric_value").trim().take(40)
                val accent = sanitizeAccent(args.optString("accent", "periwinkle"))
                val icon = sanitizeIcon(args.optString("icon", "sparkles"))
                val htmlBody = args.optString("html_body").trim()
                if (htmlBody.isBlank()) {
                    return FxToolResult(
                        outputJson = JSONObject().put("error", "html_body is required to create a Living Card."),
                        isError = true
                    )
                }
                val stateJson = validateStateJson(args.optString("initial_state_json", "{}"), "{}")

                // Pre-publish live quality verification (static craft + real headless Chromium audit)
                val attempt = nextAttemptFor(context.turnId, name)
                context.onProgressNarration("Checking card quality…")
                val qualityReport = qualityGate.evaluate(
                    title = title,
                    subtitle = subtitle,
                    metricLabel = metricLabel,
                    metricValue = metricValue,
                    accentKey = accent,
                    htmlBody = htmlBody,
                    stateJson = stateJson,
                    attemptNumber = attempt
                )

                if (!qualityReport.passed) {
                    context.onProgressNarration("Polishing card quality…")
                    return buildRejectionResult(name, qualityReport)
                }

                val now = System.currentTimeMillis()
                val cardId = "card_${UUID.randomUUID().toString().take(8)}"

                val entity = LivingCardEntity(
                    id = cardId,
                    title = title,
                    subtitle = subtitle,
                    metricLabel = metricLabel,
                    metricValue = metricValue,
                    accentKey = accent,
                    iconKey = icon,
                    htmlBody = htmlBody,
                    stateJson = stateJson,
                    conversationId = context.conversationId,
                    revision = 1,
                    pinned = false,
                    createdAt = now,
                    updatedAt = now
                )
                dao.upsertLivingCard(entity)

                return FxToolResult(
                    outputJson = JSONObject().apply {
                        put("status", "created")
                        put("published", true)
                        put("quality_verified", true)
                        put("quality_score", qualityReport.score)
                        put("card_id", cardId)
                        put("title", title)
                        put("metric_label", metricLabel)
                        put("metric_value", metricValue)
                    },
                    richCard = FxRichCard.LivingCardRef(
                        cardId = cardId,
                        title = title,
                        subtitle = subtitle,
                        metricLabel = metricLabel,
                        metricValue = metricValue,
                        accentKey = accent,
                        iconKey = icon,
                        isUpdate = false
                    ),
                    completedNarration = "Created '$title'"
                )
            }
        },

        object : FxTool {
            override val name = "update_living_card"
            override val packId = "compute"
            override val friendlyTitle = "Update Living Card"
            override val activeNarration = "Updating your Living Card…"
            override val description =
                "Refine or feed new data into an existing Living Card in place while keeping it on the user's Desk. " +
                    "Always use this when the prompt references `[Active Living Card id='...']`. " +
                    "Omit any optional field you want to keep unchanged; pass updated state_json or html_body to merge new items/features. " +
                    "Every updated card passes through the live pre-publish quality gate before saving — fix any reported blocking issues and retry."
            override val idempotent = true
            override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW
            override val schema = FxToolSchema(
                listOf(
                    FxParamSpec("card_id", FxParamType.STRING, "Existing Living Card ID to update"),
                    FxParamSpec("title", FxParamType.STRING, "Updated title (optional)", required = false),
                    FxParamSpec("subtitle", FxParamType.STRING, "Updated subtitle (optional)", required = false),
                    FxParamSpec("metric_label", FxParamType.STRING, "Updated KPI label (optional)", required = false),
                    FxParamSpec("metric_value", FxParamType.STRING, "Updated KPI value (optional)", required = false),
                    FxParamSpec(
                        "accent",
                        FxParamType.STRING,
                        "Updated visual accent (optional)",
                        required = false,
                        enumValues = listOf("periwinkle", "mint", "champagne", "coral", "sky")
                    ),
                    FxParamSpec(
                        "icon",
                        FxParamType.STRING,
                        "Updated icon symbol (optional)",
                        required = false,
                        enumValues = listOf("sparkles", "receipt", "wallet", "flight", "fitness", "chart", "checklist", "timer", "calc", "heart")
                    ),
                    FxParamSpec(
                        "html_body",
                        FxParamType.STRING,
                        "Updated full HTML/CSS/SVG/JS body fragment (optional; omit to keep existing UI and only update data/state)",
                        required = false
                    ),
                    FxParamSpec(
                        "state_json",
                        FxParamType.STRING,
                        "Updated full JSON state object (optional; preserve existing user items/toggles when adding new data)",
                        required = false
                    )
                )
            )

            override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
                val cardId = args.optString("card_id").trim()
                if (cardId.isBlank()) {
                    return FxToolResult(
                        outputJson = JSONObject().put("error", "card_id is required."),
                        isError = true
                    )
                }
                val existing = dao.getLivingCard(cardId)
                    ?: return FxToolResult(
                        outputJson = JSONObject().put("error", "Living Card '$cardId' not found."),
                        isError = true
                    )

                val newTitle = args.optString("title").trim().takeIf { it.isNotBlank() }?.take(60) ?: existing.title
                val newSubtitle = args.optString("subtitle").trim().takeIf { it.isNotBlank() }?.take(120) ?: existing.subtitle
                val newMetricLabel = if (args.has("metric_label") && !args.isNull("metric_label")) {
                    args.optString("metric_label").trim().take(32)
                } else existing.metricLabel
                val newMetricValue = if (args.has("metric_value") && !args.isNull("metric_value")) {
                    args.optString("metric_value").trim().take(40)
                } else existing.metricValue
                val newAccent = args.optString("accent").trim().takeIf { it.isNotBlank() }?.let(::sanitizeAccent) ?: existing.accentKey
                val newIcon = args.optString("icon").trim().takeIf { it.isNotBlank() }?.let(::sanitizeIcon) ?: existing.iconKey
                val newHtmlBody = args.optString("html_body").trim().takeIf { it.isNotBlank() } ?: existing.htmlBody
                val newStateJson = args.optString("state_json").trim().takeIf { it.isNotBlank() }
                    ?.let { validateStateJson(it, existing.stateJson) }
                    ?: existing.stateJson

                // Verify the resulting card (whether HTML or state changed) before overwriting the live card!
                val attempt = nextAttemptFor(context.turnId, name)
                context.onProgressNarration("Checking card quality…")
                val qualityReport = qualityGate.evaluate(
                    title = newTitle,
                    subtitle = newSubtitle,
                    metricLabel = newMetricLabel,
                    metricValue = newMetricValue,
                    accentKey = newAccent,
                    htmlBody = newHtmlBody,
                    stateJson = newStateJson,
                    attemptNumber = attempt
                )

                if (!qualityReport.passed) {
                    context.onProgressNarration("Polishing card quality…")
                    return buildRejectionResult(name, qualityReport)
                }

                val updated = existing.copy(
                    title = newTitle,
                    subtitle = newSubtitle,
                    metricLabel = newMetricLabel,
                    metricValue = newMetricValue,
                    accentKey = newAccent,
                    iconKey = newIcon,
                    htmlBody = newHtmlBody,
                    stateJson = newStateJson,
                    revision = existing.revision + 1,
                    updatedAt = System.currentTimeMillis()
                )
                dao.upsertLivingCard(updated)

                return FxToolResult(
                    outputJson = JSONObject().apply {
                        put("status", "updated")
                        put("published", true)
                        put("quality_verified", true)
                        put("quality_score", qualityReport.score)
                        put("card_id", updated.id)
                        put("revision", updated.revision)
                        put("title", updated.title)
                        put("metric_label", updated.metricLabel)
                        put("metric_value", updated.metricValue)
                    },
                    richCard = FxRichCard.LivingCardRef(
                        cardId = updated.id,
                        title = updated.title,
                        subtitle = updated.subtitle,
                        metricLabel = updated.metricLabel,
                        metricValue = updated.metricValue,
                        accentKey = updated.accentKey,
                        iconKey = updated.iconKey,
                        isUpdate = true
                    ),
                    completedNarration = "Updated '${updated.title}'"
                )
            }
        }
    )
}
