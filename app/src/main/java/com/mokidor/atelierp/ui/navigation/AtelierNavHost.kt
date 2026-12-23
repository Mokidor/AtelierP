package com.mokidor.atelierp.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mokidor.atelierp.ui.discover.DiscoverScreen
import com.mokidor.atelierp.ui.discover.DiscoverViewModel
import com.mokidor.atelierp.ui.library.LibraryScreen
import com.mokidor.atelierp.ui.library.LibraryViewModel
import com.mokidor.atelierp.ui.library.LightboxScreen
import com.mokidor.atelierp.ui.library.PromptDetailScreen
import com.mokidor.atelierp.ui.library.PromptEditorScreen
import com.mokidor.atelierp.ui.settings.SettingsScreen
import com.mokidor.atelierp.ui.settings.SettingsViewModel
import com.mokidor.atelierp.ui.studio.StudioScreen
import com.mokidor.atelierp.ui.studio.StudioViewModel
import com.mokidor.atelierp.ui.theme.ThemeMode
import com.mokidor.atelierp.ui.update.AppUpdateDialogHost
import com.mokidor.atelierp.ui.update.AppUpdateSettingsSection
import com.mokidor.atelierp.ui.update.AppUpdateViewModel

object AtelierRoutes {
    const val LIBRARY = "library"
    const val STUDIO = "studio"
    const val DISCOVER = "discover"
    const val SETTINGS = "settings"

    const val ARG_PROMPT_ID = "promptId"
    const val ARG_INITIAL_INDEX = "initialIndex"

    const val PROMPT_DETAIL_PATTERN = "prompt_detail/{$ARG_PROMPT_ID}"
    const val PROMPT_EDITOR_PATTERN = "prompt_editor?$ARG_PROMPT_ID={$ARG_PROMPT_ID}"
    const val LIGHTBOX_PATTERN = "lightbox/{$ARG_PROMPT_ID}/{$ARG_INITIAL_INDEX}"

    fun promptDetail(promptId: String): String =
        "prompt_detail/${Uri.encode(promptId)}"

    fun promptEditor(promptId: String? = null): String =
        if (promptId.isNullOrBlank()) {
            "prompt_editor"
        } else {
            "prompt_editor?$ARG_PROMPT_ID=${Uri.encode(promptId)}"
        }

    fun lightbox(promptId: String, initialIndex: Int = 0): String =
        "lightbox/${Uri.encode(promptId)}/${initialIndex.coerceAtLeast(0)}"
}

private data class TopLevelTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val TOP_LEVEL_TABS = listOf(
    TopLevelTab(
        route = AtelierRoutes.LIBRARY,
        label = "图库",
        selectedIcon = Icons.Rounded.PhotoLibrary,
        unselectedIcon = Icons.Outlined.PhotoLibrary,
    ),
    TopLevelTab(
        route = AtelierRoutes.STUDIO,
        label = "生图",
        selectedIcon = Icons.Rounded.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
    ),
    TopLevelTab(
        route = AtelierRoutes.DISCOVER,
        label = "发现",
        selectedIcon = Icons.Rounded.Explore,
        unselectedIcon = Icons.Outlined.Explore,
    ),
    TopLevelTab(
        route = AtelierRoutes.SETTINGS,
        label = "设置",
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
    ),
)

private val TOP_LEVEL_ROUTES = TOP_LEVEL_TABS.map { it.route }.toSet()

