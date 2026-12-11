package com.example.ui

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.di.AppContainer
import com.example.ui.components.UpdateAvailableDialog
import com.example.ui.components.WhatsNewDialog
import com.example.ui.screens.DetailsScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.FavoritesScreen
import com.example.ui.screens.FoldersScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.DriveShelfTheme
import com.example.ui.theme.LocalLiteMode
import com.example.ui.viewmodel.DetailsViewModel
import com.example.ui.viewmodel.DownloadsViewModel
import com.example.ui.viewmodel.DriveShelfViewModelFactory
import com.example.ui.viewmodel.FavoritesViewModel
import com.example.ui.viewmodel.FoldersViewModel
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.UpdateViewModel

object DriveShelfRoutes {
    const val LIBRARY = "library"
    const val FOLDERS = "folders"
    const val FAVORITES = "favorites"
    const val DOWNLOADS = "downloads"
    const val SETTINGS = "settings"
    const val DETAILS_PATTERN = "details/{driveFileId}"

    fun details(driveFileId: String): String = "details/${Uri.encode(driveFileId)}"
}

private data class TopLevelDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TOP_LEVEL_DESTINATIONS = listOf(
    TopLevelDestination(
        route = DriveShelfRoutes.LIBRARY,
        label = "Biblioteca",
        selectedIcon = Icons.Filled.LocalLibrary,
        unselectedIcon = Icons.Outlined.LocalLibrary
    ),
    TopLevelDestination(
        route = DriveShelfRoutes.FOLDERS,
        label = "Pastas",
        selectedIcon = Icons.Filled.Folder,
        unselectedIcon = Icons.Outlined.Folder
    ),
    TopLevelDestination(
        route = DriveShelfRoutes.FAVORITES,
        label = "Favoritos",
        selectedIcon = Icons.Filled.Star,
        unselectedIcon = Icons.Outlined.StarBorder
    ),
    TopLevelDestination(
        route = DriveShelfRoutes.DOWNLOADS,
        label = "Baixados",
        selectedIcon = Icons.Filled.CloudDone,
        unselectedIcon = Icons.Outlined.CloudDone
    ),
    TopLevelDestination(
        route = DriveShelfRoutes.SETTINGS,
        label = "Config.",
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings
    )
)

@Composable
fun DriveShelfApp(container: AppContainer) {
    val appContext = LocalContext.current.applicationContext
    val factory = DriveShelfViewModelFactory(appContext = appContext, container = container)

    val libraryViewModel: LibraryViewModel = viewModel(factory = factory)
    val foldersViewModel: FoldersViewModel = viewModel(factory = factory)
    val favoritesViewModel: FavoritesViewModel = viewModel(factory = factory)
    val downloadsViewModel: DownloadsViewModel = viewModel(factory = factory)
    val settingsViewModel: SettingsViewModel = viewModel(factory = factory)
    val updateViewModel: UpdateViewModel = viewModel(factory = factory)

    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        updateViewModel.onAppLaunched()
    }
    LaunchedEffect(settings.liteModeEnabled) {
        container.applyLiteModeImageLoader(settings.liteModeEnabled)
    }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showNavigationChrome = TOP_LEVEL_DESTINATIONS.any { it.route == currentRoute }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    DriveShelfTheme(themeMode = settings.themeMode) {
        CompositionLocalProvider(LocalLiteMode provides settings.liteModeEnabled) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (showNavigationChrome && !useNavigationRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            TOP_LEVEL_DESTINATIONS.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp)
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_tab_${dest.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (showNavigationChrome && useNavigationRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            TOP_LEVEL_DESTINATIONS.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp)
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_rail_${dest.route}")
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = DriveShelfRoutes.LIBRARY,
                        enterTransition = {
                            if (settings.liteModeEnabled) EnterTransition.None else fadeIn(tween(220))
                        },
                        exitTransition = {
                            if (settings.liteModeEnabled) ExitTransition.None else fadeOut(tween(180))
                        },
                        popEnterTransition = {
                            if (settings.liteModeEnabled) EnterTransition.None else fadeIn(tween(220))
                        },
                        popExitTransition = {
                            if (settings.liteModeEnabled) ExitTransition.None else fadeOut(tween(180))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(DriveShelfRoutes.LIBRARY) {
                            LibraryScreen(
                                viewModel = libraryViewModel,
                                onOpenDetails = { id -> navController.navigate(DriveShelfRoutes.details(id)) },
                                onOpenSettings = { navigateToTab(DriveShelfRoutes.SETTINGS) }
                            )
                        }
                        composable(DriveShelfRoutes.FOLDERS) {
                            FoldersScreen(
                                viewModel = foldersViewModel,
                                onOpenDetails = { id -> navController.navigate(DriveShelfRoutes.details(id)) }
                            )
                        }
                        composable(DriveShelfRoutes.FAVORITES) {
                            FavoritesScreen(
                                viewModel = favoritesViewModel,
                                onOpenDetails = { id -> navController.navigate(DriveShelfRoutes.details(id)) }
                            )
                        }
                        composable(DriveShelfRoutes.DOWNLOADS) {
                            DownloadsScreen(
                                viewModel = downloadsViewModel,
                                onOpenDetails = { id -> navController.navigate(DriveShelfRoutes.details(id)) }
                            )
                        }
                        composable(DriveShelfRoutes.SETTINGS) {
                            SettingsScreen(
                                viewModel = settingsViewModel,
                                foldersViewModel = foldersViewModel,
                                updateViewModel = updateViewModel
                            )
                        }
                        composable(
                            route = DriveShelfRoutes.DETAILS_PATTERN,
                            arguments = listOf(navArgument("driveFileId") { type = NavType.StringType })
                        ) { entry ->
                            val rawId = entry.arguments?.getString("driveFileId").orEmpty()
                            val decodedId = Uri.decode(rawId)
                            val detailFactory = DriveShelfViewModelFactory(
                                appContext = appContext,
                                container = container,
                                detailDriveFileId = decodedId
                            )
                            val detailsViewModel: DetailsViewModel = viewModel(
                                key = "details_$decodedId",
                                factory = detailFactory
                            )
                            DetailsScreen(
                                viewModel = detailsViewModel,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }

            // Modal 2 (Post-Update "What's New" — prioritized immediately after installing an update)
            if (updateState.whatsNewModal != null) {
                WhatsNewDialog(
                    metadata = updateState.whatsNewModal,
                    onContinue = updateViewModel::dismissWhatsNewModal
                )
            } else if (updateState.availableUpdate != null) {
                // Modal 1 (Pre-Update "Nova atualização disponível")
                UpdateAvailableDialog(
                    state = updateState,
                    onStartDownload = updateViewModel::startDownload,
                    onCancelDownload = updateViewModel::cancelDownload,
                    onDismissLater = updateViewModel::dismissUpdateModal,
                    onIgnoreVersion = updateViewModel::ignoreAvailableVersion,
                    canInstallPackages = updateViewModel::canRequestPackageInstalls,
                    onRefreshPermission = updateViewModel::refreshInstallPermissionState,
                    buildUnknownSourcesIntent = updateViewModel::buildUnknownSourcesIntent,
                    buildInstallApkIntent = updateViewModel::buildInstallApkIntent
                )
            }
        }
        }
    }
}
