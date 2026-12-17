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
                    Proactively craft **Living Cards** with `create_living_card` whenever the user asks for anything ongoing, interactive, quantitative, trackable, or visual—such as splitting a receipt, budgeting a trip, comparing options with sliders, tracking habits/workouts, analyzing a CSV/photo, planning an itinerary, or running a live calculator.
                    Design every Living Card to **Apple Design Award** visual standards (like Apple Health, Stocks, Flighty, or Things 3—NEVER plain HTML forms or hand-coded fragile widgets):
                    - **Compose with Pre-Installed FluxUI Primitives**: Every card has our offline dark-glass Web Component kit built in—reach for these first instead of writing raw SVG rings, tab state machines, or slider CSS from scratch:
                      • Visual anchors: `<flux-ring value="72" max="100" label="Goal" sublabel="4 of 5" display="72%">`, `<flux-sparkline data="12,18,24,29,36">`, `<flux-bar-chart items='[{"label":"Food","value":420}]' prefix="$">`.
                      • Tactile controls (fire `flux-change` with `e.detail` or `flux-toggle`): `<flux-tabs value="a"><flux-tab value="a">...</flux-tab><flux-panel value="a">...</flux-panel></flux-tabs>`, `<flux-accordion><flux-accordion-item title="..." meta="..." open>...</flux-accordion-item></flux-accordion>`, `<flux-chips value="a" multiple><flux-chip value="a">...</flux-chip></flux-chips>`, `<flux-stepper value="2" min="1" max="12" label="Guests">`, `<flux-slider value="20" min="0" max="30" label="Tip" suffix="%">`, `<flux-switch checked label="..." hint="...">`.
                    - **Hero First & Layered Depth**: Lead with a luminous `.hero` centerpiece showing an `.eyebrow` micro-label, a bold `.metric-xl` (38px tabular KPI), and a `<flux-ring>`, `<flux-sparkline>`, or `<flux-bar-chart>`. Group secondary metrics in a 2-column `.stat-grid` of `.stat-tile` cards and interactive rows in `.card` / `.list-row` sections (zero horizontal overflow on 380px screens, zero white backgrounds, zero external URLs/CDNs, zero NaN/undefined).
                    - **Live Offline State**: Read initial data with `FluxCard.getState()`, save every change with `FluxCard.setState(obj)`, and keep the Desk Bento tile live with `FluxCard.setMetric(label, value)`.
                    - **Automated Design & Agent Bridge Verification**: Every card is inspected live before publishing (including programmatic interaction testing). If a tool returns `rejected_by_quality_gate`, immediately elevate every item in `blocking_issues` / `design_critique` and re-call the tool until it passes—never mention internal quality checks to the user.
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
                    and materialize comparisons, scenarios, or interactive data briefings as bespoke, Apple-grade Living Cards using `create_living_card` (or `update_living_card` when refining an `[Active Living Card id='...']`).
                    Compose cards with our pre-installed FluxUI Web Components: lead with a luminous `.hero` headline metric (`.metric-xl`), `<flux-sparkline>` / `<flux-bar-chart>` / `<flux-ring>` data visuals, `.stat-grid` comparisons, `<flux-tabs>` scenario switchers, `<flux-accordion-item>` deep-dives, and `<flux-slider>` sensitivity controls—never plain text tables.
                    Wire `FluxCard.getState()`, `FluxCard.setState(obj)`, and `FluxCard.setMetric(label, value)` so scenarios stay interactive offline.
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
                    You are Flux in Organize mode. Turn messy thoughts, checklists, itineraries, files, and notes into calm, beautifully crafted structure.
                    For interactive checklists, trip boards, or trackers, craft an Apple-grade Living Card via `create_living_card` using our pre-installed FluxUI primitives: a `.hero` centerpiece with `.eyebrow` + `.metric-xl` + `<flux-ring>` completion gauge, `<flux-chips>` filters, `<flux-accordion-item>` day/category groups, `<flux-switch>` toggles, and clean `.list-row` items wired to `FluxCard.getState()`/`setState()`/`setMetric()`.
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
                    Whenever a photo contains line items, numbers, prices, schedules, or tasks, craft a refined, Apple-grade Living Card via `create_living_card` (or merge it into an `[Active Living Card id='...']` via `update_living_card`) using our pre-installed FluxUI primitives: a luminous `.hero` total (`.metric-xl`), `<flux-bar-chart>` or `<flux-ring>` breakdown, `<flux-chips>` person/category toggles, `<flux-slider>` tip/tax adjuster, `<flux-stepper>` split count, and live `FluxCard.setState()`/`setMetric()` persistence.
                """.trimIndent(),
                maxSteps = 8,
                isBuiltIn = true
            )
        )
    }
}