@Composable
fun AtelierNavHost(
    libraryViewModel: LibraryViewModel,
    studioViewModel: StudioViewModel,
    discoverViewModel: DiscoverViewModel,
    settingsViewModel: SettingsViewModel,
    appUpdateViewModel: AppUpdateViewModel,
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    globalPrivacyBlur: Boolean,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    pendingNotificationPromptId: String?,
    onPendingNotificationPromptConsumed: () -> Unit,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val currentRoute = currentDestination?.route
    val showBottomBar = currentRoute in TOP_LEVEL_ROUTES

    LaunchedEffect(Unit) {
        appUpdateViewModel.checkOnStartupIfEligible()
    }

    LaunchedEffect(pendingNotificationPromptId) {
        val targetId = pendingNotificationPromptId?.trim().orEmpty()
        if (targetId.isNotEmpty()) {
            navController.navigate(AtelierRoutes.promptDetail(targetId)) {
                launchSingleTop = true
            }
            onPendingNotificationPromptConsumed()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    TOP_LEVEL_TABS.forEach { tab ->
                        val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    navigateToTopLevelTab(navController, tab.route)
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label,
                                )
                            },
                            label = { Text(tab.label) },
                            alwaysShowLabel = true,
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AtelierRoutes.LIBRARY,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            composable(AtelierRoutes.LIBRARY) {
                LibraryScreen(
                    viewModel = libraryViewModel,
                    privacyBlurEnabled = globalPrivacyBlur,
                    onPromptClick = { promptId ->
                        navController.navigate(AtelierRoutes.promptDetail(promptId)) {
                            launchSingleTop = true
                        }
                    },
                    onCreatePrompt = {
                        navController.navigate(AtelierRoutes.promptEditor(null)) {
                            launchSingleTop = true
                        }
                    },
                    onQuickGenerate = { promptId ->
                        studioViewModel.prefillFromPrompt(promptId, null)
                        navigateToStudioForGeneration(navController)
                    },
                )
            }

            composable(AtelierRoutes.STUDIO) {
                StudioScreen(
                    viewModel = studioViewModel,
                    onOpenServerSettings = {
                        navigateToTopLevelTab(navController, AtelierRoutes.SETTINGS)
                    },
                    onOpenPrompt = { promptId ->
                        navController.navigate(AtelierRoutes.promptDetail(promptId)) {
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(AtelierRoutes.DISCOVER) {
                DiscoverScreen(
                    viewModel = discoverViewModel,
                    onOpenSettings = {
                        navigateToTopLevelTab(navController, AtelierRoutes.SETTINGS)
                    },
                    onOpenPromptDetail = { promptId ->
                        navController.navigate(AtelierRoutes.promptDetail(promptId)) {
                            launchSingleTop = true
                        }
                    },
                    onCollectAndGenerate = { promptId ->
                        studioViewModel.prefillFromPrompt(promptId, null)
                        navigateToStudioForGeneration(navController)
                    },
                )
            }

            composable(AtelierRoutes.SETTINGS) {
                SettingsScreen(
                    viewModel = settingsViewModel,
                    themeMode = themeMode,
                    dynamicColor = dynamicColor,
                    onThemeModeChange = onThemeModeChange,
                    onDynamicColorChange = onDynamicColorChange,
                    updateSectionSlot = {
                        AppUpdateSettingsSection(viewModel = appUpdateViewModel)
                    },
                )
            }

            composable(
                route = AtelierRoutes.PROMPT_DETAIL_PATTERN,
                arguments = listOf(
                    navArgument(AtelierRoutes.ARG_PROMPT_ID) {
                        type = NavType.StringType
                    },
                ),
            ) { entry ->
                val promptId = entry.arguments?.getString(AtelierRoutes.ARG_PROMPT_ID).orEmpty()
                PromptDetailScreen(
                    promptId = promptId,
                    viewModel = libraryViewModel,
                    privacyBlurEnabled = globalPrivacyBlur,
                    onNavigateBack = { navController.popBackStack() },
                    onEditPrompt = { id ->
                        navController.navigate(AtelierRoutes.promptEditor(id)) {
                            launchSingleTop = true
                        }
                    },
                    onGenerateTxt2Img = { id ->
                        studioViewModel.prefillFromPrompt(id, null)
                        navigateToStudioForGeneration(navController)
                    },
                    onOpenLightbox = { id, initialIndex ->
                        navController.navigate(AtelierRoutes.lightbox(id, initialIndex)) {
                            launchSingleTop = true
                        }
                    },
                    onClonedPrompt = { newPromptId ->
                        navController.navigate(AtelierRoutes.promptDetail(newPromptId)) {
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(
                route = AtelierRoutes.PROMPT_EDITOR_PATTERN,
                arguments = listOf(
                    navArgument(AtelierRoutes.ARG_PROMPT_ID) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val promptId = entry.arguments?.getString(AtelierRoutes.ARG_PROMPT_ID)
                PromptEditorScreen(
                    promptId = promptId,
                    viewModel = libraryViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onSaved = { savedPromptId ->
                        navController.navigate(AtelierRoutes.promptDetail(savedPromptId)) {
                            popUpTo(AtelierRoutes.LIBRARY) {
                                inclusive = false
                            }
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(
                route = AtelierRoutes.LIGHTBOX_PATTERN,
                arguments = listOf(
                    navArgument(AtelierRoutes.ARG_PROMPT_ID) {
                        type = NavType.StringType
                    },
                    navArgument(AtelierRoutes.ARG_INITIAL_INDEX) {
                        type = NavType.IntType
                        defaultValue = 0
                    },
                ),
            ) { entry ->
                val promptId = entry.arguments?.getString(AtelierRoutes.ARG_PROMPT_ID).orEmpty()
                val initialIndex = entry.arguments?.getInt(AtelierRoutes.ARG_INITIAL_INDEX) ?: 0
                LightboxScreen(
                    promptId = promptId,
                    initialIndex = initialIndex,
                    viewModel = libraryViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onImg2Img = { id, localImagePath ->
                        studioViewModel.prefillFromPrompt(id, localImagePath)
                        navigateToStudioForGeneration(navController)
                    },
                )
            }
        }
    }

    AppUpdateDialogHost(viewModel = appUpdateViewModel)
}

private fun navigateToStudioForGeneration(navController: NavHostController) {
    navController.navigate(AtelierRoutes.STUDIO) {
        popUpTo(navController.graph.findStartDestination().id) {
            saveState = false
        }
        launchSingleTop = true
        restoreState = false
    }
}

private fun navigateToTopLevelTab(navController: NavHostController, route: String) {
    navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}
