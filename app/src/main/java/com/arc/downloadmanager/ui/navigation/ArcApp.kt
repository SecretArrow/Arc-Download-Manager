package com.arc.downloadmanager.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.arc.downloadmanager.R
import com.arc.downloadmanager.data.settings.SettingsRepository
import com.arc.downloadmanager.ui.browser.BrowserScreen
import com.arc.downloadmanager.ui.downloads.DownloadDetailScreen
import com.arc.downloadmanager.ui.files.FilesScreen
import com.arc.downloadmanager.ui.home.HomeScreen
import com.arc.downloadmanager.ui.settings.SettingsScreen
import com.arc.downloadmanager.ui.stats.StatsScreen
import com.arc.downloadmanager.ui.vault.VaultScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

object Routes {
    const val HOME = "home"
    const val BROWSER = "browser"
    const val FILES = "files"
    const val VAULT = "vault"
    const val SETTINGS = "settings"
    const val DOWNLOAD_DETAIL = "download/{id}"
    const val STATS = "stats"

    fun downloadDetail(id: String) = "download/$id"
}

private data class Destination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    val unselectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
)

/** Exposes the "Animations" preference so navigation can skip transitions when off. */
@HiltViewModel
class ArcAppViewModel
    @Inject
    constructor(settingsRepository: SettingsRepository) : ViewModel() {
        val animations: StateFlow<Boolean> =
            settingsRepository.settings
                .map { it.animations }
                .stateIn(viewModelScope, SharingStarted.Eagerly, true)
    }

@Composable
fun ArcApp(viewModel: ArcAppViewModel = hiltViewModel()) {
    val navController = rememberNavController()
    val animations by viewModel.animations.collectAsStateWithLifecycle()
    val destinations =
        listOf(
            Destination(Routes.HOME, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
            Destination(Routes.BROWSER, R.string.nav_browser, Icons.Filled.Public, Icons.Outlined.Public),
            Destination(Routes.FILES, R.string.nav_files, Icons.Filled.Description, Icons.Outlined.Description),
            Destination(Routes.VAULT, R.string.nav_vault, Icons.Filled.Lock, Icons.Outlined.Lock),
            Destination(Routes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
        )
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBars = currentRoute in destinations.map { it.route }
    val compact = LocalConfiguration.current.screenWidthDp < 600

    val bottomBar: @Composable () -> Unit = {
        if (showBars) {
            NavigationBar {
                destinations.forEach { dest ->
                    val selected = currentRoute == dest.route
                    val label = stringResource(dest.labelRes)
                    NavigationBarItem(
                        selected = selected,
                        onClick = { navigateTo(navController, dest.route) },
                        icon = {
                            Icon(
                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                contentDescription = label,
                            )
                        },
                        label = { Text(label) },
                        modifier = Modifier.semantics { contentDescription = label },
                    )
                }
            }
        }
    }
    val rail: @Composable () -> Unit = {
        if (showBars) {
            NavigationRail {
                destinations.forEach { dest ->
                    val selected = currentRoute == dest.route
                    NavigationRailItem(
                        selected = selected,
                        onClick = { navigateTo(navController, dest.route) },
                        icon = {
                            Icon(
                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                contentDescription = stringResource(dest.labelRes),
                            )
                        },
                        label = { Text(stringResource(dest.labelRes)) },
                    )
                }
            }
        }
    }

    if (compact) {
        // WindowInsets(0): the NavigationBar applies the navigation-bar inset itself and each
        // screen's Scaffold/TopAppBar applies the status-bar inset, so system insets are
        // consumed exactly once (no double padding, no content under system bars).
        Scaffold(bottomBar = bottomBar, contentWindowInsets = WindowInsets(0.dp)) { padding ->
            ArcNavHost(navController, Modifier.padding(padding), animations)
        }
    } else {
        Scaffold(contentWindowInsets = WindowInsets(0.dp)) { padding ->
            // navigationBarsPadding: with the side rail there is no bottom NavigationBar, so
            // content (lists, FAB, browser controls) must clear the system navigation bar;
            // screens applying their own navigationBarsPadding see consumed insets (no double pad).
            Row(
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
            ) {
                rail()
                ArcNavHost(navController, Modifier.padding(padding), animations)
            }
        }
    }
}

private fun navigateTo(
    navController: NavHostController,
    route: String,
) {
    navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun ArcNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    animations: Boolean = true,
) {
    Box(modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            // Soft cross-fade with a subtle vertical drift — modern app-tab feel, no jarring
            // jumps. The "Animations" setting swaps these for instant cuts (reduced motion).
            enterTransition = {
                if (animations) fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 24 } else EnterTransition.None
            },
            exitTransition = { if (animations) fadeOut(tween(150)) else ExitTransition.None },
            popEnterTransition = { if (animations) fadeIn(tween(220)) else EnterTransition.None },
            popExitTransition = {
                if (animations) fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 24 } else ExitTransition.None
            },
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    onOpenDetail = { id -> navController.navigate(Routes.downloadDetail(id)) },
                    onOpenBrowser = { navigateTo(navController, Routes.BROWSER) },
                    onOpenFiles = { navigateTo(navController, Routes.FILES) },
                    onOpenStats = { navController.navigate(Routes.STATS) },
                )
            }
            composable(Routes.BROWSER) {
                BrowserScreen()
            }
            composable(Routes.FILES) {
                FilesScreen(onOpenVault = { navigateTo(navController, Routes.VAULT) })
            }
            composable(Routes.VAULT) {
                VaultScreen()
            }
            composable(Routes.SETTINGS) {
                SettingsScreen()
            }
            composable(Routes.DOWNLOAD_DETAIL) { entry ->
                val id = entry.arguments?.getString("id") ?: return@composable
                DownloadDetailScreen(
                    downloadId = id,
                    onBack = { navController.popBackStack() },
                    onOpenVault = { navigateTo(navController, Routes.VAULT) },
                )
            }
            composable(Routes.STATS) {
                StatsScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}
