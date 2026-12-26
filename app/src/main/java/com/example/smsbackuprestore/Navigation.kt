package com.example.smsbackuprestore

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.smsbackuprestore.ui.screens.DashboardScreen
import com.example.smsbackuprestore.ui.screens.SettingsScreen
import com.example.smsbackuprestore.ui.theme.AimUiTheme

@Composable
fun MainNavigation(
    currentTheme: AimUiTheme,
    onThemeChanged: (AimUiTheme) -> Unit
) {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = "dashboard") {
        composable("dashboard") {
            DashboardScreen(
                onNavigateToSettings = { navController.navigate("settings") }
            )
        }
        composable("settings") {
            SettingsScreen(
                currentTheme = currentTheme,
                onThemeChanged = onThemeChanged,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
