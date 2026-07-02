package com.reverse.app.navigation

sealed class Screen(val route: String, val title: String) {
    data object InstalledApps : Screen("installed_apps", "Installed Apps")
    data object ApkAnalyzer : Screen("apk_analyzer", "APK Analyzer")
    data object AppDetail : Screen("app_detail/{packageName}", "App Detail") {
        fun createRoute(packageName: String) = "app_detail/$packageName"
    }
}

val bottomNavItems = listOf(Screen.InstalledApps, Screen.ApkAnalyzer)
