package com.example.fx.tools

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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

fun createWebFetchTools(
    client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
): List<FxTool> = listOf(
    object : FxTool {
        override val name = "web_read_page"
        override val packId = "web"
        override val friendlyTitle = "Read a web page or JSON feed"
        override val activeNarration = "Reading from the web…"
        override val description = "Fetch a web page or public JSON API via HTTP GET and extract clean readable text."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("url", FxParamType.STRING, "Full http:// or https:// URL to fetch")
            )
        )
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override fun approvalPrompt(args: JSONObject): String {
            val url = args.optString("url").take(60)
            return "Read content from $url?"
        }

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult =
            withContext(Dispatchers.IO) {
                val url = args.optString("url").trim()
                if (!url.startsWith("https://") && !url.startsWith("http://")) {
                    return@withContext FxToolResult(
                        outputJson = JSONObject().put("error", "URL must start with https:// or http://"),
                        isError = true
                    )
                }

                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "FluxAndroid/1.0")
                    .get()
                    .build()

                client.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty().take(120_000)
                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    val title = extractHtmlTitle(rawBody) ?: url.removePrefix("https://").removePrefix("http://").substringBefore("/")
                    val cleanedText = if ("json" in contentType || rawBody.trimStart().startsWith("{") || rawBody.trimStart().startsWith("[")) {
                        rawBody.take(8_000)
                    } else {
                        stripHtmlToReadableText(rawBody).take(8_000)
                    }

                    FxToolResult(
                        outputJson = JSONObject()
                            .put("statusCode", response.code)
                            .put("url", url)
                            .put("title", title)
                            .put("content", cleanedText),
                        richCard = FxRichCard.WebSummaryCard(
                            url = url,
                            title = title,
                            snippet = cleanedText.take(160)
                        ),
                        completedNarration = "Read $title",
                        isError = !response.isSuccessful
                    )
                }
            }
    },
    object : FxTool {
        override val name = "web_send_json"
        override val packId = "web"
        override val friendlyTitle = "Send a web API request"
        override val activeNarration = "Sending web request…"
        override val description = "Send an HTTP POST JSON payload to a webhook or web API endpoint."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("url", FxParamType.STRING, "Full http:// or https:// endpoint URL"),
                FxParamSpec("json_body", FxParamType.STRING, "Valid JSON object string to send")
            )
        )
        override val idempotent = false
        override val defaultPolicy = CapabilityTrustLevel.ASK

        override fun approvalPrompt(args: JSONObject): String {
            val url = args.optString("url").take(60)
            return "Send a web request to $url?"
        }

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult =
            withContext(Dispatchers.IO) {
                val url = args.optString("url").trim()
                val jsonBody = args.optString("json_body").ifBlank { "{}" }
                if (!url.startsWith("https://") && !url.startsWith("http://")) {
                    return@withContext FxToolResult(
                        outputJson = JSONObject().put("error", "URL must start with https:// or http://"),
                        isError = true
                    )
                }
                val req = Request.Builder()
                    .url(url)
                    .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(req).execute().use { res ->
                    val reply = res.body?.string().orEmpty().take(6000)
                    FxToolResult(
                        outputJson = JSONObject()
                            .put("statusCode", res.code)
                            .put("response", reply),
                        richCard = FxRichCard.WebSummaryCard(
                            url = url,
                            title = "Request completed (${res.code})",
                            snippet = reply.take(140).ifBlank { "Status ${res.code}" }
                        ),
                        completedNarration = "Completed web request",
                        isError = !res.isSuccessful
                    )
                }
            }
    }
)

private fun extractHtmlTitle(html: String): String? {
    val match = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .find(html) ?: return null
    return match.groupValues[1]
        .replace(Regex("\\s+"), " ")
        .trim()
        .takeIf { it.isNotBlank() }
}

private fun stripHtmlToReadableText(html: String): String {
    return html
        .replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
        .replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
