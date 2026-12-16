package com.example.fx.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.example.data.local.CapabilityTrustLevel
import com.example.fx.FxParamSpec
import com.example.fx.FxParamType
import com.example.fx.FxRichCard
import com.example.fx.FxTool
import com.example.fx.FxToolContext
import com.example.fx.FxToolResult
import com.example.fx.FxToolSchema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

fun createDeviceUtilityTools(context: Context): List<FxTool> = listOf(
    object : FxTool {
        override val name = "device_time_now"
        override val packId = "utilities"
        override val friendlyTitle = "Check current date & time"
        override val activeNarration = "Checking the time…"
        override val description = "Get the user's current local date, time, day of week, and timezone."
        override val schema = FxToolSchema()
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val now = Date()
            val tz = TimeZone.getDefault()
            val formatted = SimpleDateFormat("EEEE, MMMM d, yyyy 'at' h:mm a", Locale.getDefault()).format(now)
            return FxToolResult(
                outputJson = JSONObject()
                    .put("formatted", formatted)
                    .put("timezone", tz.id)
                    .put("epochMillis", now.time),
                completedNarration = "Checked local time"
            )
        }
    },
    object : FxTool {
        override val name = "device_start_timer"
        override val packId = "utilities"
        override val friendlyTitle = "Start a live countdown timer"
        override val activeNarration = "Setting your timer…"
        override val description = "Start an interactive live countdown timer right inside the conversation."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("label", FxParamType.STRING, "Short friendly label like 'Focus sprint' or 'Tea steep'"),
                FxParamSpec("duration_seconds", FxParamType.INTEGER, "Duration in seconds (between 5 and 86400)")
            )
        )
        override val idempotent = false
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override fun approvalPrompt(args: JSONObject): String {
            val label = args.optString("label").ifBlank { "a timer" }
            return "Start the '$label' timer?"
        }

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val label = args.optString("label").trim().ifBlank { "Timer" }
            val seconds = args.optInt("duration_seconds", 300).coerceIn(5, 86_400)
            val endsAt = System.currentTimeMillis() + seconds * 1000L
            val timerId = "timer_${UUID.randomUUID().toString().take(8)}"
            return FxToolResult(
                outputJson = JSONObject()
                    .put("started", true)
                    .put("label", label)
                    .put("duration_seconds", seconds)
                    .put("ends_at_millis", endsAt),
                richCard = FxRichCard.TimerCard(
                    timerId = timerId,
                    label = label,
                    durationSeconds = seconds,
                    endsAtMillis = endsAt
                ),
                completedNarration = "Started '$label' timer"
            )
        }
    },
    object : FxTool {
        override val name = "device_calculate"
        override val packId = "utilities"
        override val friendlyTitle = "Calculate precisely"
        override val activeNarration = "Crunching the numbers…"
        override val description = "Evaluate a mathematical expression accurately (supports +, -, *, /, ^, parentheses, sqrt, sin, cos, tan)."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("expression", FxParamType.STRING, "Math expression, e.g. '(248.50 * 1.18) / 4'")
            )
        )
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val expr = args.optString("expression").trim()
            return try {
                val value = SimpleMathEvaluator(expr).evaluate()
                val formatted = if (value % 1.0 == 0.0 && value in -1e12..1e12) {
                    value.toLong().toString()
                } else {
                    String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
                }
                FxToolResult(
                    outputJson = JSONObject().put("expression", expr).put("result", formatted),
                    richCard = FxRichCard.CalculationCard(expression = expr, result = formatted),
                    completedNarration = "Calculated $formatted"
                )
            } catch (e: Exception) {
                FxToolResult(
                    outputJson = JSONObject().put("error", e.message ?: "Invalid math expression"),
                    isError = true
                )
            }
        }
    },
    object : FxTool {
        override val name = "device_clipboard_read"
        override val packId = "utilities"
        override val friendlyTitle = "Read clipboard text"
        override val activeNarration = "Checking your clipboard…"
        override val description = "Read the current plain text from the user's Android clipboard."
        override val schema = FxToolSchema()
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.ASK

        override fun approvalPrompt(args: JSONObject): String =
            "Allow Flux to read what's currently copied to your clipboard?"

        override suspend fun execute(args: JSONObject, toolContext: FxToolContext): FxToolResult =
            withContext(Dispatchers.Main) {
                val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val text = manager.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                FxToolResult(
                    outputJson = JSONObject().put("text", text).put("empty", text.isBlank()),
                    richCard = if (text.isNotBlank()) {
                        FxRichCard.ClipboardCard(
                            actionLabel = "Read from clipboard",
                            preview = text.take(120)
                        )
                    } else null,
                    completedNarration = "Checked clipboard"
                )
            }
    },
    object : FxTool {
        override val name = "device_clipboard_copy"
        override val packId = "utilities"
        override val friendlyTitle = "Copy text to clipboard"
        override val activeNarration = "Copying to your clipboard…"
        override val description = "Copy ready-to-paste text to the user's Android clipboard."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("text", FxParamType.STRING, "The text to place on the clipboard")
            )
        )
        override val idempotent = false
        override val defaultPolicy = CapabilityTrustLevel.ASK

        override fun approvalPrompt(args: JSONObject): String =
            "Copy this text to your clipboard?"

        override suspend fun execute(args: JSONObject, toolContext: FxToolContext): FxToolResult =
            withContext(Dispatchers.Main) {
                val text = args.optString("text")
                val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                manager.setPrimaryClip(ClipData.newPlainText("Flux", text))
                FxToolResult(
                    outputJson = JSONObject().put("copied", true).put("length", text.length),
                    richCard = FxRichCard.ClipboardCard(
                        actionLabel = "Copied to clipboard",
                        preview = text.take(120)
                    ),
                    completedNarration = "Copied to clipboard"
                )
            }
    },
    object : FxTool {
        override val name = "text_pattern_extract"
        override val packId = "utilities"
        override val friendlyTitle = "Extract patterns from text"
        override val activeNarration = "Scanning text patterns…"
        override val description = "Extract all regex matches from a block of text (useful for emails, prices, dates, or IDs)."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("pattern", FxParamType.STRING, "Regular expression pattern"),
                FxParamSpec("text", FxParamType.STRING, "Text to scan")
            )
        )
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override suspend fun execute(args: JSONObject, toolContext: FxToolContext): FxToolResult {
            val pattern = args.optString("pattern")
            val text = args.optString("text")
            return try {
                val matches = Regex(pattern).findAll(text).map { it.value }.take(50).toList()
                FxToolResult(
                    outputJson = JSONObject()
                        .put("matches", JSONArray(matches))
                        .put("count", matches.size),
                    completedNarration = "Found ${matches.size} match(es)"
                )
            } catch (e: Exception) {
                FxToolResult(
                    outputJson = JSONObject().put("error", e.message ?: "Invalid pattern"),
                    isError = true
                )
            }
        }
    }
)

