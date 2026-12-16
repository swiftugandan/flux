package com.example.fx

import com.example.data.local.CapabilityTrustLevel
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.Schema
import org.json.JSONArray
import org.json.JSONObject

enum class FxParamType {
    STRING,
    INTEGER,
    NUMBER,
    BOOLEAN
}

data class FxParamSpec(
    val name: String,
    val type: FxParamType,
    val description: String,
    val required: Boolean = true,
    val enumValues: List<String>? = null
)

data class FxToolSchema(
    val params: List<FxParamSpec> = emptyList()
) {
    fun toFirebaseDeclaration(name: String, description: String): FunctionDeclaration {
        val parameters = LinkedHashMap<String, Schema>(params.size)
        params.forEach { p ->
            val schema = when {
                !p.enumValues.isNullOrEmpty() -> Schema.enumeration(p.enumValues, p.description)
                p.type == FxParamType.STRING -> Schema.string(p.description)
                p.type == FxParamType.INTEGER -> Schema.integer(p.description)
                p.type == FxParamType.NUMBER -> Schema.double(p.description)
                p.type == FxParamType.BOOLEAN -> Schema.boolean(p.description)
                else -> Schema.string(p.description)
            }
            parameters[p.name] = schema
        }
        val optional = params.filter { !it.required }.map { it.name }
        return FunctionDeclaration(
            name = name,
            description = description,
            parameters = parameters,
            optionalParameters = optional
        )
    }

    fun toOpenAiParametersJson(): JSONObject {
        val props = JSONObject()
        val requiredArr = JSONArray()
        params.forEach { p ->
            val propObj = JSONObject()
            propObj.put(
                "type",
                when (p.type) {
                    FxParamType.STRING -> "string"
                    FxParamType.INTEGER -> "integer"
                    FxParamType.NUMBER -> "number"
                    FxParamType.BOOLEAN -> "boolean"
                }
            )
            propObj.put("description", p.description)
            if (!p.enumValues.isNullOrEmpty()) {
                propObj.put("enum", JSONArray(p.enumValues))
            }
            props.put(p.name, propObj)
            if (p.required) {
                requiredArr.put(p.name)
            }
        }
        return JSONObject().apply {
            put("type", "object")
            put("properties", props)
            put("required", requiredArr)
        }
    }
}

data class FxToolContext(
    val conversationId: String,
    val turnId: String,
    val stepIndex: Int,
    val attachmentImagePath: String? = null,
    val attachmentDocumentName: String? = null,
    val onProgressNarration: (String) -> Unit = {}
)

sealed class FxRichCard(val cardType: String) {
    data class NoteCard(
        val noteId: String,
        val title: String,
        val preview: String
    ) : FxRichCard("note")

    data class FileCard(
        val fileName: String,
        val summary: String,
        val sizeBytes: Long
    ) : FxRichCard("file")

    data class MemoryCard(
        val factKey: String,
        val factValue: String,
        val category: String
    ) : FxRichCard("memory")

    data class TimerCard(
        val timerId: String,
        val label: String,
        val durationSeconds: Int,
        val endsAtMillis: Long
    ) : FxRichCard("timer")

    data class WebSummaryCard(
        val url: String,
        val title: String,
        val snippet: String
    ) : FxRichCard("web")

    data class ClipboardCard(
        val actionLabel: String,
        val preview: String
    ) : FxRichCard("clipboard")

    data class CalculationCard(
        val expression: String,
        val result: String
    ) : FxRichCard("calculation")

    data class PhotoInsightCard(
        val title: String,
        val detail: String
    ) : FxRichCard("photo")

    data class CodeResultCard(
        val title: String,
        val summary: String,
        val output: String,
        val code: String,
        val durationMs: Long
    ) : FxRichCard("code_result")

    data class InteractiveVisualCard(
        val title: String,
        val subtitle: String,
        val htmlContent: String,
        val heightDp: Int
    ) : FxRichCard("interactive_visual")

    data class LivingCardRef(
        val cardId: String,
        val title: String,
        val subtitle: String,
        val metricLabel: String,
        val metricValue: String,
        val accentKey: String,
        val iconKey: String,
        val isUpdate: Boolean = false
    ) : FxRichCard("living_card")

