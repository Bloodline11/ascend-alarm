package com.shadow.ascend.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.shadow.ascend.ui.history.HistoryScreen
import com.shadow.ascend.ui.home.HomeScreen
import com.shadow.ascend.ui.home.OverrideScreen
import com.shadow.ascend.ui.home.WelcomeScreen
import com.shadow.ascend.ui.missions.MissionPreviewScreen
import com.shadow.ascend.ui.missions.MissionsScreen
import com.shadow.ascend.ui.plan.PlanScreen
import com.shadow.ascend.ui.reliability.ReliabilityScreen
import com.shadow.ascend.ui.settings.AlarmSettingsScreen

object Routes {
    const val WELCOME = "welcome"
    const val HOME = "home"
    const val PLAN = "plan"
    const val ALARM = "alarm"
    const val MISSIONS = "missions"
    const val MISSION_PREVIEW = "missions/preview"
    const val RELIABILITY = "reliability"
    const val HISTORY = "history"
    const val OVERRIDE = "override"
}

@Composable
fun AscendNavHost(startOnboarding: Boolean) {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(navController = nav, startDestination = if (startOnboarding) Routes.WELCOME else Routes.HOME) {
        composable(Routes.WELCOME) {
            WelcomeScreen(onStart = { nav.navigate(Routes.PLAN) })
        }
        composable(Routes.HOME) {
            HomeScreen(onNavigate = { route -> nav.navigate(route) })
        }
        composable(Routes.PLAN) {
            PlanScreen(
                onBack = back,
                onSaved = { firstTime ->
                    if (firstTime) {
                        nav.navigate(Routes.HOME) { popUpTo(Routes.WELCOME) { inclusive = true } }
                        nav.navigate(Routes.RELIABILITY)
                    } else {
                        nav.popBackStack()
                    }
                },
            )
        }
        composable(Routes.ALARM) { AlarmSettingsScreen(onBack = back) }
        composable(Routes.MISSIONS) { MissionsScreen(onBack = back, onPreview = { nav.navigate(Routes.MISSION_PREVIEW) }) }
        composable(Routes.MISSION_PREVIEW) { MissionPreviewScreen(onBack = back) }
        composable(Routes.RELIABILITY) { ReliabilityScreen(onBack = back) }
        composable(Routes.HISTORY) { HistoryScreen(onBack = back) }
        composable(Routes.OVERRIDE) { OverrideScreen(onBack = back) }
    }
}
