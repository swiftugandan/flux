package com.example.data.local

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BackupImportSummary(
    val conversationsImported: Int,
    val notesImported: Int,
    val memoriesImported: Int,
    val customModesImported: Int
)

class BackupManager(
    private val context: Context,
    private val dao: FluxDao
) {
    suspend fun buildPortableBackupJson(): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("format", "flux-libfx-backup-v1")
        root.put("exportedAt", System.currentTimeMillis())

        val convArray = JSONArray()
        dao.getAllConversationsOnce().forEach { c ->
            convArray.put(JSONObject().apply {
                put("id", c.id)
                put("title", c.title)
                put("modeId", c.modeId)
                put("status", c.status)
                put("totalSteps", c.totalSteps)
                put("createdAt", c.createdAt)
                put("updatedAt", c.updatedAt)
            })
        }
        root.put("conversations", convArray)

        val turnArray = JSONArray()
        dao.getAllTurnsOnce().forEach { t ->
            turnArray.put(JSONObject().apply {
                put("id", t.id)
                put("conversationId", t.conversationId)
                put("promptText", t.promptText)
                put("attachmentPath", t.attachmentPath ?: JSONObject.NULL)
                put("attachmentType", t.attachmentType ?: JSONObject.NULL)
                put("attachmentName", t.attachmentName ?: JSONObject.NULL)
                put("status", t.status)
                put("currentStep", t.currentStep)
                put("startedAt", t.startedAt)
                put("finishedAt", t.finishedAt ?: JSONObject.NULL)
                put("errorMessage", t.errorMessage ?: JSONObject.NULL)
            })
        }
        root.put("turns", turnArray)

        val eventArray = JSONArray()
        dao.getAllEventsOnce().forEach { e ->
            eventArray.put(JSONObject().apply {
                put("conversationId", e.conversationId)
                put("turnId", e.turnId)
                put("stepIndex", e.stepIndex)
                put("eventType", e.eventType)
                put("payloadJson", e.payloadJson)
                put("timestamp", e.timestamp)
            })
        }
        root.put("events", eventArray)

        val notesArray = JSONArray()
        dao.getAllNotesOnce().forEach { n ->
            notesArray.put(JSONObject().apply {
                put("id", n.id)
                put("title", n.title)
                put("content", n.content)
                put("tags", n.tags)
                put("createdAt", n.createdAt)
                put("updatedAt", n.updatedAt)
            })
        }
        root.put("notes", notesArray)

        val memoryArray = JSONArray()
        dao.getAllMemoryFactsOnce().forEach { m ->
            memoryArray.put(JSONObject().apply {
                put("id", m.id)
                put("factKey", m.factKey)
                put("factValue", m.factValue)
                put("category", m.category)
                put("createdAt", m.createdAt)
                put("updatedAt", m.updatedAt)
            })
        }
        root.put("memories", memoryArray)

        val modesArray = JSONArray()
        dao.getAllModesOnce().filter { !it.isBuiltIn }.forEach { mode ->
            modesArray.put(JSONObject().apply {
                put("id", mode.id)
                put("name", mode.name)
                put("tagline", mode.tagline)
                put("iconKey", mode.iconKey)
                put("systemInstructions", mode.systemInstructions)
                put("maxSteps", mode.maxSteps)
                put("createdAt", mode.createdAt)
            })
        }
        root.put("customModes", modesArray)

        root.toString(2)
    }

    suspend fun exportToUri(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val json = buildPortableBackupJson()
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(json.toByteArray(Charsets.UTF_8))
                stream.flush()
            } ?: error("Unable to open destination file.")
        }
    }

    suspend fun importFromUri(uri: Uri): Result<BackupImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            } ?: error("Unable to read backup file.")

            val root = JSONObject(raw)
            var convCount = 0
            var noteCount = 0
            var memCount = 0
            var modeCount = 0

            val convs = root.optJSONArray("conversations") ?: JSONArray()
            for (i in 0 until convs.length()) {
                val o = convs.getJSONObject(i)
                val id = o.getString("id")
                dao.upsertConversation(
                    ConversationEntity(
                        id = id,
                        title = o.optString("title", "Restored Conversation"),
                        modeId = o.optString("modeId", "mode_everyday"),
                        status = if (o.optString("status") == "RUNNING") "INTERRUPTED" else o.optString("status", "IDLE"),
                        totalSteps = o.optInt("totalSteps", 0),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
                convCount++
            }

            val turns = root.optJSONArray("turns") ?: JSONArray()
            for (i in 0 until turns.length()) {
                val o = turns.getJSONObject(i)
                dao.upsertTurn(
                    TurnEntity(
                        id = o.getString("id"),
                        conversationId = o.getString("conversationId"),
                        promptText = o.optString("promptText", ""),
                        attachmentPath = o.optString("attachmentPath").takeIf { it.isNotBlank() && it != "null" },
                        attachmentType = o.optString("attachmentType").takeIf { it.isNotBlank() && it != "null" },
                        attachmentName = o.optString("attachmentName").takeIf { it.isNotBlank() && it != "null" },
                        status = if (o.optString("status") == "RUNNING") "INTERRUPTED" else o.optString("status", "COMPLETED"),
                        currentStep = o.optInt("currentStep", 0),
                        startedAt = o.optLong("startedAt", System.currentTimeMillis()),
                        finishedAt = if (o.isNull("finishedAt")) null else o.optLong("finishedAt"),
                        errorMessage = o.optString("errorMessage").takeIf { it.isNotBlank() && it != "null" }
                    )
                )
            }

            val events = root.optJSONArray("events") ?: JSONArray()
            val importedTurnIds = mutableSetOf<String>()
            for (i in 0 until events.length()) {
                val o = events.getJSONObject(i)
                val turnId = o.getString("turnId")
                if (turnId !in importedTurnIds && dao.getEventsForTurnOnce(turnId).isNotEmpty()) {
                    continue
                }
                importedTurnIds.add(turnId)
                dao.appendEvent(
                    FxEventEntity(
                        conversationId = o.getString("conversationId"),
                        turnId = turnId,
                        stepIndex = o.optInt("stepIndex", 0),
                        eventType = o.getString("eventType"),
                        payloadJson = o.optString("payloadJson", "{}"),
                        timestamp = o.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }

            val notes = root.optJSONArray("notes") ?: JSONArray()
            for (i in 0 until notes.length()) {
                val o = notes.getJSONObject(i)
                dao.upsertNote(
                    LibraryNoteEntity(
                        id = o.getString("id"),
                        title = o.optString("title", "Untitled Note"),
                        content = o.optString("content", ""),
                        tags = o.optString("tags", ""),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
                noteCount++
            }

            val memories = root.optJSONArray("memories") ?: JSONArray()
            for (i in 0 until memories.length()) {
                val o = memories.getJSONObject(i)
                dao.upsertMemoryFact(
                    MemoryFactEntity(
                        id = o.getString("id"),
                        factKey = o.getString("factKey"),
                        factValue = o.optString("factValue", ""),
                        category = o.optString("category", "General"),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
                memCount++
            }

            val customModes = root.optJSONArray("customModes") ?: JSONArray()
            for (i in 0 until customModes.length()) {
                val o = customModes.getJSONObject(i)
                dao.upsertMode(
                    AssistantModeEntity(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        tagline = o.optString("tagline", "Personal assistant"),
                        iconKey = o.optString("iconKey", "custom"),
                        systemInstructions = o.optString("systemInstructions", ""),
                        maxSteps = o.optInt("maxSteps", 10),
                        isBuiltIn = false,
                        createdAt = o.optLong("createdAt", System.currentTimeMillis())
                    )
                )
                modeCount++
            }

            BackupImportSummary(
                conversationsImported = convCount,
                notesImported = noteCount,
                memoriesImported = memCount,
                customModesImported = modeCount
            )
        }
    }
}
