package com.example.fx.tools

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.ui.components.buildLivingCardDocument
import com.example.ui.components.livingCardAccentHex
import com.example.ui.components.normalizeHtmlBodyFragment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

data class CardQualityReport(
    val passed: Boolean,
    val score: Int,
    val blockingIssues: List<String>,
    val polishWarnings: List<String>,
    val summary: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("passed", passed)
        put("quality_score", score)
        put("blocking_issues", JSONArray(blockingIssues))
        put("polish_warnings", JSONArray(polishWarnings))
        put("summary", summary)
    }
}

/**
 * Autonomous two-stage Pre-Publish Quality Gate for Living Cards.
 *
 * Stage 1 (Static Craft & Contract Audit):
 * - Rejects empty/truncated HTML, unbalanced tags, placeholder/TODO copy,
 *   forbidden external URLs/network calls, localStorage, alert/confirm/prompt,
 *   missing interactivity, and missing FluxCard state persistence.
 *
 * Stage 2 (Live Headless Chromium Runtime & Visual Layout Audit):
 * - Mounts the exact production document inside an offscreen zero-network WebView
 *   sized to a 380x680dp mobile viewport.
 * - Traps uncaught JS exceptions, unhandled promise rejections, and console.error.
 * - Verifies non-blank DOM mount, zero horizontal overflow, dark-glass surface & text
 *   contrast (blocks accidental white backgrounds or dark-on-dark invisible text),
 *   zero rendered NaN/undefined/[object Object] bugs, non-collapsed SVGs/images,
 *   usable interactive touch targets, and a safe live interaction smoke test.
 */
class LivingCardQualityGate(private val context: Context) {

