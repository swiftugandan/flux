package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val modeId: String,
    val status: String = "IDLE", // IDLE, RUNNING, AWAITING_APPROVAL, INTERRUPTED, ERROR
    val totalSteps: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "turns",
    indices = [Index(value = ["conversationId"])]
)
data class TurnEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val promptText: String,
    val attachmentPath: String? = null,
    val attachmentType: String? = null, // "image" or "document"
    val attachmentName: String? = null,
    val status: String = "RUNNING", // RUNNING, AWAITING_APPROVAL, COMPLETED, INTERRUPTED, ABORTED, FAILED
    val currentStep: Int = 0,
    val startedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
    val errorMessage: String? = null
)

@Entity(
    tableName = "fx_events",
    indices = [Index(value = ["conversationId"]), Index(value = ["turnId"])]
)
data class FxEventEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val conversationId: String,
    val turnId: String,
    val stepIndex: Int,
    val eventType: String,
    val payloadJson: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "turn_checkpoints")
data class TurnCheckpointEntity(
    @PrimaryKey val turnId: String,
    val conversationId: String,
    val stepIndex: Int,
    val serializedMessagesJson: String,
    val pendingToolCallsJson: String = "[]",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "assistant_modes")
data class AssistantModeEntity(
    @PrimaryKey val id: String,
    val name: String,
    val tagline: String,
    val iconKey: String, // "sparkles", "globe", "folder", "camera", "custom"
    val systemInstructions: String,
    val maxSteps: Int = 10,
    val isBuiltIn: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "library_notes")
data class LibraryNoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val content: String,
    val tags: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey val id: String,
    val factKey: String,
    val factValue: String,
    val category: String = "General",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "living_cards")
data class LivingCardEntity(
    @PrimaryKey val id: String,
    val title: String,
    val subtitle: String,
    val metricLabel: String = "",
    val metricValue: String = "",
    val accentKey: String = "periwinkle",
    val iconKey: String = "sparkles",
    val htmlBody: String,
    val stateJson: String = "{}",
    val conversationId: String,
    val revision: Int = 1,
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

