package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.configureAppCheck
import com.example.di.FluxContainer
import com.example.ui.screens.DeskScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.FluxTheme
import com.example.ui.viewmodel.DeskViewModel
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.SettingsViewModel

private enum class FluxDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    DESK("Desk", Icons.Rounded.SpaceDashboard, Icons.Outlined.SpaceDashboard),
    LIBRARY("Library", Icons.Rounded.Bookmarks, Icons.Outlined.Bookmarks)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Mandatory App Check configuration with launch intent before any UI or ViewModel
        configureAppCheck(this, intent)

        // STEP 2: Full edge-to-edge rendering
        enableEdgeToEdge()

        setContent {
            FluxTheme {
                FluxAppRoot()
            }
        }
    }
}

@Composable
private fun FluxAppRoot() {
    val context = LocalContext.current
    val container = remember(context) { FluxContainer.get(context) }

    val deskViewModel: DeskViewModel = viewModel(factory = DeskViewModel.factory(container))
    val deskUiState by deskViewModel.uiState.collectAsStateWithLifecycle()
    val libraryViewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
    val settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))

    var currentDestination by rememberSaveable { mutableStateOf(FluxDestination.DESK) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val isCardFocused = currentDestination == FluxDestination.DESK && deskUiState.focusedCard != null

    BackHandler(enabled = showSettings) {
        showSettings = false
    }

    BackHandler(enabled = !showSettings && currentDestination != FluxDestination.DESK) {
        currentDestination = FluxDestination.DESK
    }

    val openNote: (String) -> Unit = { noteId ->
        showSettings = false
        libraryViewModel.openNoteById(noteId)
        currentDestination = FluxDestination.LIBRARY
    }
    val openFile: (String) -> Unit = { fileName ->
        showSettings = false
        libraryViewModel.openFileFromDeepLink(fileName)
        currentDestination = FluxDestination.LIBRARY
    }
    val openMemory: () -> Unit = {
        showSettings = false
        libraryViewModel.openMemoryTab()
        currentDestination = FluxDestination.LIBRARY
    }
    val openSettings: () -> Unit = {
        showSettings = true
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        if (showSettings) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.systemBars
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                ) {
                    SecondaryOverlayTopBar(
                        title = "Settings",
                        onBack = { showSettings = false }
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        SettingsScreen(
                            viewModel = settingsViewModel,
                            showTopTitle = false
                        )
                    }
                }
            }
        } else if (useRail) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.systemBars
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ) {
                        Spacer(modifier = Modifier.height(12.dp))
                        FluxDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentDestination = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_${dest.name.lowercase()}")
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        PrimaryDestinationContent(
                            destination = currentDestination,
                            deskViewModel = deskViewModel,
                            libraryViewModel = libraryViewModel,
                            onOpenSettings = openSettings,
                            onOpenNote = openNote,
                            onOpenFile = openFile,
                            onOpenMemory = openMemory
                        )
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.systemBars,
                bottomBar = {
                    if (!isCardFocused) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            tonalElevation = 0.dp
                        ) {
                            FluxDestination.entries.forEach { dest ->
                                val selected = currentDestination == dest
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentDestination = dest },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_${dest.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                ) {
                    PrimaryDestinationContent(
                        destination = currentDestination,
                        deskViewModel = deskViewModel,
                        libraryViewModel = libraryViewModel,
                        onOpenSettings = openSettings,
                        onOpenNote = openNote,
                        onOpenFile = openFile,
                        onOpenMemory = openMemory
                    )
                }
            }
        }
    }
}

@Composable
private fun PrimaryDestinationContent(
    destination: FluxDestination,
    deskViewModel: DeskViewModel,
    libraryViewModel: LibraryViewModel,
    onOpenSettings: () -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenMemory: () -> Unit
) {
    when (destination) {
        FluxDestination.DESK -> DeskScreen(
            viewModel = deskViewModel,
            onOpenSettings = onOpenSettings,
            onOpenNote = onOpenNote,
            onOpenFile = onOpenFile,
            onOpenMemory = onOpenMemory
        )
        FluxDestination.LIBRARY -> LibraryScreen(
            viewModel = libraryViewModel
        )
    }
}

@Composable
private fun SecondaryOverlayTopBar(
    title: String,
    onBack: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("overlay_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to Desk",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