private class SimpleMathEvaluator(private val input: String) {
    private var pos = -1
    private var ch = 0

    fun evaluate(): Double {
        nextChar()
        val x = parseExpression()
        if (pos < input.length) throw IllegalArgumentException("Unexpected character '${ch.toChar()}'")
        return x
    }

    private fun nextChar() {
        ch = if (++pos < input.length) input[pos].code else -1
    }

    private fun eat(charToEat: Int): Boolean {
        while (ch == ' '.code) nextChar()
        if (ch == charToEat) {
            nextChar()
            return true
        }
        return false
    }

    private fun parseExpression(): Double {
        var x = parseTerm()
        while (true) {
            x = when {
                eat('+'.code) -> x + parseTerm()
                eat('-'.code) -> x - parseTerm()
                else -> return x
            }
        }
    }

    private fun parseTerm(): Double {
        var x = parseFactor()
        while (true) {
            x = when {
                eat('*'.code) -> x * parseFactor()
                eat('/'.code) -> x / parseFactor()
                else -> return x
            }
        }
    }

    private fun parseFactor(): Double {
        if (eat('+'.code)) return parseFactor()
        if (eat('-'.code)) return -parseFactor()

        var x: Double
        val startPos = pos
        if (eat('('.code)) {
            x = parseExpression()
            if (!eat(')'.code)) throw IllegalArgumentException("Missing closing parenthesis")
        } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
            while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
            x = input.substring(startPos, pos).toDouble()
        } else if (ch in 'a'.code..'z'.code || ch in 'A'.code..'Z'.code) {
            while (ch in 'a'.code..'z'.code || ch in 'A'.code..'Z'.code) nextChar()
            val func = input.substring(startPos, pos).lowercase()
            x = when (func) {
                "pi" -> Math.PI
                "e" -> Math.E
                else -> {
                    val arg = parseFactor()
                    when (func) {
                        "sqrt" -> sqrt(arg)
                        "sin" -> sin(Math.toRadians(arg))
                        "cos" -> cos(Math.toRadians(arg))
                        "tan" -> tan(Math.toRadians(arg))
                        else -> throw IllegalArgumentException("Unknown function: $func")
                    }
                }
            }
        } else {
            throw IllegalArgumentException("Unexpected token at position $pos")
        }

        if (eat('^'.code)) x = x.pow(parseFactor())
        return x
    }
}
