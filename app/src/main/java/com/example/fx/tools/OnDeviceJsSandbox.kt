package com.example.fx.tools

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream

data class SandboxExecutionResult(
    val ok: Boolean,
    val value: String,
    val logs: List<String>,
    val error: String?,
    val durationMs: Long
)

/**
 * Hardened, offline, zero-network on-device JavaScript sandbox powered by Android's built-in V8.
 *
 * Security invariants:
 * - Zero network access (`blockNetworkLoads = true`, `blockNetworkImage = true`, strict CSP, request interception).
 * - Zero filesystem / content provider access (`allowFileAccess = false`, `allowContentAccess = false`).
 * - Zero DOM storage / database persistence (`domStorageEnabled = false`).
 * - Zero `@JavascriptInterface` bridge exposure (communicates strictly via `evaluateJavascript` return value).
 * - Strict wall-clock timeout with immediate `WebView.destroy()` cleanup.
 */
class OnDeviceJsSandbox(private val context: Context) {

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun execute(
        code: String,
        filesMap: Map<String, String> = emptyMap(),
        timeoutMs: Long = 5_000L
    ): SandboxExecutionResult {
        val trimmedCode = code.trim()
        if (trimmedCode.isEmpty()) {
            return SandboxExecutionResult(
                ok = false,
                value = "",
                logs = emptyList(),
                error = "No code was provided.",
                durationMs = 0L
            )
        }
        if (trimmedCode.length > 32_000) {
            return SandboxExecutionResult(
                ok = false,
                value = "",
                logs = emptyList(),
                error = "Script exceeds the 32 KB on-device limit.",
                durationMs = 0L
            )
        }

        val startTime = System.currentTimeMillis()
        var webView: WebView? = null

        return try {
            withTimeout(timeoutMs) {
                val pageLoaded = CompletableDeferred<Unit>()
                val evalResult = CompletableDeferred<String>()

                withContext(Dispatchers.Main) {
                    val wv = WebView(context.applicationContext).apply {
                        settings.javaScriptEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.blockNetworkLoads = true
                        settings.blockNetworkImage = true
                        settings.domStorageEnabled = false
                        settings.databaseEnabled = false
                        settings.cacheMode = WebSettings.LOAD_NO_CACHE
                        settings.setSupportMultipleWindows(false)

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

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!pageLoaded.isCompleted) pageLoaded.complete(Unit)
                            }
                        }
                    }
                    webView = wv

                    val emptySandboxHtml = """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <meta charset="utf-8" />
                          <link rel="icon" href="data:," />
                          <meta http-equiv="Content-Security-Policy"
                                content="default-src 'none'; script-src 'unsafe-inline';" />
                        </head>
                        <body></body>
                        </html>
                    """.trimIndent()
                    val encoded = Base64.encodeToString(
                        emptySandboxHtml.toByteArray(Charsets.UTF_8),
                        Base64.NO_WRAP
                    )
                    wv.loadData(encoded, "text/html", "base64")
                }

                pageLoaded.await()

                val filesJson = JSONObject().apply {
                    filesMap.forEach { (k, v) -> put(k, v) }
                }.toString()

                val wrappedScript = buildSandboxWrapper(
                    userCode = trimmedCode,
                    filesJsonLiteral = JSONObject.quote(filesJson)
                )

                withContext(Dispatchers.Main) {
                    webView?.evaluateJavascript(wrappedScript) { raw ->
                        if (!evalResult.isCompleted) {
                            evalResult.complete(raw ?: "null")
                        }
                    } ?: evalResult.complete("null")
                }

