package com.example.ui.components

import android.annotation.SuppressLint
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

fun buildStandaloneExportHtml(card: LivingCardEntity): String {
    return buildLivingCardDocument(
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
    htmlBody: String,
    initialStateJson: String,
    accentHex: String
): String {
    val (extraHeadStyles, sanitizedBody) = normalizeHtmlBodyFragment(htmlBody)
    val safeInitialState = escapeJsonForInlineScript(initialStateJson)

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
              --card: #151924;
              --card-elevated: #1C2232;
              --text: #F6F7FB;
              --muted: #9AA4BC;
              --accent: $accentHex;
              --mint: #4CE0B3;
              --champagne: #F5C77E;
              --border: rgba(255, 255, 255, 0.09);
            }
            * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
            html, body {
              margin: 0;
              padding: 16px;
              min-height: 100%;
              background: var(--bg);
              color: var(--text);
              font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", "Segoe UI", Roboto, sans-serif;
              font-size: 15px;
              line-height: 1.5;
              overflow-x: hidden;
              font-variant-numeric: tabular-nums;
            }
            h1, h2, h3 {
              margin: 0 0 8px 0;
              font-weight: 600;
              letter-spacing: -0.02em;
            }
            p { margin: 0 0 10px 0; color: var(--muted); }
            .card {
              background: var(--card);
              border: 1px solid var(--border);
              border-radius: 20px;
              padding: 16px;
              margin-bottom: 12px;
            }
            .row {
              display: flex;
              align-items: center;
              justify-content: space-between;
              gap: 12px;
            }
            .pill {
              display: inline-flex;
              align-items: center;
              gap: 6px;
              padding: 6px 12px;
              border-radius: 999px;
              background: rgba(255, 255, 255, 0.06);
              border: 1px solid var(--border);
              font-size: 13px;
              font-weight: 500;
            }
            .metric {
              font-size: 28px;
              font-weight: 700;
              letter-spacing: -0.03em;
              font-variant-numeric: tabular-nums;
            }
            button {
              min-height: 44px;
              padding: 10px 16px;
              border-radius: 999px;
              border: 1px solid rgba(255, 255, 255, 0.14);
              background: var(--card-elevated);
              color: var(--text);
              font-size: 14px;
              font-weight: 600;
              cursor: pointer;
              transition: transform 0.12s ease, background 0.15s ease;
            }
            button:active { transform: scale(0.97); }
            button.primary {
              background: var(--accent);
              color: #0B0D14;
              border-color: transparent;
            }
            input[type="text"], input[type="number"], select, textarea {
              width: 100%;
              min-height: 44px;
              padding: 10px 14px;
              border-radius: 14px;
              border: 1px solid var(--border);
              background: #10141F;
              color: var(--text);
              font-size: 15px;
              outline: none;
            }
            input[type="text"]:focus, input[type="number"]:focus, select:focus {
              border-color: var(--accent);
            }
            input[type="range"] {
              width: 100%;
              min-height: 36px;
              accent-color: var(--accent);
            }
            input[type="checkbox"] {
              width: 22px;
              height: 22px;
              accent-color: var(--accent);
            }
            svg { max-width: 100%; height: auto; display: block; }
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
        </head>
        <body>
        ${sanitizedBody.ifBlank { "<div class=\"card\"><h3>Ready to sculpt</h3><p>Ask Flux below to fill this Living Card with controls, charts, or items.</p></div>" }}
        <div id="__flux_err"></div>
        </body>
        </html>
    """.trimIndent()
}