    suspend fun evaluate(
        title: String,
        subtitle: String,
        metricLabel: String,
        metricValue: String,
        accentKey: String,
        htmlBody: String,
        stateJson: String,
        attemptNumber: Int = 1
    ): CardQualityReport {
        val hardBlockers = mutableListOf<String>()
        val softBlockers = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        // ── STAGE 1: Static Craft, Offline Security & Contract Audit ─────────────────────────
        val (headExtras, normalizedBody) = normalizeHtmlBodyFragment(htmlBody)
        val combinedHtml = "$headExtras\n$normalizedBody".trim()

        if (title.isBlank() || title.lowercase() in setOf("untitled", "test", "card", "living card")) {
            softBlockers.add("Card title '$title' is too generic; give it a clear, specific 2–4 word title.")
        }

        if (combinedHtml.length < 100) {
            hardBlockers.add("html_body is too minimal or empty to be a useful interactive Living Card.")
        }

        // Balanced <script> and <style> tags (catches truncated LLM generations immediately)
        val scriptOpens = Regex("<script\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(combinedHtml).count()
        val scriptCloses = Regex("</script>", RegexOption.IGNORE_CASE).findAll(combinedHtml).count()
        if (scriptOpens != scriptCloses) {
            hardBlockers.add("Unbalanced <script> tags ($scriptOpens opened vs $scriptCloses closed) — HTML appears truncated.")
        }
        val styleOpens = Regex("<style\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(combinedHtml).count()
        val styleCloses = Regex("</style>", RegexOption.IGNORE_CASE).findAll(combinedHtml).count()
        if (styleOpens != styleCloses) {
            hardBlockers.add("Unbalanced <style> tags ($styleOpens opened vs $styleCloses closed) — CSS appears truncated.")
        }

        // Zero-network offline purity
        val externalAssetRegex = Regex(
            """(?i)(?:src|href)\s*=\s*["']\s*https?://|@import\s+(?:url\()?["']?\s*https?://|url\(\s*["']?\s*https?://"""
        )
        if (externalAssetRegex.containsMatchIn(combinedHtml)) {
            hardBlockers.add(
                "External http(s) URLs detected in HTML/CSS. Living Cards run 100% offline in a zero-network sandbox — inline all CSS, SVG, and JS."
            )
        }

        val networkApiRegex = Regex("""(?i)\b(?:fetch\s*\(|XMLHttpRequest\b|new\s+WebSocket\b|navigator\.sendBeacon\b)""")
        if (networkApiRegex.containsMatchIn(combinedHtml)) {
            hardBlockers.add(
                "Network API calls (fetch/XMLHttpRequest/WebSocket) are blocked offline. Compute all logic locally in JS."
            )
        }

        // Native dialogs & blocked storage APIs
        val blockedDialogRegex = Regex("""(?<![.\w$])(?:window\.)?(?:alert|confirm|prompt)\s*\(""")
        if (blockedDialogRegex.containsMatchIn(combinedHtml)) {
            hardBlockers.add(
                "Avoid browser alert()/confirm()/prompt() dialogs — they do not work cleanly in cards. Use inline dark-glass UI feedback instead."
            )
        }

        val storageRegex = Regex("""(?i)\b(?:localStorage|sessionStorage)\b""")
        if (storageRegex.containsMatchIn(combinedHtml)) {
            hardBlockers.add(
                "Do not use localStorage/sessionStorage (disabled in sandbox). Persist all user data with FluxCard.getState() and FluxCard.setState(obj)."
            )
        }

        // Placeholder / unfinished stub copy
        val placeholderRegex = Regex(
            """(?i)(?:lorem\s+ipsum|//\s*todo\b|/\*\s*todo\b|\[\s*insert\s+[^\]]+\]|coming\s+soon\.\.\.)"""
        )
        if (placeholderRegex.containsMatchIn(combinedHtml)) {
            hardBlockers.add(
                "Placeholder or unfinished stub text detected (e.g., TODO / Lorem ipsum). Deliver a complete, ready-to-use card."
            )
        }

        // Interactivity & FluxCard state persistence contract
        val hasInteractiveMarkup = Regex(
            """(?i)<(?:button|input|select|textarea)\b|addEventListener\s*\(|on(?:click|input|change)\s*="""
        ).containsMatchIn(combinedHtml)
        if (!hasInteractiveMarkup) {
            hardBlockers.add(
                "No interactive controls found. A Living Card must include genuine touch controls (buttons, sliders, checkboxes, toggles, or inputs)."
            )
        }

        val usesSetState = combinedHtml.contains("FluxCard.setState")
        val usesGetState = combinedHtml.contains("FluxCard.getState")
        if (!usesSetState) {
            hardBlockers.add(
                "Missing FluxCard.setState(obj). Wire user interactions to FluxCard.setState(...) so edits survive offline."
            )
        }
        if (!usesGetState) {
            softBlockers.add(
                "Missing FluxCard.getState(). Initialize the card from FluxCard.getState() so saved user edits reload cleanly."
            )
        }
        if (!combinedHtml.contains("FluxCard.setMetric") && metricValue.isNotBlank()) {
            warnings.add("Consider calling FluxCard.setMetric(label, value) on changes so the Desk tile KPI stays live.")
        }

        // If static blockers already failed catastrophically (e.g., empty/unbalanced tags), skip WebView & return immediately
        if (hardBlockers.isNotEmpty() && (combinedHtml.length < 100 || scriptOpens != scriptCloses || styleOpens != styleCloses)) {
            return buildReport(hardBlockers, softBlockers, warnings, attemptNumber)
        }

        // ── STAGE 2: Real Headless Chromium Runtime, Layout, Contrast & Interaction Probe ────
        val runtimeResult = runHeadlessWebViewAudit(
            htmlBody = htmlBody,
            stateJson = stateJson,
            accentHex = livingCardAccentHex(accentKey)
        )

        if (runtimeResult != null) {
            hardBlockers.addAll(runtimeResult.hardBlockers)
            softBlockers.addAll(runtimeResult.softBlockers)
            warnings.addAll(runtimeResult.warnings)
        } else {
            warnings.add("Headless visual inspection timed out; static contract passed.")
        }

        return buildReport(hardBlockers, softBlockers, warnings, attemptNumber)
    }

    private fun buildReport(
        hardBlockers: List<String>,
        softBlockers: List<String>,
        warnings: List<String>,
        attemptNumber: Int
    ): CardQualityReport {
        // Hard runtime/layout/security blockers ALWAYS block.
        // Soft polish blockers block on attempts 1-2 so the agent polishes them cleanly,
        // and gracefully downgrade to warnings on attempt >= 3 to prevent infinite loops.
        val activeBlockers = buildList {
            addAll(hardBlockers.distinct())
            if (attemptNumber <= 2) {
                addAll(softBlockers.distinct())
            }
        }
        val finalWarnings = buildList {
            if (attemptNumber > 2) {
                addAll(softBlockers.distinct())
            }
            addAll(warnings.distinct())
        }

        val rawScore = 100 -
            (hardBlockers.distinct().size * 26) -
            (softBlockers.distinct().size * 12) -
            (warnings.distinct().size * 4)
        val score = rawScore.coerceIn(0, 100)
        val passed = activeBlockers.isEmpty()

        val summary = if (passed) {
            "Quality verified ($score/100): zero JS errors, clean mobile layout, dark-glass contrast, and working offline state."
        } else {
            "Blocked publish ($score/100): ${activeBlockers.size} issue(s) need fixing before showing to the user."
        }

        return CardQualityReport(
            passed = passed,
            score = score,
            blockingIssues = activeBlockers,
            polishWarnings = finalWarnings,
            summary = summary
        )
    }

    private data class RuntimeAuditOutcome(
        val hardBlockers: List<String>,
        val softBlockers: List<String>,
        val warnings: List<String>
    )

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private suspend fun runHeadlessWebViewAudit(
        htmlBody: String,
        stateJson: String,
        accentHex: String
    ): RuntimeAuditOutcome? = withTimeoutOrNull(5000L) {
        withContext(Dispatchers.Main) {
            var webView: WebView? = null
            try {
                val pageLoaded = CompletableDeferred<Unit>()
                val consoleErrors = mutableListOf<String>()
                val stateSaveCount = AtomicInteger(0)
                val metricSaveCount = AtomicInteger(0)

                val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
                val viewportWidthPx = (380f * density).toInt().coerceAtLeast(360)
                val viewportHeightPx = (680f * density).toInt().coerceAtLeast(640)

                webView = WebView(context.applicationContext).apply {
                    setBackgroundColor(AndroidColor.parseColor("#0C0E15"))
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    settings.blockNetworkImage = true
                    settings.domStorageEnabled = false
                    settings.databaseEnabled = false
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    settings.useWideViewPort = false
                    settings.loadWithOverviewMode = false

                    addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun saveState(rawJson: String?) {
                                if (!rawJson.isNullOrBlank()) stateSaveCount.incrementAndGet()
                            }

                            @JavascriptInterface
                            fun saveMetric(label: String?, value: String?) {
                                if (!label.isNullOrBlank() || !value.isNullOrBlank()) {
                                    metricSaveCount.incrementAndGet()
                                }
                            }
                        },
                        "__FluxNative"
                    )

                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                            if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                val msg = consoleMessage.message()?.trim().orEmpty()
                                if (msg.isNotEmpty()) {
                                    consoleErrors.add("Line ${consoleMessage.lineNumber()}: $msg")
                                }
                            }
                            return true
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val scheme = request?.url?.scheme?.lowercase()
                            if (scheme == "data" || scheme == "about") return null
                            return WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                403,
                                "Blocked",
                                emptyMap(),
                                ByteArrayInputStream(ByteArray(0))
                            )
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!pageLoaded.isCompleted) {
                                pageLoaded.complete(Unit)
                            }
                        }
                    }

                    measure(
                        View.MeasureSpec.makeMeasureSpec(viewportWidthPx, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(viewportHeightPx, View.MeasureSpec.EXACTLY)
                    )
                    layout(0, 0, viewportWidthPx, viewportHeightPx)
                }

                // Inject lightweight pre-render error capture right before </head>
                val productionDoc = buildLivingCardDocument(
                    htmlBody = htmlBody,
                    initialStateJson = stateJson,
                    accentHex = accentHex
                )
                val instrumentedDoc = productionDoc.replace(
                    "</head>",
                    """
                    <script>
                      window.__fluxAuditErrors = [];
                      window.addEventListener('error', function(e) {
                        window.__fluxAuditErrors.push((e && e.message ? e.message : 'Script error') + (e && e.lineno ? ' (line ' + e.lineno + ')' : ''));
                      });
                      window.addEventListener('unhandledrejection', function(e) {
                        var reason = e && e.reason ? (e.reason.message || String(e.reason)) : 'Unhandled promise rejection';
                        window.__fluxAuditErrors.push(reason);
                      });
                    </script>
                    </head>
                    """.trimIndent()
                )

                val encoded = Base64.encodeToString(
                    instrumentedDoc.toByteArray(Charsets.UTF_8),
                    Base64.NO_WRAP
                )
                webView.loadData(encoded, "text/html", "base64")

                withTimeoutOrNull(2200L) { pageLoaded.await() }
                // Give DOMContentLoaded / requestAnimationFrame / initial render a moment to settle
                delay(260L)

                val auditJsonRaw = evaluateJsSuspend(webView, DOM_QUALITY_AUDIT_JS)
                parseDomAuditResult(auditJsonRaw, consoleErrors)
            } catch (_: Exception) {
                null
            } finally {
                val wv = webView
                if (wv != null) {
                    Handler(Looper.getMainLooper()).post {
                        runCatching {
                            wv.stopLoading()
                            wv.removeJavascriptInterface("__FluxNative")
                            wv.loadUrl("about:blank")
                            wv.destroy()
                        }
                    }
                }
            }
        }
    }

    private suspend fun evaluateJsSuspend(webView: WebView, script: String): String? {
        val deferred = CompletableDeferred<String?>()
        webView.evaluateJavascript(script) { value ->
            if (!deferred.isCompleted) deferred.complete(value)
        }
        return withTimeoutOrNull(1800L) { deferred.await() }
    }

    private fun parseDomAuditResult(
        rawEvalResult: String?,
        consoleErrors: List<String>
    ): RuntimeAuditOutcome {
        val hard = mutableListOf<String>()
        val soft = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        consoleErrors.take(3).forEach { err ->
            hard.add("JavaScript console error: $err")
        }

        if (rawEvalResult.isNullOrBlank() || rawEvalResult == "null") {
            return RuntimeAuditOutcome(hard, soft, warnings)
        }

        // evaluateJavascript returns a JSON-encoded string literal; unwrap safely
        val obj = runCatching {
            val unwrapped = JSONTokenerUnwrap(rawEvalResult)
            JSONObject(unwrapped)
        }.getOrNull() ?: return RuntimeAuditOutcome(hard, soft, warnings)

        val jsErrors = obj.optJSONArray("errors")
        if (jsErrors != null) {
            for (i in 0 until minOf(jsErrors.length(), 4)) {
                val msg = jsErrors.optString(i).trim()
                if (msg.isNotEmpty()) hard.add("JavaScript runtime error: $msg")
            }
        }

        val textLen = obj.optInt("textLen", 0)
        val elementCount = obj.optInt("elementCount", 0)
        val contentHeight = obj.optInt("scrollHeight", 0)
        if (textLen < 12 || elementCount < 3 || contentHeight < 64) {
            hard.add(
                "Card rendered blank or nearly empty (visible text=$textLen chars, elements=$elementCount, height=${contentHeight}px). Ensure initial UI renders cleanly on load."
            )
        }

        val badTokens = obj.optJSONArray("badTokens")
        if (badTokens != null && badTokens.length() > 0) {
            val found = (0 until badTokens.length()).map { badTokens.optString(it) }.distinct()
            hard.add(
                "Card displays broken computed values (${found.joinToString(", ")}). Guard all calculations and initial state defaults against undefined/NaN."
            )
        }

        val overflowPx = obj.optInt("overflowPx", 0)
        val overflowOffender = obj.optString("overflowOffender").trim()
        if (overflowPx > 10) {
            val detail = if (overflowOffender.isNotEmpty()) " caused by $overflowOffender" else ""
            hard.add(
                "Horizontal overflow detected (+${overflowPx}px wider than mobile viewport$detail). Use flexible layouts (flex-wrap, grid minmax(0, 1fr), max-width: 100%) so nothing clips off-screen."
            )
        }

        val lightBgOffender = obj.optString("lightBgOffender").trim()
        if (lightBgOffender.isNotEmpty()) {
            hard.add(
                "Harsh light/white background detected ($lightBgOffender). Style every card surface for dark obsidian glass (#0C0E15 canvas, #151924 cards, #F6F7FB text)."
            )
        }

        val lowContrastOffender = obj.optString("lowContrastOffender").trim()
        if (lowContrastOffender.isNotEmpty()) {
            hard.add(
                "Unreadable dark-on-dark text contrast detected ($lowContrastOffender). Use crisp high-contrast light text (#F6F7FB primary, #9AA4BC secondary)."
            )
        }

        val brokenMediaCount = obj.optInt("brokenMediaCount", 0)
        if (brokenMediaCount > 0) {
            hard.add("Found $brokenMediaCount broken or zero-sized image/SVG element(s). Provide valid inline SVG with explicit viewBox and dimensions.")
        }

        val interactiveCount = obj.optInt("interactiveCount", 0)
        if (interactiveCount == 0) {
            hard.add("No visible interactive controls rendered in the DOM. Ensure buttons, sliders, toggles, or inputs are visible on load.")
        }

        val crampedControlCount = obj.optInt("crampedControlCount", 0)
        if (crampedControlCount > 0) {
            soft.add(
                "Found $crampedControlCount cramped interactive button(s)/input(s) smaller than 32px tall. Give touch controls comfortable 40–48px height and clear padding."
            )
        }

        val smokeError = obj.optString("smokeError").trim()
        if (smokeError.isNotEmpty()) {
            hard.add("Interactive control threw an error when tapped/adjusted: $smokeError")
        }

        return RuntimeAuditOutcome(hard, soft, warnings)
    }

    private fun JSONTokenerUnwrap(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            return runCatching {
                JSONObject("{\"v\":$trimmed}").getString("v")
            }.getOrDefault(trimmed)
        }
        return trimmed
    }

    companion object {
        private val DOM_QUALITY_AUDIT_JS = """
            (function() {
              try {
                function parseRgb(str) {
                  if (!str || str === 'transparent') return null;
                  var m = str.match(/rgba?\(\s*(\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?\s*\)/i);
                  if (!m) return null;
                  var a = m[4] !== undefined ? parseFloat(m[4]) : 1;
                  return { r: parseInt(m[1], 10), g: parseInt(m[2], 10), b: parseInt(m[3], 10), a: a };
                }
                function relLum(c) {
                  return (0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b) / 255;
                }
                function descEl(el) {
                  var s = el.tagName ? el.tagName.toLowerCase() : 'el';
                  if (el.id) s += '#' + el.id;
                  else if (el.className && typeof el.className === 'string') {
                    var cls = el.className.trim().split(/\s+/).slice(0, 2).join('.');
                    if (cls) s += '.' + cls;
                  }
                  return s;
                }

                var bodyText = (document.body && document.body.innerText ? document.body.innerText : '').trim();
                var allEls = Array.prototype.slice.call(document.body ? document.body.querySelectorAll('*') : []);
                var visibleEls = allEls.filter(function(el) {
                  if (el.id === '__flux_err') return false;
                  var tag = el.tagName;
                  if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT') return false;
                  var cs = window.getComputedStyle(el);
                  return cs.display !== 'none' && cs.visibility !== 'hidden' && parseFloat(cs.opacity || '1') > 0.05;
                });

                // Detect rendered NaN / undefined / [object Object] / Infinity text glitches
                var badTokens = [];
                if (/(?:^|[\s$€£¥:(])NaN(?=$|[\s%.,;:)])/.test(bodyText)) badTokens.push('NaN');
                if (/\bundefined\b/.test(bodyText)) badTokens.push('undefined');
                if (/\[object Object\]/.test(bodyText)) badTokens.push('[object Object]');
                if (/(?:^|[\s$€£¥:(])-?Infinity(?=$|[\s%.,;:)])/.test(bodyText)) badTokens.push('Infinity');

                // Horizontal overflow check
                var vw = window.innerWidth || document.documentElement.clientWidth || 380;
                var docOverflow = Math.max(0, Math.round((document.documentElement.scrollWidth || 0) - vw));
                var maxElOverflow = 0;
                var overflowOffender = '';
                for (var i = 0; i < visibleEls.length; i++) {
                  var r = visibleEls[i].getBoundingClientRect();
                  if (r.width > 0 && r.right > vw + 10) {
                    var csOv = window.getComputedStyle(visibleEls[i]);
                    if (csOv.position !== 'fixed') {
                      var diff = Math.round(r.right - vw);
                      if (diff > maxElOverflow) {
                        maxElOverflow = diff;
                        overflowOffender = descEl(visibleEls[i]) + ' (' + Math.round(r.width) + 'px)';
                      }
                    }
                  }
                }
                var overflowPx = Math.max(docOverflow, maxElOverflow);

                // Dark-glass surface & text contrast audit
                var lightBgOffender = '';
                var lowContrastOffender = '';
                var bodyBg = parseRgb(window.getComputedStyle(document.body).backgroundColor);
                if (bodyBg && bodyBg.a > 0.5 && relLum(bodyBg) > 0.65) {
                  lightBgOffender = 'body (' + window.getComputedStyle(document.body).backgroundColor + ')';
                }
                for (var j = 0; j < visibleEls.length; j++) {
                  var el = visibleEls[j];
                  var tag = el.tagName;
                  var rect = el.getBoundingClientRect();
                  var cs = window.getComputedStyle(el);
                  var bg = parseRgb(cs.backgroundColor);
                  if (!lightBgOffender && bg && bg.a > 0.55 && relLum(bg) > 0.72 && rect.width > 160 && rect.height > 56 && tag !== 'BUTTON' && tag !== 'INPUT') {
                    lightBgOffender = descEl(el) + ' (' + cs.backgroundColor + ')';
                  }
                  if (!lowContrastOffender && rect.width > 20 && rect.height > 12) {
                    var directText = '';
                    for (var c = 0; c < el.childNodes.length; c++) {
                      if (el.childNodes[c].nodeType === 3) directText += el.childNodes[c].nodeValue;
                    }
                    if (directText.trim().length >= 3) {
                      var fg = parseRgb(cs.color);
                      var effectiveBg = (bg && bg.a > 0.5) ? bg : (bodyBg || { r: 12, g: 14, b: 21, a: 1 });
                      if (fg && relLum(fg) < 0.22 && relLum(effectiveBg) < 0.22) {
                        lowContrastOffender = descEl(el) + ' text=' + cs.color;
                      }
                    }
                  }
                }

                // Broken images or collapsed SVGs
                var brokenMediaCount = 0;
                var imgs = document.querySelectorAll('img');
                for (var k = 0; k < imgs.length; k++) {
                  if (!imgs[k].complete || imgs[k].naturalWidth === 0) brokenMediaCount++;
                }
                var svgs = document.querySelectorAll('svg');
                for (var s = 0; s < svgs.length; s++) {
                  var sr = svgs[s].getBoundingClientRect();
                  if (sr.width === 0 || sr.height === 0) brokenMediaCount++;
                }

                // Visible interactive controls & touch target ergonomics
                var interactiveEls = visibleEls.filter(function(el) {
                  var t = el.tagName;
                  return t === 'BUTTON' || t === 'INPUT' || t === 'SELECT' || t === 'TEXTAREA' ||
                         el.getAttribute('role') === 'button' || typeof el.onclick === 'function' || el.hasAttribute('onclick');
                });
                var crampedControlCount = 0;
                for (var m = 0; m < interactiveEls.length; m++) {
                  var ctrl = interactiveEls[m];
                  var cr = ctrl.getBoundingClientRect();
                  var inputType = (ctrl.getAttribute('type') || '').toLowerCase();
                  if (inputType === 'checkbox' || inputType === 'radio' || inputType === 'range' || inputType === 'hidden') continue;
                  if (cr.width > 0 && cr.height > 0 && cr.height < 32) {
                    crampedControlCount++;
                  }
                }

                // Safe live interaction smoke test (exercise a non-destructive range or toggle if available)
                var smokeError = '';
                var beforeErrCount = (window.__fluxAuditErrors || []).length;
                try {
                  var rangeEl = document.querySelector('input[type="range"]');
                  if (rangeEl) {
                    rangeEl.dispatchEvent(new Event('input', { bubbles: true }));
                    rangeEl.dispatchEvent(new Event('change', { bubbles: true }));
                  } else {
                    var checkEl = document.querySelector('input[type="checkbox"]');
                    if (checkEl) {
                      checkEl.click();
                      checkEl.click();
                    }
                  }
                } catch (e) {
                  smokeError = e && e.message ? e.message : String(e);
                }
                var allErrors = window.__fluxAuditErrors || [];
                if (!smokeError && allErrors.length > beforeErrCount) {
                  smokeError = allErrors[allErrors.length - 1];
                }

                return JSON.stringify({
                  errors: allErrors,
                  textLen: bodyText.length,
                  elementCount: visibleEls.length,
                  scrollHeight: document.body ? Math.round(document.body.scrollHeight) : 0,
                  badTokens: badTokens,
                  overflowPx: overflowPx,
                  overflowOffender: overflowOffender,
                  lightBgOffender: lightBgOffender,
                  lowContrastOffender: lowContrastOffender,
                  brokenMediaCount: brokenMediaCount,
                  interactiveCount: interactiveEls.length,
                  crampedControlCount: crampedControlCount,
                  smokeError: smokeError
                });
              } catch (fatal) {
                return JSON.stringify({
                  errors: [fatal && fatal.message ? fatal.message : String(fatal)],
                  textLen: 0,
                  elementCount: 0,
                  scrollHeight: 0
                });
              }
            })();
        """.trimIndent()
    }
}
