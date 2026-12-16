package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.configureAppCheck
import com.example.di.FluxContainer
import com.example.ui.screens.AskScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.FluxTheme
import com.example.ui.viewmodel.AskViewModel
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.SettingsViewModel

private enum class FluxDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    ASK("Ask", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
    LIBRARY("Library", Icons.Rounded.Bookmarks, Icons.Outlined.Bookmarks),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings)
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

    val askViewModel: AskViewModel = viewModel(factory = AskViewModel.factory(container))
    val libraryViewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
    val settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))

    var currentDestination by rememberSaveable { mutableStateOf(FluxDestination.ASK) }

    BackHandler(enabled = currentDestination != FluxDestination.ASK) {
        currentDestination = FluxDestination.ASK
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        if (useRail) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing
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
                        DestinationContent(
                            destination = currentDestination,
                            askViewModel = askViewModel,
                            libraryViewModel = libraryViewModel,
                            settingsViewModel = settingsViewModel,
                            onOpenNote = { noteId ->
                                libraryViewModel.openNoteById(noteId)
                                currentDestination = FluxDestination.LIBRARY
                            },
                            onOpenFile = { fileName ->
                                libraryViewModel.openFileFromDeepLink(fileName)
                                currentDestination = FluxDestination.LIBRARY
                            },
                            onOpenMemory = {
                                libraryViewModel.openMemoryTab()
                                currentDestination = FluxDestination.LIBRARY
                            }
                        )
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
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
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                ) {
                    DestinationContent(
                        destination = currentDestination,
                        askViewModel = askViewModel,
                        libraryViewModel = libraryViewModel,
                        settingsViewModel = settingsViewModel,
                        onOpenNote = { noteId ->
                            libraryViewModel.openNoteById(noteId)
                            currentDestination = FluxDestination.LIBRARY
                        },
                        onOpenFile = { fileName ->
                            libraryViewModel.openFileFromDeepLink(fileName)
                            currentDestination = FluxDestination.LIBRARY
                        },
                        onOpenMemory = {
                            libraryViewModel.openMemoryTab()
                            currentDestination = FluxDestination.LIBRARY
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DestinationContent(
    destination: FluxDestination,
    askViewModel: AskViewModel,
    libraryViewModel: LibraryViewModel,
    settingsViewModel: SettingsViewModel,
    onOpenNote: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenMemory: () -> Unit
) {
    when (destination) {
        FluxDestination.ASK -> AskScreen(
            viewModel = askViewModel,
            onOpenNote = onOpenNote,
            onOpenFile = onOpenFile,
            onOpenMemory = onOpenMemory
        )
        FluxDestination.LIBRARY -> LibraryScreen(
            viewModel = libraryViewModel
        )
        FluxDestination.SETTINGS -> SettingsScreen(
            viewModel = settingsViewModel
        )
    }
}
