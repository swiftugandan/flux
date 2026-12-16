package com.example.fx.tools

import android.content.Context
import com.example.data.local.CapabilityTrustLevel
import com.example.fx.FxParamSpec
import com.example.fx.FxParamType
import com.example.fx.FxRichCard
import com.example.fx.FxTool
import com.example.fx.FxToolContext
import com.example.fx.FxToolResult
import com.example.fx.FxToolSchema
import org.json.JSONArray
import org.json.JSONObject

fun createCodeExecutionTools(
    context: Context,
    fileManager: WorkspaceFileManager
): List<FxTool> {
    val sandbox = OnDeviceJsSandbox(context)

    return listOf(
        object : FxTool {
            override val name = "run_code"
            override val packId = "compute"
            override val friendlyTitle = "Run private on-device computation"
            override val activeNarration = "Running the numbers…"
            override val description = """
                Execute synchronous JavaScript (ES2023) privately on-device inside a zero-network sandbox to perform
                accurate calculations, data/CSV/JSON analysis, financial models, simulations, or text transformations.
                Use `return value;` to return a final result and `console.log(...)` for intermediate lines.
                Built-in read-only `HELPERS` are available: `HELPERS.parseCSV(text)`, `HELPERS.sum(arr)`, `HELPERS.mean(arr)`, `HELPERS.median(arr)`, `HELPERS.round(n, digits)`, and `HELPERS.formatCurrency(n, symbol)`.
                If `workspace_files` is passed (comma-separated file names), those files are injected read-only as `FILES["name"]`.
            """.trimIndent()
            override val schema = FxToolSchema(
                listOf(
                    FxParamSpec("title", FxParamType.STRING, "Short plain-English summary of what is being computed, e.g. '10-year mortgage breakdown'"),
                    FxParamSpec("code", FxParamType.STRING, "Synchronous JavaScript body ending with `return ...;`"),
                    FxParamSpec("workspace_files", FxParamType.STRING, "Optional comma-separated file names from Library to expose in FILES", required = false)
                )
            )
            override val idempotent = true
            override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

            override fun approvalPrompt(args: JSONObject): String {
                val title = args.optString("title").ifBlank { "a private calculation" }
                return "Run on-device calculation for '$title'?"
            }

            override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
                val title = args.optString("title").trim().ifBlank { "Verified calculation" }
                val code = args.optString("code")
                val requestedFiles = args.optString("workspace_files")
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }

                val filesMap = mutableMapOf<String, String>()
                for (name in requestedFiles.take(5)) {
                    fileManager.readFile(name)?.let { content ->
                        filesMap[name] = content.take(120_000)
                    }
                }

                val res = sandbox.execute(code = code, filesMap = filesMap)
                val combinedOutput = buildString {
                    if (res.logs.isNotEmpty()) {
                        append(res.logs.joinToString("\n"))
                    }
                    if (res.value.isNotBlank()) {
                        if (isNotEmpty()) append("\n")
                        append(res.value)
                    }
                }.trim()

                val outputJson = JSONObject().apply {
                    put("ok", res.ok)
                    put("result", res.value)
                    put("logs", JSONArray(res.logs))
                    put("durationMs", res.durationMs)
                    if (res.error != null) put("error", res.error)
                }

                val summary = when {
                    !res.ok -> res.error ?: "Calculation did not complete"
                    combinedOutput.isNotBlank() -> combinedOutput.lines().first().take(120)
                    else -> "Completed cleanly"
                }

                return FxToolResult(
                    outputJson = outputJson,
                    richCard = if (res.ok) {
                        FxRichCard.CodeResultCard(
                            title = title,
                            summary = summary,
                            output = combinedOutput.take(3000),
                            code = code.take(6000),
                            durationMs = res.durationMs
                        )
                    } else null,
                    completedNarration = if (res.ok) "Computed $title" else "Refining calculation…",
                    isError = !res.ok
                )
            }
        }
    )
}
