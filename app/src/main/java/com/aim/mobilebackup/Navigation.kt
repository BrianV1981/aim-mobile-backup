package com.aim.mobilebackup

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.aim.mobilebackup.ui.screens.DashboardScreen
import com.aim.mobilebackup.ui.screens.RestoreScreen
import com.aim.mobilebackup.ui.screens.SettingsScreen
import com.aim.mobilebackup.ui.screens.SyncHistoryScreen
import com.aim.mobilebackup.ui.screens.UserGuideScreen
import com.aim.mobilebackup.ui.theme.AimUiTheme

@Composable
fun MainNavigation(
    currentTheme: AimUiTheme,
    onThemeChanged: (AimUiTheme) -> Unit
) {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = "dashboard") {
        composable("dashboard") {
            DashboardScreen(
                onNavigateToSettings = { navController.navigate("settings") },
                onNavigateToHistory = { navController.navigate("history") },
                onNavigateToRestore = { navController.navigate("restore") }
            )
        }
        composable("settings") {
            SettingsScreen(
                currentTheme = currentTheme,
                onThemeChanged = onThemeChanged,
                onNavigateBack = { navController.popBackStack() },
                onNavigateToHistory = { navController.navigate("history") },
                onNavigateToGuide = { navController.navigate("guide") },
                onNavigateToRestore = { navController.navigate("restore") }
            )
        }
        composable("restore") {
            RestoreScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable("history") {
            SyncHistoryScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable("guide") {
            UserGuideScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
