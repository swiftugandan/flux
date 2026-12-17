package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.local.LivingCardEntity
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.LuminousPeriwinkle
import com.example.ui.theme.WarmChampagne
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream

private const val MAX_BRIDGE_STATE_BYTES = 32_768

@Volatile
private var cachedFluxUiKitJs: String? = null

internal fun loadFluxUiKitJs(context: Context): String {
    cachedFluxUiKitJs?.let { return it }
    val loaded = runCatching {
        context.applicationContext.assets.open("flux_ui_kit.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrDefault("")
    cachedFluxUiKitJs = loaded
    return loaded
}

fun livingCardAccentColor(accentKey: String): Color = when (accentKey.lowercase()) {
    "mint" -> AuroraMint
    "champagne" -> WarmChampagne
    "coral" -> Color(0xFFFF7E8D)
    "sky" -> Color(0xFF6BCBFF)
    else -> LuminousPeriwinkle
}

fun livingCardAccentHex(accentKey: String): String = when (accentKey.lowercase()) {
    "mint" -> "#4CE0B3"
    "champagne" -> "#F5C77E"
    "coral" -> "#FF7E8D"
    "sky" -> "#6BCBFF"
    else -> "#7B93FF"
}

private fun hexToRgbTriplet(hex: String): String {
    val clean = hex.removePrefix("#")
    if (clean.length != 6) return "123, 147, 255"
    val r = clean.substring(0, 2).toIntOrNull(16) ?: 123
    val g = clean.substring(2, 4).toIntOrNull(16) ?: 147
    val b = clean.substring(4, 6).toIntOrNull(16) ?: 255
    return "$r, $g, $b"
}

fun livingCardIconFor(iconKey: String): ImageVector = when (iconKey.lowercase()) {
    "receipt" -> Icons.Rounded.ReceiptLong
    "wallet" -> Icons.Rounded.AccountBalanceWallet
    "flight" -> Icons.Rounded.FlightTakeoff
    "fitness" -> Icons.Rounded.FitnessCenter
    "chart" -> Icons.Rounded.AutoGraph
    "checklist" -> Icons.Rounded.Checklist
    "timer" -> Icons.Rounded.Timer
    "calc" -> Icons.Rounded.Calculate
    "heart" -> Icons.Rounded.Favorite
    else -> Icons.Rounded.AutoAwesome
}

private class FluxCardJsBridge(
    private val onState: (String) -> Unit,
    private val onMetric: (String, String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun saveState(rawJson: String?) {
        if (rawJson.isNullOrBlank() || rawJson.length > MAX_BRIDGE_STATE_BYTES) return
        val trimmed = rawJson.trim()
        val validated = when {
            trimmed.startsWith("{") -> runCatching { JSONObject(trimmed).toString() }.getOrNull()
            trimmed.startsWith("[") -> runCatching { JSONArray(trimmed).toString() }.getOrNull()
            else -> null
        } ?: return
        mainHandler.post { onState(validated) }
    }

    @JavascriptInterface
    fun saveMetric(label: String?, value: String?) {
        val cleanLabel = (label ?: "")
            .replace(Regex("[\\r\\n\\t\\p{Cntrl}]"), " ")
            .trim()
            .take(32)
        val cleanValue = (value ?: "")
            .replace(Regex("[\\r\\n\\t\\p{Cntrl}]"), " ")
            .trim()
            .take(40)
        if (cleanLabel.isEmpty() && cleanValue.isEmpty()) return
        mainHandler.post { onMetric(cleanLabel, cleanValue) }
    }
}

/**
 * Hardened, zero-network, zero-file-access sandboxed WebView that powers Living Cards.
 * Loads Base64-encoded UTF-8 HTML so `#` hex colors and `%` operators never truncate,
 * exposes a minimal frozen `window.FluxCard` bridge (`getState`, `setState`, `setMetric`),
 * and reloads only when cardId/revision/html changes.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility", "JavascriptInterface")
@Composable
fun LivingCardWebView(
    cardId: String,
    revision: Int,
    accentKey: String,
    htmlBody: String,
    initialStateJson: String,
    onStateChanged: (String) -> Unit,
    onMetricChanged: (label: String, value: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnState by rememberUpdatedState(onStateChanged)
    val currentOnMetric by rememberUpdatedState(onMetricChanged)
    val reloadKey = "${cardId}_r${revision}_${htmlBody.hashCode()}"

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            object : WebView(ctx) {
                override fun onTouchEvent(event: MotionEvent?): Boolean {
                    when (event?.actionMasked) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                            parent?.requestDisallowInterceptTouchEvent(true)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    return super.onTouchEvent(event)
                }
            }.apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(AndroidColor.parseColor("#0C0E15"))
                isVerticalScrollBarEnabled = true
                isHorizontalScrollBarEnabled = false
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.blockNetworkLoads = true
                settings.blockNetworkImage = true
                settings.domStorageEnabled = false
                settings.databaseEnabled = false
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                settings.setSupportMultipleWindows(false)
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                settings.useWideViewPort = false
                settings.loadWithOverviewMode = false

                addJavascriptInterface(
                    FluxCardJsBridge(
                        onState = { currentOnState(it) },
                        onMetric = { label, value -> currentOnMetric(label, value) }
                    ),
                    "__FluxNative"
                )

                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean = true

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val scheme = request?.url?.scheme?.lowercase()
                        if (scheme == "data" || scheme == "about") {
                            return null
                        }
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            403,
                            "Blocked",
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0))
                        )
                    }
                }

                tag = reloadKey
                loadHtmlSafely(
                    buildLivingCardDocument(
                        context = ctx,
                        htmlBody = htmlBody,
                        initialStateJson = initialStateJson,
                        accentHex = livingCardAccentHex(accentKey)
                    )
                )
            }
        },
        update = { webView ->
            if (webView.tag != reloadKey) {
                webView.tag = reloadKey
                webView.loadHtmlSafely(
                    buildLivingCardDocument(
                        context = webView.context,
                        htmlBody = htmlBody,
                        initialStateJson = initialStateJson,
                        accentHex = livingCardAccentHex(accentKey)
                    )
                )
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.removeJavascriptInterface("__FluxNative")
            webView.loadUrl("about:blank")
            webView.destroy()
        }
    )
}

internal fun WebView.loadHtmlSafely(htmlDocument: String) {
    val encoded = Base64.encodeToString(
        htmlDocument.toByteArray(Charsets.UTF_8),
        Base64.NO_WRAP
    )
    loadData(encoded, "text/html", "base64")
}

fun buildStandaloneExportHtml(context: Context, card: LivingCardEntity): String {
    return buildLivingCardDocument(
        context = context,
        htmlBody = card.htmlBody,
        initialStateJson = card.stateJson,
        accentHex = livingCardAccentHex(card.accentKey)
    )
}

private fun escapeJsonForInlineScript(rawJson: String): String {
    val trimmed = rawJson.trim().ifBlank { "{}" }
    val valid = when {
        trimmed.startsWith("{") -> runCatching { JSONObject(trimmed).toString() }.getOrDefault("{}")
        trimmed.startsWith("[") -> runCatching { JSONArray(trimmed).toString() }.getOrDefault("[]")
        else -> "{}"
    }
    return valid
        .replace("</", "<\\/")
        .replace("\u2028", "\\u2028")
        .replace("\u2029", "\\u2029")
}

/**
 * Strips accidental markdown fences or outer <!DOCTYPE>/<html>/<head>/<body> wrappers
 * while preserving any inline <style> and <script> blocks so generated cards always render cleanly.
 */
internal fun normalizeHtmlBodyFragment(rawHtml: String): Pair<String, String> {
    var cleaned = rawHtml.trim()
    // Strip ```html ... ``` fences if the model accidentally included them
    if (cleaned.startsWith("```")) {
        cleaned = cleaned.replaceFirst(Regex("^```[a-zA-Z]*\\s*"), "")
        if (cleaned.endsWith("```")) {
            cleaned = cleaned.removeSuffix("```").trim()
        }
    }

    // Remove disallowed tags
    cleaned = cleaned
        .replace(Regex("<(meta|link|iframe|object|embed|base)\\b[^>]*>", RegexOption.IGNORE_CASE), "")
        .replace(Regex("</(iframe|object|embed)>", RegexOption.IGNORE_CASE), "")

    // If the model emitted a full HTML document, preserve head <style>/<script> blocks and extract <body> contents
    val bodyMatch = Regex("<body[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE).find(cleaned)
    if (bodyMatch != null) {
        val headExtras = StringBuilder()
        val headMatch = Regex("<head[^>]*>([\\s\\S]*?)</head>", RegexOption.IGNORE_CASE).find(cleaned)
        if (headMatch != null) {
            Regex("<(style|script)[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE)
                .findAll(headMatch.groupValues[1])
                .forEach { headExtras.appendLine(it.value) }
        }
        return headExtras.toString() to bodyMatch.groupValues[1].trim()
    }

    // Strip stray document tags if partially formed
    cleaned = cleaned
        .replace(Regex("<!DOCTYPE[^>]*>", RegexOption.IGNORE_CASE), "")
        .replace(Regex("</?(html|head|body)[^>]*>", RegexOption.IGNORE_CASE), "")
        .trim()

    return "" to cleaned
}

internal fun buildLivingCardDocument(
    context: Context,
    htmlBody: String,
    initialStateJson: String,
    accentHex: String
): String {
    val (extraHeadStyles, sanitizedBody) = normalizeHtmlBodyFragment(htmlBody)
    val safeInitialState = escapeJsonForInlineScript(initialStateJson)
    val accentRgb = hexToRgbTriplet(accentHex)
    val fluxUiKitJs = loadFluxUiKitJs(context).replace("</script>", "<\\/script>")

    return """
        <!DOCTYPE html>
        <html lang="en">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
          <link rel="icon" href="data:," />
          <meta http-equiv="Content-Security-Policy"
                content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:;" />
          <style>
            :root {
              --bg: #0C0E15;
              --card: rgba(22, 26, 38, 0.90);
              --card-solid: #151924;
              --card-elevated: #1E2436;
              --text: #F6F7FB;
              --muted: #98A3BC;
              --subtle: #6E7891;
              --accent: $accentHex;
              --accent-rgb: $accentRgb;
              --mint: #4CE0B3;
              --champagne: #F5C77E;
              --coral: #FF7E8D;
              --sky: #6BCBFF;
              --border: rgba(255, 255, 255, 0.09);
              --border-strong: rgba(255, 255, 255, 0.16);
              --specular: inset 0 1px 0 rgba(255, 255, 255, 0.08);
            }
            * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
            html, body {
              margin: 0;
              padding: 16px 16px 28px 16px;
              min-height: 100%;
              background-color: var(--bg);
              background-image: radial-gradient(ellipse 90% 260px at 50% -30px, rgba(var(--accent-rgb), 0.18), transparent 72%);
              background-repeat: no-repeat;
              color: var(--text);
              font-family: -apple-system, BlinkMacSystemFont, "SF Pro Display", "SF Pro Text", "Segoe UI", Roboto, sans-serif;
              font-size: 15px;
              line-height: 1.48;
              overflow-x: hidden;
              font-variant-numeric: tabular-nums;
              -webkit-font-smoothing: antialiased;
            }
            @keyframes fluxFadeUp {
              from { opacity: 0; transform: translateY(6px); }
              to { opacity: 1; transform: translateY(0); }
            }
            h1, h2, h3 {
              margin: 0 0 6px 0;
              font-weight: 600;
              letter-spacing: -0.025em;
              color: var(--text);
            }
            h1 { font-size: 24px; line-height: 1.2; }
            h2 { font-size: 18px; line-height: 1.28; }
            h3 { font-size: 15px; line-height: 1.35; }
            p { margin: 0 0 10px 0; color: var(--muted); }
            .eyebrow {
              font-size: 11px;
              font-weight: 600;
              letter-spacing: 0.08em;
              text-transform: uppercase;
              color: var(--muted);
            }
            .hero {
              background: linear-gradient(155deg, rgba(var(--accent-rgb), 0.18) 0%, rgba(20, 24, 36, 0.96) 68%);
              border: 1px solid rgba(var(--accent-rgb), 0.34);
              border-radius: 24px;
              padding: 20px;
              margin-bottom: 14px;
              box-shadow: var(--specular), 0 14px 36px rgba(0, 0, 0, 0.34);
              animation: fluxFadeUp 0.28s cubic-bezier(0.22, 1, 0.36, 1) both;
            }
            .card {
              background: var(--card);
              border: 1px solid var(--border);
              border-radius: 20px;
              padding: 16px;
              margin-bottom: 12px;
              box-shadow: var(--specular), 0 8px 24px rgba(0, 0, 0, 0.22);
              animation: fluxFadeUp 0.32s cubic-bezier(0.22, 1, 0.36, 1) both;
            }
            .stat-grid {
              display: grid;
              grid-template-columns: repeat(2, minmax(0, 1fr));
              gap: 10px;
              margin-bottom: 12px;
            }
            .stat-tile {
              background: rgba(255, 255, 255, 0.035);
              border: 1px solid var(--border);
              border-radius: 18px;
              padding: 14px;
              box-shadow: var(--specular);
            }
            .row {
              display: flex;
              align-items: center;
              justify-content: space-between;
              gap: 12px;
            }
            .list-row {
              display: flex;
              align-items: center;
              justify-content: space-between;
              gap: 12px;
              padding: 12px 0;
              border-bottom: 1px solid rgba(255, 255, 255, 0.06);
            }
            .list-row:last-child { border-bottom: none; padding-bottom: 2px; }
            .pill, .chip {
              display: inline-flex;
              align-items: center;
              justify-content: center;
              gap: 6px;
              padding: 7px 13px;
              border-radius: 999px;
              background: rgba(255, 255, 255, 0.06);
              border: 1px solid var(--border);
              color: var(--text);
              font-size: 13px;
              font-weight: 500;
              transition: background 0.16s ease, border-color 0.16s ease, transform 0.12s ease;
            }
            .chip { min-height: 40px; cursor: pointer; }
            .chip.active, .pill.accent {
              background: rgba(var(--accent-rgb), 0.20);
              border-color: rgba(var(--accent-rgb), 0.52);
              color: var(--accent);
            }
            .segmented {
              display: flex;
              padding: 4px;
              border-radius: 999px;
              background: rgba(255, 255, 255, 0.05);
              border: 1px solid var(--border);
              gap: 4px;
            }
            .seg-btn {
              flex: 1;
              min-height: 40px;
              padding: 8px 12px;
              border-radius: 999px;
              border: none;
              background: transparent;
              color: var(--muted);
              font-size: 13px;
              font-weight: 600;
              box-shadow: none;
            }
            .seg-btn.active {
              background: var(--card-elevated);
              color: var(--text);
              box-shadow: var(--specular), 0 4px 12px rgba(0, 0, 0, 0.25);
            }
            .metric-xl {
              font-size: 38px;
              font-weight: 700;
              line-height: 1.08;
              letter-spacing: -0.04em;
              font-variant-numeric: tabular-nums;
              color: var(--text);
            }
            .metric {
              font-size: 26px;
              font-weight: 700;
              line-height: 1.15;
              letter-spacing: -0.03em;
              font-variant-numeric: tabular-nums;
              color: var(--text);
            }
            .progress-track {
              width: 100%;
              height: 8px;
              border-radius: 999px;
              background: rgba(255, 255, 255, 0.08);
              overflow: hidden;
            }
            .progress-fill {
              height: 100%;
              border-radius: 999px;
              background: linear-gradient(90deg, var(--accent), var(--mint));
              transition: width 0.35s cubic-bezier(0.22, 1, 0.36, 1);
            }
            button {
              min-height: 44px;
              padding: 10px 16px;
              border-radius: 999px;
              border: 1px solid var(--border-strong);
              background: var(--card-elevated);
              color: var(--text);
              font-size: 14px;
              font-weight: 600;
              letter-spacing: -0.01em;
              cursor: pointer;
              box-shadow: var(--specular);
              transition: transform 0.12s ease, background 0.16s ease, border-color 0.16s ease;
            }
            button:active { transform: scale(0.97); }
            button.primary {
              background: linear-gradient(135deg, var(--accent), rgba(var(--accent-rgb), 0.82));
              color: #0B0D14;
              border-color: transparent;
              box-shadow: 0 6px 20px rgba(var(--accent-rgb), 0.34);
            }
            button.ghost {
              background: rgba(255, 255, 255, 0.04);
              border-color: var(--border);
              box-shadow: none;
            }
            input[type="text"], input[type="number"], select, textarea {
              width: 100%;
              min-height: 44px;
              padding: 10px 14px;
              border-radius: 14px;
              border: 1px solid var(--border);
              background: rgba(12, 15, 24, 0.85);
              color: var(--text);
              font-size: 15px;
              outline: none;
              transition: border-color 0.16s ease, box-shadow 0.16s ease;
            }
            input[type="text"]:focus, input[type="number"]:focus, select:focus, textarea:focus {
              border-color: var(--accent);
              box-shadow: 0 0 0 3px rgba(var(--accent-rgb), 0.22);
            }
            input[type="range"] {
              -webkit-appearance: none;
              appearance: none;
              width: 100%;
              height: 6px;
              margin: 14px 0;
              border-radius: 999px;
              background: rgba(255, 255, 255, 0.12);
              outline: none;
            }
            input[type="range"]::-webkit-slider-thumb {
              -webkit-appearance: none;
              appearance: none;
              width: 24px;
              height: 24px;
              border-radius: 50%;
              background: var(--accent);
              border: 2px solid #0C0E15;
              box-shadow: 0 2px 10px rgba(var(--accent-rgb), 0.55);
              cursor: pointer;
            }
            input[type="checkbox"] {
              width: 22px;
              height: 22px;
              accent-color: var(--accent);
              cursor: pointer;
            }
            svg { max-width: 100%; height: auto; display: block; }
            /* ── FluxUI Web Component Dark-Glass Skin (data-* state-driven) ── */
            flux-ring, flux-sparkline, flux-bar-chart, flux-tabs, flux-panel,
            flux-accordion, flux-accordion-item, flux-chips, flux-stepper, flux-slider, flux-switch {
              display: block;
            }
            .fx-ring-wrap { display: flex; align-items: center; gap: 16px; }
            .fx-ring-svg-box { position: relative; flex-shrink: 0; display: grid; place-items: center; }
            .fx-ring-center { position: absolute; inset: 0; display: grid; place-items: center; text-align: center; }
            .fx-ring-val { font-size: 20px; font-weight: 700; letter-spacing: -0.03em; color: var(--text); }
            .fx-ring-meta { min-width: 0; }
            .fx-ring-label { font-size: 16px; font-weight: 600; color: var(--text); letter-spacing: -0.02em; }
            .fx-ring-sub { font-size: 13px; color: var(--muted); margin-top: 2px; }
            .fx-bars { display: flex; flex-direction: column; gap: 12px; }
            .fx-bar-head { display: flex; justify-content: space-between; align-items: baseline; margin-bottom: 6px; gap: 10px; }
            .fx-bar-label { font-size: 13px; font-weight: 500; color: var(--text); }
            .fx-bar-val { font-size: 13px; font-weight: 600; color: var(--muted); font-variant-numeric: tabular-nums; }
            flux-tabs { margin-bottom: 12px; }
            flux-tabs > flux-tab {
              display: inline-flex; align-items: center; justify-content: center;
              min-height: 40px; padding: 8px 14px; border-radius: 999px;
              font-size: 13px; font-weight: 600; color: var(--muted);
              background: rgba(255, 255, 255, 0.04); border: 1px solid var(--border);
              margin: 0 6px 8px 0; cursor: pointer;
              transition: background 0.16s ease, color 0.16s ease, border-color 0.16s ease;
            }
            flux-tab[data-state="active"] {
              background: rgba(var(--accent-rgb), 0.22);
              border-color: rgba(var(--accent-rgb), 0.55);
              color: var(--text);
              box-shadow: var(--specular);
            }
            flux-panel[data-state="open"] { animation: fluxFadeUp 0.22s ease both; }
            flux-accordion-item {
              background: var(--card); border: 1px solid var(--border);
              border-radius: 18px; margin-bottom: 10px; overflow: hidden;
              box-shadow: var(--specular);
            }
            .fx-acc-trigger {
              width: 100%; min-height: 48px; padding: 12px 16px; border: none; border-radius: 0;
              background: transparent; box-shadow: none; display: flex; align-items: center;
              justify-content: space-between; gap: 12px; text-align: left;
            }
            .fx-acc-title { font-size: 15px; font-weight: 600; color: var(--text); }
            .fx-acc-right { display: inline-flex; align-items: center; gap: 8px; }
            .fx-acc-meta { font-size: 13px; font-weight: 600; color: var(--accent); }
            .fx-acc-chev { color: var(--muted); transition: transform 0.2s ease; display: inline-block; }
            flux-accordion-item[data-state="open"] .fx-acc-chev { transform: rotate(180deg); }
            .fx-acc-body { padding: 0 16px 16px 16px; border-top: 1px solid rgba(255, 255, 255, 0.06); }
            flux-chips { display: flex; flex-wrap: wrap; gap: 8px; }
            flux-chip {
              display: inline-flex; align-items: center; justify-content: center;
              min-height: 40px; padding: 8px 14px; border-radius: 999px;
              font-size: 13px; font-weight: 500; color: var(--muted);
              background: rgba(255, 255, 255, 0.05); border: 1px solid var(--border);
              cursor: pointer; transition: all 0.16s ease;
            }
            flux-chip[data-selected="true"] {
              background: rgba(var(--accent-rgb), 0.22);
              border-color: rgba(var(--accent-rgb), 0.56);
              color: var(--accent); font-weight: 600;
            }
            .fx-stepper-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
            .fx-stepper-label { font-size: 14px; font-weight: 500; color: var(--text); }
            .fx-stepper-pill {
              display: inline-flex; align-items: center; gap: 6px; padding: 3px;
              border-radius: 999px; background: rgba(255, 255, 255, 0.05); border: 1px solid var(--border);
            }
            .fx-step-btn {
              min-width: 40px; min-height: 40px; padding: 0; border-radius: 999px;
              font-size: 18px; line-height: 1; display: grid; place-items: center;
            }
            .fx-step-btn:disabled { opacity: 0.35; }
            .fx-step-val { min-width: 36px; text-align: center; font-size: 15px; font-weight: 700; color: var(--text); }
            .fx-slider-wrap { padding: 4px 0; }
            .fx-slider-head { display: flex; justify-content: space-between; align-items: baseline; gap: 12px; margin-bottom: 4px; }
            .fx-slider-label { font-size: 14px; font-weight: 500; color: var(--text); }
            .fx-slider-readout { font-size: 14px; font-weight: 700; color: var(--accent); font-variant-numeric: tabular-nums; }
            .fx-switch-row {
              width: 100%; min-height: 48px; padding: 6px 0; border: none; border-radius: 0;
              background: transparent; box-shadow: none; display: flex; align-items: center;
              justify-content: space-between; gap: 14px; text-align: left;
            }
            .fx-switch-copy { display: flex; flex-direction: column; gap: 2px; }
            .fx-switch-label { font-size: 15px; font-weight: 500; color: var(--text); }
            .fx-switch-hint { font-size: 12px; font-weight: 400; color: var(--muted); }
            .fx-switch-track {
              width: 50px; height: 30px; border-radius: 999px; flex-shrink: 0;
              background: rgba(255, 255, 255, 0.14); border: 1px solid var(--border);
              position: relative; transition: background 0.2s ease, border-color 0.2s ease;
            }
            .fx-switch-thumb {
              position: absolute; top: 2px; left: 2px; width: 24px; height: 24px;
              border-radius: 50%; background: #F6F7FB;
              box-shadow: 0 2px 6px rgba(0, 0, 0, 0.35);
              transition: transform 0.22s cubic-bezier(0.22, 1, 0.36, 1);
            }
            .fx-switch-row[data-state="checked"] .fx-switch-track {
              background: var(--accent); border-color: transparent;
            }
            .fx-switch-row[data-state="checked"] .fx-switch-thumb {
              transform: translateX(20px); background: #0B0D14;
            }
            #__flux_err {
              display: none;
              margin-top: 12px;
              padding: 12px 14px;
              border-radius: 14px;
              background: rgba(245, 199, 126, 0.12);
              border: 1px solid rgba(245, 199, 126, 0.35);
              color: #F5C77E;
              font-size: 13px;
            }
          </style>
          $extraHeadStyles
          <script>
            (function() {
              var _state = $safeInitialState;
              var _saveTimer = null;
              var _lastFlush = 0;
              function cloneState(val) {
                try { return JSON.parse(JSON.stringify(val)); } catch (e) { return {}; }
              }
              function flushState() {
                _lastFlush = Date.now();
                try {
                  var serialized = JSON.stringify(_state);
                  if (window.__FluxNative && typeof window.__FluxNative.saveState === 'function') {
                    window.__FluxNative.saveState(serialized);
                  }
                } catch (e) {}
              }
              window.FluxCard = Object.freeze({
                getState: function() {
                  return cloneState(_state);
                },
                setState: function(nextState) {
                  if (nextState === undefined || nextState === null) return;
                  _state = cloneState(nextState);
                  var elapsed = Date.now() - _lastFlush;
                  if (elapsed >= 70) {
                    if (_saveTimer) { clearTimeout(_saveTimer); _saveTimer = null; }
                    flushState();
                  } else {
                    if (_saveTimer) clearTimeout(_saveTimer);
                    _saveTimer = setTimeout(function() { _saveTimer = null; flushState(); }, 70 - elapsed);
                  }
                },
                setMetric: function(label, value) {
                  try {
                    if (window.__FluxNative && typeof window.__FluxNative.saveMetric === 'function') {
                      window.__FluxNative.saveMetric(String(label || ''), String(value || ''));
                    }
                  } catch (e) {}
                }
              });
              window.addEventListener('pagehide', function() {
                if (_saveTimer) { clearTimeout(_saveTimer); _saveTimer = null; flushState(); }
              });
              document.addEventListener('visibilitychange', function() {
                if (document.visibilityState === 'hidden' && _saveTimer) {
                  clearTimeout(_saveTimer); _saveTimer = null; flushState();
                }
              });
              window.addEventListener('error', function(evt) {
                var box = document.getElementById('__flux_err');
                if (box && evt && evt.message) {
                  box.style.display = 'block';
                  box.textContent = 'Card layout hiccup: ' + evt.message + ' — ask Flux below to fix it.';
                }
              });
            })();
          </script>
          <script>$fluxUiKitJs</script>
        </head>
        <body>
        ${sanitizedBody.ifBlank { "<div class=\"card\"><h3>Ready to sculpt</h3><p>Ask Flux below to fill this Living Card with controls, charts, or items.</p></div>" }}
        <div id="__flux_err"></div>
        </body>
        </html>
    """.trimIndent()
}
