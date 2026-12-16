package com.example.fx.tools

import com.example.data.local.CapabilityTrustLevel
import com.example.data.local.FluxDao
import com.example.data.local.LibraryNoteEntity
import com.example.data.local.MemoryFactEntity
import com.example.fx.FxParamSpec
import com.example.fx.FxParamType
import com.example.fx.FxRichCard
import com.example.fx.FxTool
import com.example.fx.FxToolContext
import com.example.fx.FxToolResult
import com.example.fx.FxToolSchema
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

fun createMemoryAndNotesTools(dao: FluxDao): List<FxTool> = listOf(
    object : FxTool {
        override val name = "library_save_note"
        override val packId = "memory"
        override val friendlyTitle = "Save a note to Library"
        override val activeNarration = "Saving a note to your Library…"
        override val description = "Create or update a clean note in the user's personal Library."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("title", FxParamType.STRING, "Clear, concise note title"),
                FxParamSpec("content", FxParamType.STRING, "Well-structured note body"),
                FxParamSpec("tags", FxParamType.STRING, "Optional comma-separated tags", required = false)
            )
        )
        override val idempotent = false
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override fun approvalPrompt(args: JSONObject): String {
            val title = args.optString("title").ifBlank { "a new note" }
            return "Save the note '$title' to your Library?"
        }

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val title = args.optString("title").trim().ifBlank { "Untitled Note" }
            val content = args.optString("content").trim()
            val tags = args.optString("tags").trim()
            val now = System.currentTimeMillis()
            val noteId = "note_${UUID.randomUUID().toString().take(10)}"

            dao.upsertNote(
                LibraryNoteEntity(
                    id = noteId,
                    title = title,
                    content = content,
                    tags = tags,
                    createdAt = now,
                    updatedAt = now
                )
            )
            return FxToolResult(
                outputJson = JSONObject()
                    .put("saved", true)
                    .put("note_id", noteId)
                    .put("title", title),
                richCard = FxRichCard.NoteCard(
                    noteId = noteId,
                    title = title,
                    preview = content.take(140)
                ),
                completedNarration = "Saved '$title' to Library"
            )
        }
    },
    object : FxTool {
        override val name = "library_search_notes"
        override val packId = "memory"
        override val friendlyTitle = "Search Library notes"
        override val activeNarration = "Searching your Library notes…"
        override val description = "Search saved notes in the user's Library by keyword or leave query empty to list recent notes."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("query", FxParamType.STRING, "Search keyword, or empty string for recent notes", required = false)
            )
        )
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val query = args.optString("query").trim()
            val notes = if (query.isBlank()) {
                dao.getAllNotesOnce().take(10)
            } else {
                dao.searchNotes(query).take(10)
            }
            val arr = JSONArray()
            notes.forEach { n ->
                arr.put(JSONObject().apply {
                    put("id", n.id)
                    put("title", n.title)
                    put("content", n.content.take(500))
                    put("tags", n.tags)
                })
            }
            return FxToolResult(
                outputJson = JSONObject().put("notes", arr).put("count", arr.length()),
                completedNarration = "Found ${arr.length()} note(s)"
            )
        }
    },
    object : FxTool {
        override val name = "memory_remember"
        override val packId = "memory"
        override val friendlyTitle = "Remember a personal fact"
        override val activeNarration = "Saving to your memory…"
        override val description = "Save or update a durable personal fact or preference so Flux remembers it in future conversations."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("key", FxParamType.STRING, "Short label for the fact, e.g. 'Favorite coffee' or 'Home city'"),
                FxParamSpec("value", FxParamType.STRING, "The detail to remember"),
                FxParamSpec("category", FxParamType.STRING, "Optional group such as Personal, Work, Travel, Preferences", required = false)
            )
        )
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override fun approvalPrompt(args: JSONObject): String {
            val k = args.optString("key").ifBlank { "this detail" }
            return "Remember '$k' for future conversations?"
        }

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val key = args.optString("key").trim().ifBlank { "Note" }
            val value = args.optString("value").trim()
            val category = args.optString("category").trim().ifBlank { "Personal" }
            val now = System.currentTimeMillis()
            val existing = dao.getMemoryByKey(key)
            val entity = (existing ?: MemoryFactEntity(
                id = "mem_${UUID.randomUUID().toString().take(10)}",
                factKey = key,
                factValue = value,
                category = category,
                createdAt = now
            )).copy(
                factValue = value,
                category = category,
                updatedAt = now
            )
            dao.upsertMemoryFact(entity)
            return FxToolResult(
                outputJson = JSONObject()
                    .put("remembered", true)
                    .put("key", key)
                    .put("value", value),
                richCard = FxRichCard.MemoryCard(
                    factKey = key,
                    factValue = value,
                    category = category
                ),
                completedNarration = "Remembered $key"
            )
        }
    },
    object : FxTool {
        override val name = "memory_recall"
        override val packId = "memory"
        override val friendlyTitle = "Check saved memories"
        override val activeNarration = "Checking what I remember…"
        override val description = "Retrieve facts and preferences Flux previously remembered for the user."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("filter", FxParamType.STRING, "Optional keyword filter", required = false)
            )
        )
        override val idempotent = true
        override val defaultPolicy = CapabilityTrustLevel.AUTO_ALLOW

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val filter = args.optString("filter").trim().lowercase()
            val facts = dao.getAllMemoryFactsOnce().filter { f ->
                filter.isBlank() ||
                    f.factKey.lowercase().contains(filter) ||
                    f.factValue.lowercase().contains(filter) ||
                    f.category.lowercase().contains(filter)
            }
            val arr = JSONArray()
            facts.forEach { f ->
                arr.put(JSONObject().apply {
                    put("key", f.factKey)
                    put("value", f.factValue)
                    put("category", f.category)
                })
            }
            return FxToolResult(
                outputJson = JSONObject().put("memories", arr).put("count", arr.length()),
                completedNarration = "Checked ${arr.length()} memory item(s)"
            )
        }
    },
    object : FxTool {
        override val name = "memory_forget"
        override val packId = "memory"
        override val friendlyTitle = "Forget a remembered fact"
        override val activeNarration = "Updating your memory…"
        override val description = "Remove a remembered fact from the user's personal memory by key."
        override val schema = FxToolSchema(
            listOf(
                FxParamSpec("key", FxParamType.STRING, "The fact label to forget")
            )
        )
        override val idempotent = false
        override val defaultPolicy = CapabilityTrustLevel.ASK

        override fun approvalPrompt(args: JSONObject): String {
            val k = args.optString("key").ifBlank { "this memory" }
            return "Forget '$k' from your saved memories?"
        }

        override suspend fun execute(args: JSONObject, context: FxToolContext): FxToolResult {
            val key = args.optString("key").trim()
            dao.deleteMemoryByKey(key)
            return FxToolResult(
                outputJson = JSONObject().put("forgotten", true).put("key", key),
                completedNarration = "Forgot $key"
            )
        }
    }
)
