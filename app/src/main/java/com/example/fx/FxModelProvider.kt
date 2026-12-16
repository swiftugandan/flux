package com.example.fx

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.example.data.local.CustomEngineConfig
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val TAG = "FxModelProvider"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

interface FxModelProvider {
    val providerLabel: String

    suspend fun streamStep(
        systemInstruction: String,
        messages: List<FxMessage>,
        tools: List<FxTool>,
        onTextDelta: suspend (String) -> Unit,
        onFailover: suspend (String) -> Unit
    ): FxModelStepResult
}

/**
 * Primary Gemini provider powered by Firebase AI Logic (`Firebase.ai`) + App Check.
 * Uses `gemini-4-hydrogen` (ThinkingLevel.LOW) with automatic split-timeout failover
 * to `gemini-3.5-flash-lite` (ThinkingLevel.MINIMAL).
 */
class FirebaseGeminiProvider : FxModelProvider {

    override val providerLabel: String = "Gemini"

    private val jsonParser = Json { ignoreUnknownKeys = true }

    private data class ModelCacheKey(
        val modelName: String,
        val level: ThinkingLevel,
        val systemInstruction: String,
        val toolSignature: String
    )

    private val modelCacheLock = Any()
    private val modelCache = object : LinkedHashMap<ModelCacheKey, GenerativeModel>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ModelCacheKey, GenerativeModel>?): Boolean {
            return size > 8
        }
    }

    private val bitmapCacheLock = Any()
    private val bitmapCache = object : LinkedHashMap<String, Bitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
            return size > 4
        }
    }

    private data class CachedCallPart(
        val part: FunctionCallPart,
        val originalId: String?
    )

    private val callPartCacheLock = Any()
    private val callPartCache = object : LinkedHashMap<String, CachedCallPart>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedCallPart>?): Boolean {
            return size > 32
        }
    }

    private fun getOrBuildModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstruction: String,
        tools: List<FxTool>
    ): GenerativeModel {
        val sortedTools = tools.sortedBy { it.name }
        val toolSignature = sortedTools.joinToString(",") { it.name }
        val key = ModelCacheKey(
            modelName = modelName,
            level = level,
            systemInstruction = systemInstruction,
            toolSignature = toolSignature
        )
        synchronized(modelCacheLock) {
            modelCache[key]?.let { return it }
        }
        val declarations = sortedTools.map { it.schema.toFirebaseDeclaration(it.name, it.description) }
        val aiTools = if (declarations.isNotEmpty()) {
            listOf(Tool.functionDeclarations(declarations))
        } else {
            null
        }
        val built = Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content { text(systemInstruction) },
            tools = aiTools
        )
        synchronized(modelCacheLock) {
            modelCache[key] = built
        }
        return built
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in msg }
        }
        return false
    }

    override suspend fun streamStep(
        systemInstruction: String,
        messages: List<FxMessage>,
        tools: List<FxTool>,
        onTextDelta: suspend (String) -> Unit,
        onFailover: suspend (String) -> Unit
    ): FxModelStepResult {
        val primaryModel by lazy {
            getOrBuildModel(
                modelName = "gemini-4-hydrogen",
                level = ThinkingLevel.LOW,
                systemInstruction = systemInstruction,
                tools = tools
            )
        }
        val fallbackModel by lazy {
            getOrBuildModel(
                modelName = "gemini-3.5-flash-lite",
                level = ThinkingLevel.MINIMAL,
                systemInstruction = systemInstruction,
                tools = tools
            )
        }

        val contents = withContext(Dispatchers.IO) {
            toFirebaseContents(messages)
        }

        suspend fun runStreaming(model: GenerativeModel, modelName: String): FxModelStepResult {
            val textBuilder = StringBuilder()
            val calls = mutableListOf<FxToolCall>()
            val seenCallKeys = mutableSetOf<String>()
            var latestUsage = FxTokenUsage()

            model.generateContentStream(contents).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    textBuilder.append(delta)
                    onTextDelta(delta)
                }
                chunk.usageMetadata?.let { meta ->
                    latestUsage = FxTokenUsage(
                        promptTokens = meta.promptTokenCount,
                        cachedPromptTokens = meta.cachedContentTokenCount,
                        outputTokens = meta.candidatesTokenCount ?: 0,
                        thoughtTokens = meta.thoughtsTokenCount
                    )
                }
                chunk.functionCalls.forEach { fnCall ->
                    val argsObj = jsonMapToOrgJson(fnCall.args)
                    val originalId = fnCall.id?.takeIf { it.isNotBlank() }
                    val callId = originalId ?: "call_${UUID.randomUUID().toString().take(8)}"
                    val dedupeKey = "${fnCall.name}:${argsObj}"
                    if (seenCallKeys.add(dedupeKey)) {
                        synchronized(callPartCacheLock) {
                            callPartCache[callId] = CachedCallPart(part = fnCall, originalId = originalId)
                        }
                        calls.add(
                            FxToolCall(
                                id = callId,
                                name = fnCall.name,
                                argsJson = argsObj.toString()
                            )
                        )
                    }
                }
            }
            val finalText = textBuilder.toString()
            if (finalText.isBlank() && calls.isEmpty()) {
                error("I didn't receive a complete response just now. Tap Continue to try again.")
            }
            return FxModelStepResult(
                text = finalText,
                toolCalls = calls,
                modelUsed = modelName,
                usage = latestUsage
            )
        }

        return try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                runStreaming(primaryModel, "gemini-4-hydrogen")
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; switching to fast fallback", e)
            onFailover("gemini-3.5-flash-lite")
            withTimeout(FALLBACK_TIMEOUT_MS) {
                runStreaming(fallbackModel, "gemini-3.5-flash-lite")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model transient error; switching to fast fallback", e)
            onFailover("gemini-3.5-flash-lite")
            withTimeout(FALLBACK_TIMEOUT_MS) {
                runStreaming(fallbackModel, "gemini-3.5-flash-lite")
            }
        }
    }

    private fun loadCachedBitmap(filePath: String): Bitmap? {
        synchronized(bitmapCacheLock) {
            bitmapCache[filePath]?.let { if (!it.isRecycled) return it }
        }
        val decoded = loadScaledBitmap(filePath) ?: return null
        synchronized(bitmapCacheLock) {
            bitmapCache[filePath] = decoded
        }
        return decoded
    }

    private fun getCachedCallPart(callId: String): CachedCallPart? {
        synchronized(callPartCacheLock) {
            return callPartCache[callId]
        }
    }

    private fun toFirebaseContents(messages: List<FxMessage>): List<Content> {
        val result = mutableListOf<Content>()
        var i = 0
        while (i < messages.size) {
            when (messages[i]) {
                is FxMessage.User, is FxMessage.ToolResult -> {
                    // Gemini API requires strict user/model role alternation, and FunctionResponsePart
                    // must be sent under role = "user" with parallel tool results grouped together.
                    val userBatch = mutableListOf<FxMessage>()
                    while (i < messages.size && (messages[i] is FxMessage.User || messages[i] is FxMessage.ToolResult)) {
                        userBatch.add(messages[i])
                        i++
                    }
                    result.add(
                        content(role = "user") {
                            for (item in userBatch) {
                                when (item) {
                                    is FxMessage.ToolResult -> {
                                        val jsonObj = parseStringToKotlinxJsonObject(item.outputJson)
                                        val cached = getCachedCallPart(item.callId)
                                        val wireId = if (cached != null) {
                                            cached.originalId
                                        } else {
                                            item.callId.takeUnless { it.isBlank() || it.startsWith("call_") }
                                        }
                                        part(
                                            FunctionResponsePart(
                                                name = item.toolName,
                                                response = jsonObj,
                                                id = wireId
                                            )
                                        )
                                    }
                                    is FxMessage.User -> {
                                        val bitmap = item.attachmentImagePath?.let { loadCachedBitmap(it) }
                                        if (bitmap != null) {
                                            image(bitmap)
                                        }
                                        if (item.text.isNotBlank()) {
                                            text(item.text)
                                        } else if (bitmap != null) {
                                            text("Please look at this photo and help me with it.")
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    )
                }
                is FxMessage.Assistant -> {
                    val modelBatch = mutableListOf<FxMessage.Assistant>()
                    while (i < messages.size && messages[i] is FxMessage.Assistant) {
                        val a = messages[i] as FxMessage.Assistant
                        if (a.text.isNotBlank() || a.toolCalls.isNotEmpty()) {
                            modelBatch.add(a)
                        }
                        i++
                    }
                    if (modelBatch.isNotEmpty()) {
                        result.add(
                            content(role = "model") {
                                for (a in modelBatch) {
                                    if (a.text.isNotBlank()) {
                                        text(a.text)
                                    }
                                    a.toolCalls.forEach { call ->
                                        val cached = getCachedCallPart(call.id)
                                        if (cached != null) {
                                            // Preserves original SDK FunctionCallPart (including any thoughtSignature)
                                            part(cached.part)
                                        } else {
                                            val parsedArgs = parseArgsToKotlinxMap(call.argsJson)
                                            val wireId = call.id.takeUnless { it.isBlank() || it.startsWith("call_") }
                                            part(FunctionCallPart(name = call.name, args = parsedArgs, id = wireId))
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
        return result
    }

    private fun parseStringToKotlinxJsonObject(raw: String): JsonObject {
        return try {
            val element = jsonParser.parseToJsonElement(raw)
            element.jsonObject
        } catch (_: Exception) {
            JsonObject(mapOf("result" to JsonPrimitive(raw)))
        }
    }

    private fun parseArgsToKotlinxMap(raw: String): Map<String, JsonElement> {
        return parseStringToKotlinxJsonObject(raw)
    }

    private fun jsonMapToOrgJson(map: Map<String, JsonElement>): JSONObject {
        val obj = JSONObject()
        map.forEach { (key, value) ->
            obj.put(key, convertKotlinxElement(value))
        }
        return obj
    }

    private fun convertKotlinxElement(element: JsonElement): Any {
        return when (element) {
            is JsonNull -> JSONObject.NULL
            is JsonPrimitive -> {
                if (element.isString) {
                    element.content
                } else {
                    element.content.toBooleanStrictOrNull()
                        ?: element.content.toLongOrNull()
                        ?: element.content.toDoubleOrNull()
                        ?: element.content
                }
            }
            is JsonObject -> jsonMapToOrgJson(element)
            is JsonArray -> JSONArray().apply {
                element.forEach { put(convertKotlinxElement(it)) }
            }
        }
    }
}

/**
 * OpenAI-compatible Server-Sent Events (SSE) provider supporting custom servers,
 * Ollama on LAN, OpenRouter, vLLM, or OpenAI endpoints with streaming & tool calls.
 */
class OpenAiCompatibleProvider(
    private val config: CustomEngineConfig,
    private val client: OkHttpClient = sharedHttpClient
) : FxModelProvider {

    override val providerLabel: String = config.label.ifBlank { "Custom Engine" }

    override suspend fun streamStep(
        systemInstruction: String,
        messages: List<FxMessage>,
        tools: List<FxTool>,
        onTextDelta: suspend (String) -> Unit,
        onFailover: suspend (String) -> Unit
    ): FxModelStepResult = withContext(Dispatchers.IO) {
        val baseUrl = config.baseUrl.trimEnd('/')
        if (baseUrl.isBlank()) {
            error("Please configure your custom engine URL in Settings → Advanced.")
        }
        val endpointUrl = if (baseUrl.endsWith("/chat/completions")) {
            baseUrl
        } else {
            "$baseUrl/chat/completions"
        }

        val sortedTools = tools.sortedBy { it.name }
        val payload = JSONObject().apply {
            put("model", config.modelId.ifBlank { "llama3.2" })
            put("stream", true)
            put("messages", buildOpenAiMessages(systemInstruction, messages))
            if (sortedTools.isNotEmpty()) {
                val toolsArr = JSONArray()
                sortedTools.forEach { tool ->
                    toolsArr.put(JSONObject().apply {
                        put("type", "function")
                        put("function", JSONObject().apply {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("parameters", tool.schema.toOpenAiParametersJson())
                        })
                    })
                }
                put("tools", toolsArr)
            }
        }

        val requestBuilder = Request.Builder()
            .url(endpointUrl)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "text/event-stream")
        if (config.apiKey.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer ${config.apiKey}")
        }

        val textBuilder = StringBuilder()
        val toolCallBuilders = linkedMapOf<Int, MutableToolCallBuilder>()
        var latestUsage = FxTokenUsage()

        client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string()?.take(300).orEmpty()
                error("Custom engine returned HTTP ${response.code}: $errBody")
            }
            val body = response.body ?: error("Custom engine returned an empty response.")
            val contentType = response.header("Content-Type").orEmpty().lowercase()

            if ("application/json" in contentType && "event-stream" !in contentType) {
                // Graceful fallback when an OpenAI-compatible proxy returns non-streaming JSON
                val jsonObj = JSONObject(body.string())
                parseOpenAiUsage(jsonObj.optJSONObject("usage"))?.let { latestUsage = it }
                val choices = jsonObj.optJSONArray("choices")
                if (choices != null && choices.length() > 0) {
                    val message = choices.getJSONObject(0).optJSONObject("message")
                    val content = message?.optString("content", "").orEmpty()
                    if (content.isNotEmpty() && message?.isNull("content") == false) {
                        textBuilder.append(content)
                        onTextDelta(content)
                    }
                    val tcArr = message?.optJSONArray("tool_calls")
                    if (tcArr != null) {
                        for (i in 0 until tcArr.length()) {
                            val tcObj = tcArr.getJSONObject(i)
                            val builder = toolCallBuilders.getOrPut(i) { MutableToolCallBuilder() }
                            builder.id = tcObj.optString("id")
                            val fnObj = tcObj.optJSONObject("function")
                            builder.name.append(fnObj?.optString("name").orEmpty())
                            builder.arguments.append(fnObj?.optString("arguments").orEmpty())
                        }
                    }
                }
            } else {
                val reader = body.charStream().buffered()
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    currentCoroutineContext().ensureActive()
                    val trimmed = line?.trim().orEmpty()
                    if (!trimmed.startsWith("data:")) continue
                    val data = trimmed.removePrefix("data:").trim()
                    if (data == "[DONE]" || data.isEmpty()) break

                    val chunkObj = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    parseOpenAiUsage(chunkObj.optJSONObject("usage"))?.let { latestUsage = it }
                    val choices = chunkObj.optJSONArray("choices") ?: continue
                    if (choices.length() == 0) continue
                    val delta = choices.getJSONObject(0).optJSONObject("delta") ?: continue

                    val contentDelta = delta.optString("content", "")
                    if (contentDelta.isNotEmpty() && !delta.isNull("content")) {
                        textBuilder.append(contentDelta)
                        onTextDelta(contentDelta)
                    }

                    val tcArr = delta.optJSONArray("tool_calls")
                    if (tcArr != null) {
                        for (i in 0 until tcArr.length()) {
                            val tcObj = tcArr.getJSONObject(i)
                            val idx = tcObj.optInt("index", i)
                            val builder = toolCallBuilders.getOrPut(idx) { MutableToolCallBuilder() }
                            tcObj.optString("id").takeIf { it.isNotBlank() }?.let { builder.id = it }
                            val fnObj = tcObj.optJSONObject("function")
                            if (fnObj != null) {
                                fnObj.optString("name").takeIf { it.isNotBlank() }?.let {
                                    builder.name.append(it)
                                }
                                fnObj.optString("arguments").takeIf { it.isNotEmpty() }?.let {
                                    builder.arguments.append(it)
                                }
                            }
                        }
                    }
                }
            }
        }

        val calls = toolCallBuilders.values
            .filter { it.name.isNotBlank() }
            .map { b ->
                FxToolCall(
                    id = b.id.ifBlank { "call_${UUID.randomUUID().toString().take(8)}" },
                    name = b.name.toString(),
                    argsJson = b.arguments.toString().ifBlank { "{}" }
                )
            }

        FxModelStepResult(
            text = textBuilder.toString(),
            toolCalls = calls,
            modelUsed = config.modelId.ifBlank { "custom" },
            usage = latestUsage
        )
    }

    private fun parseOpenAiUsage(usageObj: JSONObject?): FxTokenUsage? {
        if (usageObj == null) return null
        val prompt = usageObj.optInt("prompt_tokens", 0)
        val completion = usageObj.optInt("completion_tokens", 0)
        val cached = usageObj.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens", 0)
            ?: usageObj.optInt("cached_tokens", 0)
        val reasoning = usageObj.optJSONObject("completion_tokens_details")?.optInt("reasoning_tokens", 0) ?: 0
        val u = FxTokenUsage(
            promptTokens = prompt,
            cachedPromptTokens = cached,
            outputTokens = completion,
            thoughtTokens = reasoning
        )
        return if (u.hasData) u else null
    }

    companion object {
        private val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
        }
    }

    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = config.baseUrl.trimEnd('/')
            require(baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) {
                "URL must start with http:// or https://"
            }
            val modelsUrl = "$baseUrl/models"
            val req = Request.Builder().url(modelsUrl).get().apply {
                if (config.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${config.apiKey}")
                }
            }.build()
            client.newCall(req).execute().use { res ->
                if (res.isSuccessful) {
                    "Connected to ${config.label} (HTTP ${res.code})"
                } else {
                    error("Server responded with HTTP ${res.code}")
                }
            }
        }
    }

    private fun buildOpenAiMessages(systemInstruction: String, messages: List<FxMessage>): JSONArray {
        val arr = JSONArray()
        arr.put(JSONObject().apply {
            put("role", "system")
            put("content", systemInstruction)
        })
        messages.forEach { msg ->
            when (msg) {
                is FxMessage.User -> {
                    val imgPath = msg.attachmentImagePath
                    if (imgPath != null) {
                        val b64 = encodeImageBase64(imgPath)
                        if (b64 != null) {
                            val parts = JSONArray().apply {
                                put(JSONObject().apply {
                                    put("type", "text")
                                    put("text", msg.text.ifBlank { "Describe this photo." })
                                })
                                put(JSONObject().apply {
                                    put("type", "image_url")
                                    put("image_url", JSONObject().apply {
                                        put("url", "data:image/jpeg;base64,$b64")
                                    })
                                })
                            }
                            arr.put(JSONObject().apply {
                                put("role", "user")
                                put("content", parts)
                            })
                        } else {
                            arr.put(JSONObject().apply {
                                put("role", "user")
                                put("content", msg.text)
                            })
                        }
                    } else {
                        arr.put(JSONObject().apply {
                            put("role", "user")
                            put("content", msg.text)
                        })
                    }
                }
                is FxMessage.Assistant -> {
                    arr.put(JSONObject().apply {
                        put("role", "assistant")
                        put("content", msg.text.ifBlank { JSONObject.NULL })
                        if (msg.toolCalls.isNotEmpty()) {
                            val tcArr = JSONArray()
                            msg.toolCalls.forEach { tc ->
                                tcArr.put(JSONObject().apply {
                                    put("id", tc.id)
                                    put("type", "function")
                                    put("function", JSONObject().apply {
                                        put("name", tc.name)
                                        put("arguments", tc.argsJson)
                                    })
                                })
                            }
                            put("tool_calls", tcArr)
                        }
                    })
                }
                is FxMessage.ToolResult -> {
                    arr.put(JSONObject().apply {
                        put("role", "tool")
                        put("tool_call_id", msg.callId)
                        put("name", msg.toolName)
                        put("content", msg.outputJson)
                    })
                }
            }
        }
        return arr
    }

    private class MutableToolCallBuilder {
        var id: String = ""
        val name = StringBuilder()
        val arguments = StringBuilder()
    }
}

internal fun loadScaledBitmap(filePath: String, maxDimension: Int = 1400): Bitmap? {
    val file = File(filePath)
    if (!file.exists()) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(filePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null
        var sampleSize = 1
        while (width / sampleSize > maxDimension || height / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeFile(filePath, opts)
    } catch (e: Exception) {
        Log.e(TAG, "Failed to decode bitmap at $filePath", e)
        null
    }
}

private fun encodeImageBase64(filePath: String): String? {
    val bmp = loadScaledBitmap(filePath, maxDimension = 1024) ?: return null
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}
