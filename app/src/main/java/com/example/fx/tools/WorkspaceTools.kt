package com.example.fx.tools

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

fun createWorkspaceTools(fileManager: WorkspaceFileManager): List<FxTool> = listOf(
    object : FxTool {
        override val name = "workspace_list_files"
        override val packId = "files"
        override val friendlyTitle = "Browse saved files"
        override val activeNarration = "Checking your saved files…"
        override val description = "List all files currently saved in the user's Library workspace."
        override val schema = FxToolSchema()
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            fileManager.refreshFiles()
            val arr = JSONArray()
            fileManager.files.value.forEach { f ->
                arr.put(JSONObject().apply {
                    put("name", f.name)
                    put("sizeBytes", f.sizeBytes)
                })
            }
            return FxToolResult(
                outputJson = JSONObject().put("files", arr).put("count", arr.length()),
                completedNarration = "Checked ${arr.length()} saved file(s)"
            )
        }
    },
    object : FxTool {
        override val name = "workspace_read_file"
        override val packId = "files"
        override val friendlyTitle = "Read a saved file"
        override val activeNarration = "Reading your document…"
        override val description = "Read the text contents of a saved file from the user's Library workspace."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("file_name", FxParamType.STRING, "Exact file name to read, e.g. report.md")
            )
        )
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val fileName = args.optString("file_name").trim()
            val content = fileManager.readFile(fileName)
                ?: return FxToolResult(
                    outputJson = JSONObject().put("error", "File '$fileName' was not found."),
                    isError = true
                )
            val truncated = content.take(12_000)
            return FxToolResult(
                outputJson = JSONObject()
                    .put("file_name", fileName)
                    .put("content", truncated)
                    .put("truncated", content.length > 12_000),
                richCard = FxRichCard.FileCard(
                    fileName = fileName,
                    summary = truncated.lines().firstOrNull { it.isNotBlank() }?.take(90) ?: "Opened document",
                    sizeBytes = content.toByteArray().size.toLong()
                ),
                completedNarration = "Read $fileName"
            )
        }
    },
    object : FxTool {
        override val name = "workspace_write_file"
        override val packId = "files"
        override val friendlyTitle = "Save a file to Library"
        override val activeNarration = "Saving your file…"
        override val description = "Create or overwrite a text or markdown file in the user's Library workspace."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("file_name", FxParamType.STRING, "File name including extension, e.g. plan.md"),
                FxParamSpec("content", FxParamType.STRING, "Full text content to save into the file")
            )
        )
        override val idempotent = false
        override val defaultPolicy = CapabilityTrustLevel.ASK

        override fun approvalPrompt(args: JSONObject): String {
            val fileName = args.optString("file_name").ifBlank { "a file" }
            return "Save '$fileName' to your Library?"
        }

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val fileName = args.optString("file_name").trim().ifBlank { "document.md" }
            val content = args.optString("content")
            val saved = fileManager.writeFile(fileName, content)
            return FxToolResult(
                outputJson = JSONObject()
                    .put("saved", true)
                    .put("file_name", saved.name)
                    .put("sizeBytes", saved.sizeBytes),
                richCard = FxRichCard.FileCard(
                    fileName = saved.name,
                    summary = content.lines().firstOrNull { it.isNotBlank() }?.take(90) ?: "Saved to Library",
                    sizeBytes = saved.sizeBytes
                ),
                completedNarration = "Saved ${saved.name}"
            )
        }
    },
    object : FxTool {
        override val name = "workspace_delete_file"
        override val packId = "files"
        override val friendlyTitle = "Remove a saved file"
        override val activeNarration = "Removing file…"
        override val description = "Delete a file from the user's Library workspace."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("file_name", FxParamType.STRING, "File name to remove")
            )
        )
        override val idempotent = false
        override val defaultPolicy = CapabilityTrustLevel.ASK

        override fun approvalPrompt(args: JSONObject): String {
            val fileName = args.optString("file_name").ifBlank { "this file" }
            return "Remove '$fileName' from your Library?"
        }

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val fileName = args.optString("file_name").trim()
            val removed = fileManager.deleteFile(fileName)
            return FxToolResult(
                outputJson = JSONObject().put("deleted", removed).put("file_name", fileName),
                completedNarration = if (removed) "Removed $fileName" else "File not found"
            )
        }
    }
)
