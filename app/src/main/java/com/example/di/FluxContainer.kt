package com.example.di

import android.content.Context
import com.example.data.local.BackupManager
import com.example.data.local.FluxDao
import com.example.data.local.FluxDatabase
import com.example.data.local.FluxPreferences
import com.example.fx.FxEngine
import com.example.fx.tools.WorkspaceFileManager
import com.example.fx.tools.createCodeExecutionTools
import com.example.fx.tools.createDeviceUtilityTools
import com.example.fx.tools.createLivingCardTools
import com.example.fx.tools.createMemoryAndNotesTools
import com.example.fx.tools.createVisionTools
import com.example.fx.tools.createWebFetchTools
import com.example.fx.tools.createWorkspaceTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

data class CapabilityPackInfo(
    val packId: String,
    val title: String,
    val subtitle: String,
    val iconKey: String
)

class FluxContainer(context: Context) {
    val appContext: Context = context.applicationContext
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: FluxDatabase = FluxDatabase.getInstance(appContext)
    val dao: FluxDao = database.fluxDao()
    val preferences: FluxPreferences = FluxPreferences(appContext)
    val fileManager: WorkspaceFileManager = WorkspaceFileManager(appContext)
    val backupManager: BackupManager = BackupManager(appContext, dao)

    val capabilityPacks: List<CapabilityPackInfo> = listOf(
        CapabilityPackInfo(
            packId = "compute",
            title = "Smart Compute & Living Cards",
            subtitle = "Run private on-device calculations, analyze files, and sculpt interactive Living Cards.",
            iconKey = "compute"
        ),
        CapabilityPackInfo(
            packId = "files",
            title = "Documents & Files",
            subtitle = "Read, draft, and organize files in your personal Library.",
            iconKey = "folder"
        ),
        CapabilityPackInfo(
            packId = "memory",
            title = "Notes & Memory",
            subtitle = "Take clean notes and remember personal details across chats.",
            iconKey = "bookmark"
        ),
        CapabilityPackInfo(
            packId = "web",
            title = "Live Web Reading",
            subtitle = "Read links, summarize articles, and check live web feeds.",
            iconKey = "globe"
        ),
        CapabilityPackInfo(
            packId = "utilities",
            title = "Everyday Utilities",
            subtitle = "Live countdown timers, exact math, time checks, and clipboard.",
            iconKey = "timer"
        ),
        CapabilityPackInfo(
            packId = "vision",
            title = "Photo Vision",
            subtitle = "Understand photos, receipts, whiteboards, and visual details.",
            iconKey = "camera"
        )
    )

    val engine: FxEngine = FxEngine(
        dao = dao,
        preferences = preferences,
        tools = buildList {
            addAll(createLivingCardTools(appContext, dao))
            addAll(createCodeExecutionTools(appContext, fileManager))
            addAll(createWorkspaceTools(fileManager))
            addAll(createMemoryAndNotesTools(dao))
            addAll(createWebFetchTools())
            addAll(createDeviceUtilityTools(appContext))
            addAll(createVisionTools())
        }
    )

    init {
        initScope.launch {
            // Keep built-in curated modes up-to-date while preserving any user-created custom modes
            FluxDatabase.builtInModes.forEach { dao.upsertMode(it) }
            // Mark any turn interrupted by Android process death as cleanly resumable
            engine.initializeCrashRecovery()
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: FluxContainer? = null

        fun get(context: Context): FluxContainer {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: FluxContainer(context).also { INSTANCE = it }
            }
        }
    }
}