    fun toJson(): JSONObject = JSONObject().apply {
        put("cardType", cardType)
        when (this@FxRichCard) {
            is NoteCard -> {
                put("noteId", noteId)
                put("title", title)
                put("preview", preview)
            }
            is FileCard -> {
                put("fileName", fileName)
                put("summary", summary)
                put("sizeBytes", sizeBytes)
            }
            is MemoryCard -> {
                put("factKey", factKey)
                put("factValue", factValue)
                put("category", category)
            }
            is TimerCard -> {
                put("timerId", timerId)
                put("label", label)
                put("durationSeconds", durationSeconds)
                put("endsAtMillis", endsAtMillis)
            }
            is WebSummaryCard -> {
                put("url", url)
                put("title", title)
                put("snippet", snippet)
            }
            is ClipboardCard -> {
                put("actionLabel", actionLabel)
                put("preview", preview)
            }
            is CalculationCard -> {
                put("expression", expression)
                put("result", result)
            }
            is PhotoInsightCard -> {
                put("title", title)
                put("detail", detail)
            }
            is CodeResultCard -> {
                put("title", title)
                put("summary", summary)
                put("output", output)
                put("code", code)
                put("durationMs", durationMs)
            }
            is InteractiveVisualCard -> {
                put("title", title)
                put("subtitle", subtitle)
                put("htmlContent", htmlContent)
                put("heightDp", heightDp)
            }
            is LivingCardRef -> {
                put("cardId", cardId)
                put("title", title)
                put("subtitle", subtitle)
                put("metricLabel", metricLabel)
                put("metricValue", metricValue)
                put("accentKey", accentKey)
                put("iconKey", iconKey)
                put("isUpdate", isUpdate)
            }
        }
    }

    companion object {
        fun fromJson(obj: JSONObject?): FxRichCard? {
            if (obj == null) return null
            return when (obj.optString("cardType")) {
                "note" -> NoteCard(
                    noteId = obj.optString("noteId"),
                    title = obj.optString("title"),
                    preview = obj.optString("preview")
                )
                "file" -> FileCard(
                    fileName = obj.optString("fileName"),
                    summary = obj.optString("summary"),
                    sizeBytes = obj.optLong("sizeBytes", 0L)
                )
                "memory" -> MemoryCard(
                    factKey = obj.optString("factKey"),
                    factValue = obj.optString("factValue"),
                    category = obj.optString("category", "General")
                )
                "timer" -> TimerCard(
                    timerId = obj.optString("timerId"),
                    label = obj.optString("label"),
                    durationSeconds = obj.optInt("durationSeconds", 0),
                    endsAtMillis = obj.optLong("endsAtMillis", 0L)
                )
                "web" -> WebSummaryCard(
                    url = obj.optString("url"),
                    title = obj.optString("title"),
                    snippet = obj.optString("snippet")
                )
                "clipboard" -> ClipboardCard(
                    actionLabel = obj.optString("actionLabel"),
                    preview = obj.optString("preview")
                )
                "calculation" -> CalculationCard(
                    expression = obj.optString("expression"),
                    result = obj.optString("result")
                )
                "photo" -> PhotoInsightCard(
                    title = obj.optString("title"),
                    detail = obj.optString("detail")
                )
                "code_result" -> CodeResultCard(
                    title = obj.optString("title"),
                    summary = obj.optString("summary"),
                    output = obj.optString("output"),
                    code = obj.optString("code"),
                    durationMs = obj.optLong("durationMs", 0L)
                )
                "interactive_visual" -> InteractiveVisualCard(
                    title = obj.optString("title"),
                    subtitle = obj.optString("subtitle"),
                    htmlContent = obj.optString("htmlContent"),
                    heightDp = obj.optInt("heightDp", 300)
                )
                "living_card" -> LivingCardRef(
                    cardId = obj.optString("cardId"),
                    title = obj.optString("title"),
                    subtitle = obj.optString("subtitle"),
                    metricLabel = obj.optString("metricLabel"),
                    metricValue = obj.optString("metricValue"),
                    accentKey = obj.optString("accentKey", "periwinkle"),
                    iconKey = obj.optString("iconKey", "sparkles"),
                    isUpdate = obj.optBoolean("isUpdate", false)
                )
                else -> null
            }
        }
    }
}

