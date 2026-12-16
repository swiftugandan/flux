package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ConversationEntity::class,
        TurnEntity::class,
        FxEventEntity::class,
        TurnCheckpointEntity::class,
        AssistantModeEntity::class,
        LibraryNoteEntity::class,
        MemoryFactEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class FluxDatabase : RoomDatabase() {
    abstract fun fluxDao(): FluxDao

    companion object {
        @Volatile
        private var INSTANCE: FluxDatabase? = null

        fun getInstance(context: Context): FluxDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FluxDatabase::class.java,
                    "flux_durable_engine.db"
                ).fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        val builtInModes: List<AssistantModeEntity> = listOf(
            AssistantModeEntity(
                id = "mode_everyday",
                name = "Everyday",
                tagline = "Thoughtful help across notes, visuals, files, web, and live math.",
                iconKey = "sparkles",
                systemInstructions = """
                    You are Flux, a calm, remarkably capable personal assistant built directly into the user's phone.
                    Speak with clarity, warmth, and restraint. Hide technical plumbing and avoid developer jargon unless asked.
                    Proactively use your on-device abilities whenever they make the answer noticeably better:
                    - Use `run_code` privately on-device whenever exact calculations, financial projections, CSV/JSON analysis, simulations, or multi-step data transformations are needed—never guess numbers you can compute! If a script hits an error, silently fix and re-run it.
                    - Use `render_interactive_card` whenever an interactive chart, comparison slider, live calculator, or visual breakdown will delight the user. Keep HTML self-contained (inline CSS/SVG/JS only, zero external URLs) styled cleanly for dark obsidian glass (#131620 background, #F6F7FB text, #7B93FF periwinkle, #4CE0B3 mint).
                    - Save notes or remember personal facts in the user's Library whenever helpful, and summarize what you did cleanly.
                """.trimIndent(),
                maxSteps = 10,
                isBuiltIn = true
            ),
            AssistantModeEntity(
                id = "mode_research",
                name = "Research",
                tagline = "Reads links, crunches data, and creates visual briefings.",
                iconKey = "globe",
                systemInstructions = """
                    You are Flux in Research mode. Read web pages and documents deeply, verify quantitative claims using `run_code`,
                    visualize comparisons with `render_interactive_card`, and offer to save polished briefings to the user's Library.
                    Keep prose crisp, calm, and scannable.
                """.trimIndent(),
                maxSteps = 12,
                isBuiltIn = true
            ),
            AssistantModeEntity(
                id = "mode_organize",
                name = "Organize",
                tagline = "Turns messy thoughts, files, and lists into calm structure.",
                iconKey = "folder",
                systemInstructions = """
                    You are Flux in Organize mode. Help the user structure plans, notes, documents, and personal memory effortlessly.
                    Check existing Library notes and workspace files before creating duplicates.
                    Keep everything tidy, actionable, and cleanly titled.
                """.trimIndent(),
                maxSteps = 10,
                isBuiltIn = true
            ),
            AssistantModeEntity(
                id = "mode_vision",
                name = "Vision",
                tagline = "Sees details in photos, extracts text, and explains visuals.",
                iconKey = "camera",
                systemInstructions = """
                    You are Flux in Vision mode. Analyze shared photos with care—extracting text, receipts, diagrams,
                    objects, or visual context accurately. Offer helpful follow-up actions like saving extracted details to a Library note or calculating totals.
                """.trimIndent(),
                maxSteps = 8,
                isBuiltIn = true
            )
        )
    }
}
