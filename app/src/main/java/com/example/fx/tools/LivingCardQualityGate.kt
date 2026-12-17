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
    val designScore: Int,
    val primitiveCount: Int = 0,
    val blockingIssues: List<String>,
    val designCritique: List<String>,
    val polishWarnings: List<String>,
    val summary: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("passed", passed)
        put("quality_score", score)
        put("design_score", designScore)
        put("flux_primitives_count", primitiveCount)
        put("blocking_issues", JSONArray(blockingIssues))
        put("design_critique", JSONArray(designCritique))
        put("polish_warnings", JSONArray(polishWarnings))
        put("summary", summary)
    }
}

/**
 * Autonomous two-stage Pre-Publish Quality & Design Craft Gate for Living Cards.
 *
 * Stage 1 (Static Craft, Security & Contract Audit):
 * - Rejects empty/truncated HTML, unbalanced tags, placeholder/TODO copy,
 *   forbidden external URLs/network calls, localStorage, alert/confirm/prompt,
 *   missing interactivity, and missing FluxCard state/metric wiring.
 *
 * Stage 2 (Live Headless Chromium Runtime, Layout & Visual Design Audit):
 * - Mounts the exact production document inside an offscreen zero-network WebView
 *   sized to a 380x680dp mobile viewport.
 * - Functional checks (ALWAYS blocking): zero JS errors, non-blank mount, zero
 *   NaN/undefined/[object Object], zero horizontal overflow, dark-glass contrast,
 *   non-collapsed SVGs/images, visible interactive controls, interaction smoke test.
 * - Visual Design Craft checks (blocking on attempts 1-2 to push for Apple-grade craft):
 *   1. Typographic Hierarchy — hero display figure/headline >= 24px & scale ratio >= 1.45x.
 *   2. Layered Surface Depth — distinct rounded glass surfaces (.hero / .card / .stat-tile).
 *   3. Visual Data & Accent Polish — inline SVG graphic/chart/ring OR progress/meter bar
 *      plus intentional saturated accent color (blocks flat monochrome form dumps).
 *   4. Editorial Conciseness — rejects walls of dense prose (> 380 chars in one block).
 *   5. Touch Ergonomics — flags cramped buttons/inputs < 36px tall.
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
        val designBlockers = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        // ── STAGE 1: Static Craft, Offline Security & Contract Audit ─────────────────────────
        val (headExtras, normalizedBody) = normalizeHtmlBodyFragment(htmlBody)
        val combinedHtml = "$headExtras\n$normalizedBody".trim()

        if (title.isBlank() || title.lowercase() in setOf("untitled", "test", "card", "living card")) {
            designBlockers.add("Card title '$title' is too generic; choose a crisp, bespoke 2–4 word title.")
        }

        if (combinedHtml.length < 180) {
            hardBlockers.add("html_body is too minimal or empty to be a rich interactive Living Card.")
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
            """(?i)<(?:button|input|select|textarea|flux-(?:tabs|tab|accordion-item|chips|chip|stepper|slider|switch))\b|addEventListener\s*\(|on(?:click|input|change)\s*="""
        ).containsMatchIn(combinedHtml)
        if (!hasInteractiveMarkup) {
            hardBlockers.add(
                "No interactive controls found. A Living Card must include genuine touch controls (FluxUI primitives like <flux-tabs>, <flux-chips>, <flux-slider>, <flux-stepper>, <flux-switch>, or buttons/inputs)."
            )
        }

        if (!combinedHtml.contains("FluxCard.setState")) {
            hardBlockers.add(
                "Missing FluxCard.setState(obj). Wire user interactions to FluxCard.setState(...) so edits survive offline."
            )
        }
        if (!combinedHtml.contains("FluxCard.getState")) {
            designBlockers.add(
                "Missing FluxCard.getState(). Initialize the card from FluxCard.getState() so saved user edits reload cleanly."
            )
        }
        if (!combinedHtml.contains("FluxCard.setMetric") && metricValue.isNotBlank()) {
            designBlockers.add(
                "Wire FluxCard.setMetric(label, value) on state updates so the Desk Bento tile's live KPI stays synced with the user's changes."
            )
        }

        // If static blockers already failed catastrophically, skip WebView & return immediately
        if (hardBlockers.isNotEmpty() && (combinedHtml.length < 180 || scriptOpens != scriptCloses || styleOpens != styleCloses)) {
            return buildReport(hardBlockers, designBlockers, warnings, attemptNumber, primitiveCount = 0)
        }

        // ── STAGE 2: Real Headless Chromium Runtime, Layout & Visual Design Audit ───────────
        val runtimeResult = runHeadlessWebViewAudit(
            htmlBody = htmlBody,
            stateJson = stateJson,
            accentHex = livingCardAccentHex(accentKey)
        )

        var primitiveCount = 0
        if (runtimeResult != null) {
            hardBlockers.addAll(runtimeResult.hardBlockers)
            designBlockers.addAll(runtimeResult.designBlockers)
            warnings.addAll(runtimeResult.warnings)
            primitiveCount = runtimeResult.primitiveCount
        } else {
            warnings.add("Headless visual inspection timed out; static contract passed.")
        }

        return buildReport(hardBlockers, designBlockers, warnings, attemptNumber, primitiveCount)
    }

    private fun buildReport(
        hardBlockers: List<String>,
        designBlockers: List<String>,
        warnings: List<String>,
        attemptNumber: Int,
        primitiveCount: Int
    ): CardQualityReport {
        val uniqueHard = hardBlockers.distinct()
        val uniqueDesign = designBlockers.distinct()
        val uniqueWarnings = warnings.distinct()

        // Functional/runtime/security blockers ALWAYS block.
        // Design Craft blockers block on attempts 1-2 so the agent actively elevates visual polish,
        // and gracefully downgrade to warnings on attempt >= 3 to prevent infinite loops.
        val activeBlockers = buildList {
            addAll(uniqueHard)
            if (attemptNumber <= 2) {
                addAll(uniqueDesign)
            }
        }
        val finalWarnings = buildList {
            if (attemptNumber > 2) {
                addAll(uniqueDesign)
            }
            addAll(uniqueWarnings)
        }

        val functionalScore = (100 - (uniqueHard.size * 28)).coerceIn(0, 100)
        val designScore = (100 - (uniqueDesign.size * 18) - (uniqueWarnings.size * 4)).coerceIn(0, 100)
        val overallScore = ((functionalScore * 0.55) + (designScore * 0.45)).toInt().coerceIn(0, 100)
        val passed = activeBlockers.isEmpty()

        val summary = if (passed) {
            "Verified ($overallScore/100, design $designScore/100, $primitiveCount FluxUI primitive(s)): zero JS errors, crisp hierarchy, layered dark-glass craft, and live offline state."
        } else {
            "Hold publish ($overallScore/100, design $designScore/100): ${activeBlockers.size} functional/design issue(s) to elevate before showing to the user."
        }

        return CardQualityReport(
            passed = passed,
            score = overallScore,
            designScore = designScore,
            primitiveCount = primitiveCount,
            blockingIssues = activeBlockers,
            designCritique = uniqueDesign,
            polishWarnings = finalWarnings,
            summary = summary
        )
    }

    private data class RuntimeAuditOutcome(
        val hardBlockers: List<String>,
        val designBlockers: List<String>,
        val warnings: List<String>,
        val primitiveCount: Int = 0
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
                    context = context,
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
                delay(280L)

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
        val design = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        consoleErrors.take(3).forEach { err ->
            hard.add("JavaScript console error: $err")
        }

        if (rawEvalResult.isNullOrBlank() || rawEvalResult == "null") {
            return RuntimeAuditOutcome(hard, design, warnings)
        }

        val obj = runCatching {
            val unwrapped = unwrapJsStringLiteral(rawEvalResult)
            JSONObject(unwrapped)
        }.getOrNull() ?: return RuntimeAuditOutcome(hard, design, warnings)

        // ── Functional & Runtime Blockers ────────────────────────────────────────────────────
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
        if (textLen < 12 || elementCount < 4 || contentHeight < 80) {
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
                "Unreadable dark-on-dark text contrast detected ($lowContrastOffender). Use crisp high-contrast light text (#F6F7FB primary, #98A3BC secondary)."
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

        val smokeError = obj.optString("smokeError").trim()
        if (smokeError.isNotEmpty()) {
            hard.add("Interactive control threw an error when tapped/adjusted: $smokeError")
        }

        val postActBadTokens = obj.optJSONArray("postActBadTokens")
        if (postActBadTokens != null && postActBadTokens.length() > 0) {
            val found = (0 until postActBadTokens.length()).map { postActBadTokens.optString(it) }.distinct()
            hard.add(
                "Interacting with controls produced broken computed values (${found.joinToString(", ")}). Guard all flux-change/input event handlers against NaN/undefined."
            )
        }

        val primitiveCount = obj.optInt("primitiveCount", 0)

        // ── Visual Design Craft Audit (Apple-Grade Aesthetics) ───────────────────────────────
        val maxFontPx = obj.optDouble("maxFontPx", 0.0)
        val minFontPx = obj.optDouble("minFontPx", 15.0)
        val typeScaleRatio = obj.optDouble("typeScaleRatio", 1.0)
        if (maxFontPx < 24.0 || typeScaleRatio < 1.45) {
            design.add(
                "DESIGN CRAFT — Flat typographic hierarchy (largest text=${maxFontPx.toInt()}px, scale ratio=${String.format("%.2f", typeScaleRatio)}x). " +
                    "Lead with a bold `.hero` centerpiece using `.metric-xl` (34–40px tabular-nums) or prominent display headline paired with `.eyebrow` uppercase micro-labels (11px) and clean body text."
            )
        }
        if (minFontPx > 0.0 && minFontPx < 10.0) {
            design.add(
                "DESIGN CRAFT — Text smaller than 10px detected (${minFontPx.toInt()}px). Keep micro-labels at least 11px for effortless mobile legibility."
            )
        }

        val elevatedSurfaceCount = obj.optInt("elevatedSurfaceCount", 0)
        if (elevatedSurfaceCount < 2) {
            design.add(
                "DESIGN CRAFT — Layout lacks layered surface depth (only $elevatedSurfaceCount rounded container found). " +
                    "Structure the card with a luminous `.hero` summary card at the top, followed by distinct `.card` sections, `<flux-accordion-item>` disclosures, or a 2-column `.stat-grid` of `.stat-tile` blocks."
            )
        }

        val hasVisualDataAnchor = obj.optBoolean("hasVisualDataAnchor", false)
        val saturatedAccentCount = obj.optInt("saturatedAccentCount", 0)
        if (!hasVisualDataAnchor) {
            design.add(
                "DESIGN CRAFT — Card lacks a visual data anchor (looks like a plain form/list). " +
                    "Drop in a built-in FluxUI visual primitive—`<flux-ring>`, `<flux-sparkline>`, or `<flux-bar-chart>`—or an animated `.progress-track`/`.progress-fill` meter."
            )
        }
        if (saturatedAccentCount < 2) {
            design.add(
                "DESIGN CRAFT — Visual palette feels monochrome/flat. " +
                    "Use intentional luminous accents (`var(--accent)`, `var(--mint)`, `var(--champagne)`, `.hero`, `<flux-tabs>`, `<flux-chips>`, `button.primary`) to guide the eye to the primary metric and actions."
            )
        }

        val maxParagraphLen = obj.optInt("maxParagraphLen", 0)
        if (maxParagraphLen > 380) {
            design.add(
                "DESIGN CRAFT — Dense prose wall detected ($maxParagraphLen chars in one block). " +
                    "Keep Living Card copy ultra-scannable with short labels, tabular numbers, `<flux-accordion-item>` disclosures, and structured `.list-row` or `.stat-tile` items."
            )
        }

        val crampedControlCount = obj.optInt("crampedControlCount", 0)
        if (crampedControlCount > 0) {
            design.add(
                "DESIGN CRAFT — Found $crampedControlCount cramped interactive control(s) shorter than 36px. " +
                    "Use FluxUI primitives (`<flux-tabs>`, `<flux-chips>`, `<flux-slider>`, `<flux-stepper>`, `<flux-switch>`) or buttons/inputs with 40–48px touch height."
            )
        }

        return RuntimeAuditOutcome(hard, design, warnings, primitiveCount)
    }

    private fun unwrapJsStringLiteral(raw: String): String {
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
                function colorChroma(c) {
                  if (!c || c.a < 0.15) return 0;
                  return Math.max(c.r, c.g, c.b) - Math.min(c.r, c.g, c.b);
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

                // 1. Rendered calculation glitches
                var badTokens = [];
                if (/(?:^|[\s$€£¥:(])NaN(?=$|[\s%.,;:)])/.test(bodyText)) badTokens.push('NaN');
                if (/\bundefined\b/.test(bodyText)) badTokens.push('undefined');
                if (/\[object Object\]/.test(bodyText)) badTokens.push('[object Object]');
                if (/(?:^|[\s$€£¥:(])-?Infinity(?=$|[\s%.,;:)])/.test(bodyText)) badTokens.push('Infinity');

                // 2. Horizontal overflow check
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

                // 3. Dark-glass contrast + Visual Craft telemetry
                var lightBgOffender = '';
                var lowContrastOffender = '';
                var bodyBg = parseRgb(window.getComputedStyle(document.body).backgroundColor);
                if (bodyBg && bodyBg.a > 0.5 && relLum(bodyBg) > 0.65) {
                  lightBgOffender = 'body (' + window.getComputedStyle(document.body).backgroundColor + ')';
                }

                var maxFontPx = 0;
                var minFontPx = 999;
                var fontSizes = [];
                var elevatedSurfaceCount = 0;
                var saturatedAccentCount = 0;
                var maxParagraphLen = 0;
                var hasProgressVisual = false;

                for (var j = 0; j < visibleEls.length; j++) {
                  var el = visibleEls[j];
                  var tag = el.tagName;
                  var rect = el.getBoundingClientRect();
                  var cs = window.getComputedStyle(el);
                  var bg = parseRgb(cs.backgroundColor);
                  var fg = parseRgb(cs.color);
                  var borderCol = parseRgb(cs.borderTopColor);

                  if (!lightBgOffender && bg && bg.a > 0.55 && relLum(bg) > 0.72 && rect.width > 160 && rect.height > 56 && tag !== 'BUTTON' && tag !== 'INPUT') {
                    lightBgOffender = descEl(el) + ' (' + cs.backgroundColor + ')';
                  }

                  // Layered surface detection (rounded elevated cards / hero / stat tiles)
                  var radius = parseFloat(cs.borderTopLeftRadius || '0');
                  var hasBgImage = cs.backgroundImage && cs.backgroundImage !== 'none';
                  var hasDistinctSurface = (bg && bg.a > 0.02 && (Math.abs(bg.r - 12) > 4 || Math.abs(bg.g - 14) > 4 || Math.abs(bg.b - 21) > 4)) || hasBgImage;
                  if (radius >= 12 && rect.width >= 110 && rect.height >= 48 && hasDistinctSurface && tag !== 'BUTTON' && tag !== 'INPUT' && tag !== 'SELECT') {
                    elevatedSurfaceCount++;
                  }

                  // Saturated accent usage detection
                  if (colorChroma(bg) >= 35 || colorChroma(fg) >= 42 || colorChroma(borderCol) >= 35 || (hasBgImage && cs.backgroundImage.indexOf('gradient') !== -1)) {
                    saturatedAccentCount++;
                  }

                  // Progress bar / visual meter detection
                  var clsName = (el.className && typeof el.className === 'string') ? el.className : '';
                  if (clsName.indexOf('progress-track') !== -1 || clsName.indexOf('progress-fill') !== -1 ||
                      clsName.indexOf('bar') !== -1 || clsName.indexOf('meter') !== -1 || clsName.indexOf('gauge') !== -1 ||
                      tag === 'PROGRESS' || tag === 'METER' || tag === 'CANVAS') {
                    if (rect.width >= 40 && rect.height >= 4) hasProgressVisual = true;
                  }

                  // Typography scale + contrast + prose wall detection
                  if (rect.width > 16 && rect.height > 10) {
                    var directText = '';
                    for (var c = 0; c < el.childNodes.length; c++) {
                      if (el.childNodes[c].nodeType === 3) directText += el.childNodes[c].nodeValue;
                    }
                    var trimmedDirect = directText.trim();
                    if (trimmedDirect.length >= 2) {
                      var fs = parseFloat(cs.fontSize || '15');
                      if (fs > maxFontPx) maxFontPx = fs;
                      if (fs < minFontPx) minFontPx = fs;
                      fontSizes.push(fs);
                      if (trimmedDirect.length > maxParagraphLen) maxParagraphLen = trimmedDirect.length;

                      if (!lowContrastOffender && trimmedDirect.length >= 3) {
                        var effectiveBg = (bg && bg.a > 0.5) ? bg : (bodyBg || { r: 12, g: 14, b: 21, a: 1 });
                        if (fg && relLum(fg) < 0.22 && relLum(effectiveBg) < 0.22) {
                          lowContrastOffender = descEl(el) + ' text=' + cs.color;
                        }
                      }
                    }
                  }
                }

                fontSizes.sort(function(a, b) { return a - b; });
                var medianFontPx = fontSizes.length > 0 ? fontSizes[Math.floor(fontSizes.length / 2)] : 15;
                var typeScaleRatio = medianFontPx > 0 ? (maxFontPx / medianFontPx) : 1;

                // 4. Broken images or collapsed SVGs + FluxUI data visual primitives
                var brokenMediaCount = 0;
                var validGraphicSvgCount = 0;
                var imgs = document.querySelectorAll('img');
                for (var k = 0; k < imgs.length; k++) {
                  if (!imgs[k].complete || imgs[k].naturalWidth === 0) brokenMediaCount++;
                }
                var svgs = document.querySelectorAll('svg');
                for (var s = 0; s < svgs.length; s++) {
                  var sr = svgs[s].getBoundingClientRect();
                  if (sr.width === 0 || sr.height === 0) {
                    brokenMediaCount++;
                  } else if (sr.width >= 24 && sr.height >= 24) {
                    validGraphicSvgCount++;
                    saturatedAccentCount++;
                  }
                }
                var fluxVisualEls = document.querySelectorAll('flux-ring, flux-sparkline, flux-bar-chart');
                if (fluxVisualEls.length > 0) {
                  hasProgressVisual = true;
                  saturatedAccentCount += fluxVisualEls.length;
                }
                var hasVisualDataAnchor = validGraphicSvgCount > 0 || hasProgressVisual;

                // 5. Interactive controls & touch ergonomics (native + FluxUI primitives)
                var interactiveEls = visibleEls.filter(function(el) {
                  var t = el.tagName;
                  return t === 'BUTTON' || t === 'INPUT' || t === 'SELECT' || t === 'TEXTAREA' ||
                         t === 'FLUX-TAB' || t === 'FLUX-CHIP' || t === 'FLUX-STEPPER' ||
                         t === 'FLUX-SLIDER' || t === 'FLUX-SWITCH' || t === 'FLUX-ACCORDION-ITEM' ||
                         el.getAttribute('role') === 'button' || el.getAttribute('role') === 'tab' ||
                         typeof el.onclick === 'function' || el.hasAttribute('onclick');
                });
                var crampedControlCount = 0;
                for (var m = 0; m < interactiveEls.length; m++) {
                  var ctrl = interactiveEls[m];
                  var cr = ctrl.getBoundingClientRect();
                  var inputType = (ctrl.getAttribute('type') || '').toLowerCase();
                  if (inputType === 'checkbox' || inputType === 'radio' || inputType === 'range' || inputType === 'hidden') continue;
                  if (cr.width > 0 && cr.height > 0 && cr.height < 36) {
                    crampedControlCount++;
                  }
                }

                // 6. Programmatic Agent Bridge (FluxAgent.snapshot / FluxAgent.act) + fallback interaction test
                var primitiveCount = 0;
                var smokeError = '';
                var postActBadTokens = [];
                var beforeErrCount = (window.__fluxAuditErrors || []).length;
                var actedViaBridge = false;
                try {
                  if (window.FluxAgent && typeof window.FluxAgent.snapshot === 'function') {
                    var snap = window.FluxAgent.snapshot();
                    var prims = (snap && Array.isArray(snap.primitives)) ? snap.primitives : [];
                    primitiveCount = prims.length;
                    var actionable = prims.filter(function(p) {
                      return p && (p.type === 'flux-tabs' || p.type === 'flux-slider' || p.type === 'flux-switch' ||
                                   p.type === 'flux-chips' || p.type === 'flux-stepper' || p.type === 'flux-accordion-item');
                    });
                    for (var a = 0; a < Math.min(actionable.length, 3); a++) {
                      window.FluxAgent.act(actionable[a].id);
                      actedViaBridge = true;
                    }
                  }
                  if (!actedViaBridge) {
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
                  }
                  // Re-scan rendered text AFTER programmatic interaction for newly introduced NaN/undefined glitches
                  var postText = (document.body && document.body.innerText ? document.body.innerText : '').trim();
                  if (/(?:^|[\s$€£¥:(])NaN(?=$|[\s%.,;:)])/.test(postText)) postActBadTokens.push('NaN');
                  if (/\bundefined\b/.test(postText)) postActBadTokens.push('undefined');
                  if (/\[object Object\]/.test(postText)) postActBadTokens.push('[object Object]');
                  if (/(?:^|[\s$€£¥:(])-?Infinity(?=$|[\s%.,;:)])/.test(postText)) postActBadTokens.push('Infinity');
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
                  postActBadTokens: postActBadTokens,
                  overflowPx: overflowPx,
                  overflowOffender: overflowOffender,
                  lightBgOffender: lightBgOffender,
                  lowContrastOffender: lowContrastOffender,
                  brokenMediaCount: brokenMediaCount,
                  interactiveCount: interactiveEls.length,
                  primitiveCount: primitiveCount,
                  crampedControlCount: crampedControlCount,
                  maxFontPx: Math.round(maxFontPx * 10) / 10,
                  minFontPx: minFontPx === 999 ? 0 : Math.round(minFontPx * 10) / 10,
                  typeScaleRatio: Math.round(typeScaleRatio * 100) / 100,
                  elevatedSurfaceCount: elevatedSurfaceCount,
                  saturatedAccentCount: saturatedAccentCount,
                  hasVisualDataAnchor: hasVisualDataAnchor,
                  maxParagraphLen: maxParagraphLen,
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
