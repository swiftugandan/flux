package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FluxDao {

    // Conversations
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    fun observeConversation(id: String): Flow<ConversationEntity?>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getConversation(id: String): ConversationEntity?

    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    suspend fun getAllConversationsOnce(): List<ConversationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(conversation: ConversationEntity)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    // Turns
    @Query("SELECT * FROM turns WHERE conversationId = :conversationId ORDER BY startedAt ASC")
    fun observeTurnsForConversation(conversationId: String): Flow<List<TurnEntity>>

    @Query("SELECT * FROM turns WHERE id = :turnId LIMIT 1")
    suspend fun getTurn(turnId: String): TurnEntity?

    @Query("SELECT * FROM turns ORDER BY startedAt ASC")
    suspend fun getAllTurnsOnce(): List<TurnEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTurn(turn: TurnEntity)

    @Query("DELETE FROM turns WHERE conversationId = :conversationId")
    suspend fun deleteTurnsForConversation(conversationId: String)

    @Query(
        "UPDATE turns SET status = 'INTERRUPTED' " +
            "WHERE status IN ('RUNNING', 'AWAITING_APPROVAL')"
    )
    suspend fun markStaleRunningTurnsInterrupted()

    @Query(
        "UPDATE conversations SET status = 'INTERRUPTED' " +
            "WHERE status IN ('RUNNING', 'AWAITING_APPROVAL')"
    )
    suspend fun markStaleRunningConversationsInterrupted()

    // Append-only FxEvents
    @Query("SELECT * FROM fx_events WHERE conversationId = :conversationId ORDER BY seq ASC")
    fun observeEventsForConversation(conversationId: String): Flow<List<FxEventEntity>>

    @Query("SELECT * FROM fx_events WHERE turnId = :turnId ORDER BY seq ASC")
    suspend fun getEventsForTurnOnce(turnId: String): List<FxEventEntity>

    @Query("SELECT * FROM fx_events ORDER BY seq ASC")
    suspend fun getAllEventsOnce(): List<FxEventEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun appendEvent(event: FxEventEntity): Long

    @Query("DELETE FROM fx_events WHERE conversationId = :conversationId")
    suspend fun deleteEventsForConversation(conversationId: String)

    // Atomic Turn Checkpoints
    @Query("SELECT * FROM turn_checkpoints WHERE turnId = :turnId LIMIT 1")
    suspend fun getCheckpoint(turnId: String): TurnCheckpointEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckpoint(checkpoint: TurnCheckpointEntity)

    @Query("DELETE FROM turn_checkpoints WHERE conversationId = :conversationId")
    suspend fun deleteCheckpointsForConversation(conversationId: String)

    // Assistant Modes
    @Query("SELECT * FROM assistant_modes ORDER BY isBuiltIn DESC, createdAt ASC")
    fun observeModes(): Flow<List<AssistantModeEntity>>

    @Query("SELECT * FROM assistant_modes WHERE id = :id LIMIT 1")
    suspend fun getMode(id: String): AssistantModeEntity?

    @Query("SELECT * FROM assistant_modes ORDER BY isBuiltIn DESC, createdAt ASC")
    suspend fun getAllModesOnce(): List<AssistantModeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMode(mode: AssistantModeEntity)

    @Query("DELETE FROM assistant_modes WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteCustomMode(id: String)

    // Library Notes
    @Query("SELECT * FROM library_notes ORDER BY updatedAt DESC")
    fun observeNotes(): Flow<List<LibraryNoteEntity>>

    @Query(
        "SELECT * FROM library_notes " +
            "WHERE title LIKE '%' || :query || '%' OR content LIKE '%' || :query || '%' OR tags LIKE '%' || :query || '%' " +
            "ORDER BY updatedAt DESC"
    )
    suspend fun searchNotes(query: String): List<LibraryNoteEntity>

    @Query("SELECT * FROM library_notes WHERE id = :id LIMIT 1")
    suspend fun getNote(id: String): LibraryNoteEntity?

    @Query("SELECT * FROM library_notes ORDER BY updatedAt DESC")
    suspend fun getAllNotesOnce(): List<LibraryNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: LibraryNoteEntity)

    @Query("DELETE FROM library_notes WHERE id = :id")
    suspend fun deleteNote(id: String)

    // Personal Memory Facts
    @Query("SELECT * FROM memory_facts ORDER BY updatedAt DESC")
    fun observeMemoryFacts(): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts WHERE LOWER(factKey) = LOWER(:key) LIMIT 1")
    suspend fun getMemoryByKey(key: String): MemoryFactEntity?

    @Query("SELECT * FROM memory_facts ORDER BY updatedAt DESC")
    suspend fun getAllMemoryFactsOnce(): List<MemoryFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemoryFact(fact: MemoryFactEntity)

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun deleteMemoryFact(id: String)

    @Query("DELETE FROM memory_facts WHERE LOWER(factKey) = LOWER(:key)")
    suspend fun deleteMemoryByKey(key: String)

    // Living Cards (Personal software on the Desk)
    @Query("SELECT * FROM living_cards ORDER BY pinned DESC, updatedAt DESC")
    fun observeLivingCards(): Flow<List<LivingCardEntity>>

    @Query("SELECT * FROM living_cards WHERE id = :id LIMIT 1")
    fun observeLivingCard(id: String): Flow<LivingCardEntity?>

    @Query("SELECT * FROM living_cards WHERE id = :id LIMIT 1")
    suspend fun getLivingCard(id: String): LivingCardEntity?

    @Query("SELECT * FROM living_cards ORDER BY pinned DESC, updatedAt DESC")
    suspend fun getAllLivingCardsOnce(): List<LivingCardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLivingCard(card: LivingCardEntity)

    @Query("UPDATE living_cards SET stateJson = :stateJson, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateLivingCardState(id: String, stateJson: String, updatedAt: Long)

    @Query("UPDATE living_cards SET metricLabel = :metricLabel, metricValue = :metricValue, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateLivingCardMetric(id: String, metricLabel: String, metricValue: String, updatedAt: Long)

    @Query("UPDATE living_cards SET pinned = :pinned, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateLivingCardPinned(id: String, pinned: Boolean, updatedAt: Long)

    @Query("DELETE FROM living_cards WHERE id = :id")
    suspend fun deleteLivingCard(id: String)
}