                val rawOutput = evalResult.await()
                val elapsed = System.currentTimeMillis() - startTime
                parseEvalPayload(rawOutput, elapsed)
            }
        } catch (e: TimeoutCancellationException) {
            SandboxExecutionResult(
                ok = false,
                value = "",
                logs = emptyList(),
                error = "Execution timed out after ${timeoutMs / 1000}s.",
                durationMs = System.currentTimeMillis() - startTime
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SandboxExecutionResult(
                ok = false,
                value = "",
                logs = emptyList(),
                error = e.localizedMessage ?: "Sandbox execution error.",
                durationMs = System.currentTimeMillis() - startTime
            )
        } finally {
            withContext(Dispatchers.Main) {
                webView?.apply {
                    stopLoading()
                    loadUrl("about:blank")
                    clearHistory()
                    removeAllViews()
                    destroy()
                }
            }
        }
    }

    private fun buildSandboxWrapper(userCode: String, filesJsonLiteral: String): String {
        val codeLiteral = JSONObject.quote(userCode)
        return """
            (function() {
              const __logs = [];
              const __cap = (s) => {
                const str = String(s);
                return str.length > 4000 ? str.slice(0, 4000) + '…' : str;
              };
              const __fmt = (v) => {
                if (typeof v === 'string') return v;
                try { return JSON.stringify(v); } catch (_) { return String(v); }
              };
              const console = {
                log: (...args) => { if (__logs.length < 80) __logs.push(__cap(args.map(__fmt).join(' '))); },
                warn: (...args) => { if (__logs.length < 80) __logs.push(__cap(args.map(__fmt).join(' '))); },
                error: (...args) => { if (__logs.length < 80) __logs.push(__cap(args.map(__fmt).join(' '))); }
              };
              try {
                const FILES = Object.freeze(JSON.parse($filesJsonLiteral));
                const HELPERS = Object.freeze({
                  parseCSV: (text) => {
                    const lines = String(text || '').trim().split(/\r?\n/).filter(Boolean);
                    if (!lines.length) return [];
                    const splitRow = (row) => {
                      const out = []; let cur = ''; let inQ = false;
                      for (let i = 0; i < row.length; i++) {
                        const c = row[i];
                        if (c === '"' && row[i + 1] === '"') { cur += '"'; i++; }
                        else if (c === '"') inQ = !inQ;
                        else if (c === ',' && !inQ) { out.push(cur.trim()); cur = ''; }
                        else cur += c;
                      }
                      out.push(cur.trim());
                      return out;
                    };
                    const headers = splitRow(lines[0]);
                    return lines.slice(1).map((line) => {
                      const cols = splitRow(line);
                      const obj = {};
                      headers.forEach((h, idx) => { obj[h] = cols[idx] ?? ''; });
                      return obj;
                    });
                  },
                  sum: (arr) => arr.reduce((a, b) => a + Number(b || 0), 0),
                  mean: (arr) => arr.length ? arr.reduce((a, b) => a + Number(b || 0), 0) / arr.length : 0,
                  median: (arr) => {
                    if (!arr.length) return 0;
                    const s = [...arr].map(Number).sort((a, b) => a - b);
                    const m = Math.floor(s.length / 2);
                    return s.length % 2 ? s[m] : (s[m - 1] + s[m]) / 2;
                  },
                  round: (n, digits = 2) => Number(Number(n).toFixed(digits)),
                  formatCurrency: (n) => '$' + Number(n).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
                });
                const fn = new Function('FILES', 'console', 'HELPERS', $codeLiteral);
                const result = fn(FILES, console, HELPERS);
                return JSON.stringify({
                  ok: true,
                  value: result === undefined ? '' : __cap(__fmt(result)),
                  logs: __logs,
                  error: null
                });
              } catch (err) {
                return JSON.stringify({
                  ok: false,
                  value: '',
                  logs: __logs,
                  error: err && err.message ? String(err.message) : String(err)
                });
              }
            })();
        """.trimIndent()
    }

    private fun parseEvalPayload(raw: String, elapsedMs: Long): SandboxExecutionResult {
        return try {
            // evaluateJavascript returns a JSON-encoded string literal for string returns
            val unquoted = if (raw.startsWith("\"") && raw.endsWith("\"")) {
                JSONObject("{\"v\":$raw}").getString("v")
            } else {
                raw
            }
            val obj = JSONObject(unquoted)
            val logsArr = obj.optJSONArray("logs") ?: JSONArray()
            val logs = buildList {
                for (i in 0 until logsArr.length()) {
                    add(logsArr.optString(i))
                }
            }
            SandboxExecutionResult(
                ok = obj.optBoolean("ok", false),
                value = obj.optString("value", ""),
                logs = logs,
                error = obj.optString("error").takeIf { it.isNotBlank() && it != "null" },
                durationMs = elapsedMs
            )
        } catch (e: Exception) {
            SandboxExecutionResult(
                ok = false,
                value = "",
                logs = emptyList(),
                error = "Could not parse script output: ${e.message}",
                durationMs = elapsedMs
            )
        }
    }
}