data class FxToolResult(
    val outputJson: JSONObject,
    val richCard: FxRichCard? = null,
    val completedNarration: String? = null,
    val isError: Boolean = false
)

interface FxTool {
    val name: String
    val packId: String
    val friendlyTitle: String
    val activeNarration: String
    val description: String
    val schema: FxToolSchema
    val idempotent: Boolean
    val defaultPolicy: CapabilityTrustLevel

    fun approvalPrompt(args: JSONObject): String = "Allow Flux to run $friendlyTitle?"

    suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult
}

data class FxToolCall(
    val id: String,
    val name: String,
    val argsJson: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("argsJson", argsJson)
    }

    companion object {
        fun fromJson(obj: JSONObject): FxToolCall = FxToolCall(
            id = obj.optString("id"),
            name = obj.optString("name"),
            argsJson = obj.optString("argsJson", "{}")
        )
    }
}

sealed class FxMessage {
    data class User(
        val text: String,
        val attachmentImagePath: String? = null
    ) : FxMessage()

    data class Assistant(
        val text: String,
        val toolCalls: List<FxToolCall> = emptyList()
    ) : FxMessage()

    data class ToolResult(
        val callId: String,
        val toolName: String,
        val outputJson: String
    ) : FxMessage()

    fun toJson(): JSONObject = when (this) {
        is User -> JSONObject().apply {
            put("role", "user")
            put("text", text)
            if (attachmentImagePath != null) put("attachmentImagePath", attachmentImagePath)
        }
        is Assistant -> JSONObject().apply {
            put("role", "assistant")
            put("text", text)
            val arr = JSONArray()
            toolCalls.forEach { arr.put(it.toJson()) }
            put("toolCalls", arr)
        }
        is ToolResult -> JSONObject().apply {
            put("role", "tool")
            put("callId", callId)
            put("toolName", toolName)
            put("outputJson", outputJson)
        }
    }

    companion object {
        fun listToJson(messages: List<FxMessage>): String {
            val arr = JSONArray()
            messages.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun listFromJson(raw: String): List<FxMessage> {
            val result = mutableListOf<FxMessage>()
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return result
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                when (o.optString("role")) {
                    "user" -> result.add(
                        User(
                            text = o.optString("text"),
                            attachmentImagePath = o.optString("attachmentImagePath")
                                .takeIf { it.isNotBlank() && it != "null" }
                        )
                    )
                    "assistant" -> {
                        val calls = mutableListOf<FxToolCall>()
                        val callsArr = o.optJSONArray("toolCalls")
                        if (callsArr != null) {
                            for (j in 0 until callsArr.length()) {
                                callsArr.optJSONObject(j)?.let { calls.add(FxToolCall.fromJson(it)) }
                            }
                        }
                        result.add(Assistant(text = o.optString("text"), toolCalls = calls))
                    }
                    "tool" -> result.add(
                        ToolResult(
                            callId = o.optString("callId"),
                            toolName = o.optString("toolName"),
                            outputJson = o.optString("outputJson", "{}")
                        )
                    )
                }
            }
            return result
        }
    }
}

enum class FxApprovalDecision {
    ALLOW_ONCE,
    ALLOW_IN_SESSION,
    DENY
}

data class FxApprovalRequest(
    val callId: String,
    val toolName: String,
    val friendlyTitle: String,
    val promptMessage: String,
    val detailPreview: String
)

data class FxTokenUsage(
    val promptTokens: Int = 0,
    val cachedPromptTokens: Int = 0,
    val outputTokens: Int = 0,
    val thoughtTokens: Int = 0
) {
    val hasData: Boolean
        get() = promptTokens > 0 || outputTokens > 0 || cachedPromptTokens > 0
}

data class FxModelStepResult(
    val text: String,
    val toolCalls: List<FxToolCall>,
    val modelUsed: String,
    val usage: FxTokenUsage = FxTokenUsage()
)
