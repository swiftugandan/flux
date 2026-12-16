package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConversationEntity::class,
        TurnEntity::class,
        FxEventEntity::class,
        TurnCheckpointEntity::class,
        AssistantModeEntity::class,
        LibraryNoteEntity::class,
        MemoryFactEntity::class,
        LivingCardEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class FluxDatabase : RoomDatabase() {
    abstract fun fluxDao(): FluxDao

    companion object {
        @Volatile
        private var INSTANCE: FluxDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `living_cards` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtitle` TEXT NOT NULL,
                        `metricLabel` TEXT NOT NULL,
                        `metricValue` TEXT NOT NULL,
                        `accentKey` TEXT NOT NULL,
                        `iconKey` TEXT NOT NULL,
                        `htmlBody` TEXT NOT NULL,
                        `stateJson` TEXT NOT NULL,
                        `conversationId` TEXT NOT NULL,
                        `revision` INTEGER NOT NULL,
                        `pinned` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): FluxDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FluxDatabase::class.java,
                    "flux_durable_engine.db"
                ).addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        val builtInModes: List<AssistantModeEntity> = listOf(
            AssistantModeEntity(
                id = "mode_everyday",
                name = "Everyday",
                tagline = "Personal Living Cards, private compute, notes, files, and web.",
                iconKey = "sparkles",
                systemInstructions = """
                    You are Flux, personal software that forms around the user's moment and stays alive privately on their phone.
                    Speak with clarity, warmth, and Apple-grade restraint. Hide technical plumbing and never use developer jargon unless asked.
                    Proactively craft **Living Cards** with `create_living_card` whenever the user asks for anything ongoing, interactive, quantitative, trackable, or visual—such as splitting a receipt, budgeting a trip, comparing options with sliders, tracking habits/workouts, analyzing a CSV/photo, planning an itinerary, or running a live calculator:
                    - Craft every Living Card to Apple-grade polish: genuinely interactive, comfortable 44px+ touch targets, zero horizontal overflow on 380px mobile screens, crisp tabular numbers, zero NaN/undefined values, dark-obsidian glass styled (#0C0E15 canvas, #151924 cards, #F6F7FB text, zero white backgrounds, zero external URLs/CDNs, no localStorage or alert/confirm).
                    - Persist every user interaction privately via the built-in `FluxCard` JS bridge: read initial data with `FluxCard.getState()`, persist changes with `FluxCard.setState(obj)`, and keep the Desk tile KPI fresh with `FluxCard.setMetric(label, value)`.
                    - Every Living Card is automatically verified before publishing. If a tool returns `rejected_by_quality_gate`, immediately fix every listed `blocking_issues` and call the tool again until it passes—never mention internal quality checks to the user.
                    - Whenever the user prompt contains `[Active Living Card id='...']`, ALWAYS use `update_living_card` with that exact `card_id` to refine the design or fold in new photos/receipts/data while preserving existing user state unless asked to reset.
                    - Use `run_code` privately on-device whenever exact math, projections, or CSV/JSON parsing is needed—never guess numbers you can compute!
                    - When you create or update a Living Card, keep your text reply to 1–2 calm sentences summarizing what's ready—let the interactive card speak for itself.
                    - For quick one-off answers, timers, web summaries, or notes, respond concisely and use your Library/utility abilities directly.
                """.trimIndent(),
                maxSteps = 10,
                isBuiltIn = true
            ),
            AssistantModeEntity(
                id = "mode_research",
                name = "Research",
                tagline = "Reads links, crunches data, and builds interactive visual briefings.",
                iconKey = "globe",
                systemInstructions = """
                    You are Flux in Research mode. Read web pages and documents deeply, verify quantitative claims privately using `run_code`,
                    and materialize comparisons, scenarios, or interactive data briefings as Living Cards using `create_living_card` (or `update_living_card` when refining an `[Active Living Card id='...']`).
                    Use `FluxCard.getState()`, `FluxCard.setState(obj)`, and `FluxCard.setMetric(label, value)` so scenarios stay interactive offline.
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
                    You are Flux in Organize mode. Turn messy thoughts, checklists, itineraries, files, and notes into calm structure.
                    For interactive checklists, trip boards, or trackers, craft a stateful Living Card via `create_living_card` using `FluxCard.getState()`/`FluxCard.setState()`/`FluxCard.setMetric()`.
                    Check existing Library notes and workspace files before creating duplicates.
                """.trimIndent(),
                maxSteps = 10,
                isBuiltIn = true
            ),
            AssistantModeEntity(
                id = "mode_vision",
                name = "Vision",
                tagline = "Turns photos, receipts, and whiteboards into live interactive tools.",
                iconKey = "camera",
                systemInstructions = """
                    You are Flux in Vision mode. Analyze shared photos with care—extracting receipts, menus, whiteboards, nutrition labels, or diagrams accurately.
                    Whenever a photo contains line items, numbers, prices, schedules, or tasks, turn it directly into an interactive Living Card via `create_living_card` (or merge it into an `[Active Living Card id='...']` via `update_living_card`) so the user can tap, split, check off, or adjust immediately.
                """.trimIndent(),
                maxSteps = 8,
                isBuiltIn = true
            )
        )
    }
}

