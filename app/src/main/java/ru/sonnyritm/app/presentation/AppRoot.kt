package ru.sonnyritm.app.presentation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import ru.sonnyritm.app.core.design.DeepNavy
import ru.sonnyritm.app.core.design.NightBlue
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.presentation.alarm.AlarmScreen
import ru.sonnyritm.app.presentation.analytics.AnalyticsScreen
import ru.sonnyritm.app.presentation.history.HistoryScreen
import ru.sonnyritm.app.presentation.home.HomeScreen
import ru.sonnyritm.app.presentation.home.MorningScreen
import ru.sonnyritm.app.presentation.home.RecommendationsScreen
import ru.sonnyritm.app.presentation.settings.DiagnosticsScreen
import ru.sonnyritm.app.presentation.settings.SettingsScreen
import ru.sonnyritm.app.presentation.sleep.PermissionsScreen
import ru.sonnyritm.app.presentation.sleep.SleepScreen
import ru.sonnyritm.app.presentation.sleep.WelcomeScreen

object Routes {
    const val WELCOME = "welcome"
    const val PERMISSIONS = "permissions"
    const val HOME = "home"
    const val SLEEP = "sleep"
    const val ALARM = "alarm"
    const val ANALYTICS = "analytics"
    const val HISTORY = "history"
    const val MORNING = "morning"
    const val RECOMMENDATIONS = "recommendations"
    const val SETTINGS = "settings"
    const val DIAGNOSTICS = "diagnostics"
}

private data class BottomItem(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@Composable
fun AppRoot(viewModel: MainViewModel, state: AppUiState) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: Routes.WELCOME
    val bottomItems = listOf(
        BottomItem(Routes.HOME, "Главная", Icons.Rounded.Home),
        BottomItem(Routes.SLEEP, "Сон", Icons.Rounded.Bedtime),
        BottomItem(Routes.ALARM, "Будильник", Icons.Rounded.Alarm),
        BottomItem(Routes.ANALYTICS, "Статистика", Icons.Rounded.Insights),
        BottomItem(Routes.SETTINGS, "Профиль", Icons.Rounded.Person),
    )
    val showBottom = bottomItems.any { it.route == route }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }
    LaunchedEffect(Unit) {
        if (state.settings.onboardingComplete) {
            nav.navigate(Routes.HOME) {
                popUpTo(Routes.WELCOME) { inclusive = true }
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = DeepNavy,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (showBottom) {
                NavigationBar(
                    containerColor = NightBlue.copy(alpha = 0.98f),
                    tonalElevation = 0.dp,
                ) {
                    bottomItems.forEach { item ->
                        NavigationBarItem(
                            selected = route == item.route,
                            onClick = {
                                nav.navigate(item.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label, style = MaterialTheme.typography.labelMedium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = DeepNavy,
                                selectedTextColor = Violet,
                                indicatorColor = Violet,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Routes.WELCOME,
            modifier = Modifier.padding(padding),
        ) {
            composable(Routes.WELCOME) {
                WelcomeScreen(
                    onStart = {
                        viewModel.completeOnboarding()
                        nav.navigate(Routes.PERMISSIONS) {
                            popUpTo(Routes.WELCOME) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.PERMISSIONS) {
                PermissionsScreen(
                    state = state,
                    onBack = { nav.popBackStack() },
                    onRefresh = viewModel::refreshPermissions,
                    onContinue = {
                        nav.navigate(Routes.HOME) {
                            popUpTo(Routes.PERMISSIONS) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.HOME) {
                HomeScreen(
                    state = state,
                    onOpenMorning = { nav.navigate(Routes.MORNING) },
                    onOpenSleep = { nav.navigate(Routes.SLEEP) },
                    onOpenAlarm = { nav.navigate(Routes.ALARM) },
                    onOpenRecommendations = { nav.navigate(Routes.RECOMMENDATIONS) },
                    onRefresh = { viewModel.refreshPermissions(); viewModel.detectNow() },
                )
            }
            composable(Routes.SLEEP) {
                SleepScreen(
                    state = state,
                    onRefreshPermissions = viewModel::refreshPermissions,
                    onStartManual = viewModel::startManualSleep,
                    onFinishManual = viewModel::finishManualSleep,
                    onDetect = viewModel::detectNow,
                    onEditNight = viewModel::editNight,
                    onHistory = { nav.navigate(Routes.HISTORY) },
                    onPermissions = { nav.navigate(Routes.PERMISSIONS) },
                    onSaveSleepPlan = viewModel::saveSleepPlan,
                    onSaveDaySleepPlan = viewModel::setDaySleepPlan,
                )
            }
            composable(Routes.ALARM) {
                AlarmScreen(state, viewModel::saveAlarm, viewModel::deleteAlarm, viewModel::toggleAlarm)
            }
            composable(Routes.ANALYTICS) {
                AnalyticsScreen(state, onHistory = { nav.navigate(Routes.HISTORY) })
            }
            composable(Routes.HISTORY) {
                HistoryScreen(state, onBack = { nav.popBackStack() }, onDelete = viewModel::deleteNight)
            }
            composable(Routes.MORNING) {
                MorningScreen(state, onBack = { nav.popBackStack() }, onSaveWellbeing = viewModel::saveWellbeing, onSavePlan = viewModel::setMorningPlan)
            }
            composable(Routes.RECOMMENDATIONS) {
                RecommendationsScreen(state.recommendations, onBack = { nav.popBackStack() })
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    state = state,
                    viewModel = viewModel,
                    onPermissions = { nav.navigate(Routes.PERMISSIONS) },
                    onHistory = { nav.navigate(Routes.HISTORY) },
                    onRecommendations = { nav.navigate(Routes.RECOMMENDATIONS) },
                    onDiagnostics = { nav.navigate(Routes.DIAGNOSTICS) },
                )
            }
            composable(Routes.DIAGNOSTICS) {
                DiagnosticsScreen(
                    state = state,
                    onBack = { nav.popBackStack() },
                    onRefresh = {
                        viewModel.refreshPermissions()
                        viewModel.refreshHealth()
                    },
                )
            }
        }
    }
}
