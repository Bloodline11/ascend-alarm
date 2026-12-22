package com.shadow.ascend.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shadow.ascend.ui.alarm.AlarmDetailRoute
import com.shadow.ascend.ui.alarm.MissionAddRoute
import com.shadow.ascend.ui.alarm.MissionConfigRoute
import com.shadow.ascend.ui.components.AscendIcons
import com.shadow.ascend.ui.components.AscendSheet
import com.shadow.ascend.ui.components.Hairline
import com.shadow.ascend.ui.components.PrimaryButton
import com.shadow.ascend.ui.components.TextAction
import com.shadow.ascend.ui.components.appViewModel
import com.shadow.ascend.ui.components.formatClock
import com.shadow.ascend.ui.onboarding.OnboardingScreen
import com.shadow.ascend.ui.plan.PlanSetupRoute
import com.shadow.ascend.ui.plan.PlanTabRoute
import com.shadow.ascend.ui.plan.SkipOnceSheet
import com.shadow.ascend.ui.reliability.ReliabilityRoute
import com.shadow.ascend.ui.alarm.RegisterCodeRoute
import com.shadow.ascend.ui.settings.SettingsRoute
import com.shadow.ascend.ui.stats.StatsRoute
import com.shadow.ascend.ui.theme.AscendColors
import com.shadow.ascend.ui.theme.AscendMotion
import com.shadow.ascend.ui.theme.AscendShape
import com.shadow.ascend.ui.theme.AscendType
import com.shadow.ascend.ui.theme.LocalUse24h
import com.shadow.ascend.ui.today.HomeViewModel
import com.shadow.ascend.ui.today.TodayActions
import com.shadow.ascend.ui.today.TodayModel
import com.shadow.ascend.ui.today.TodayScreen
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Shows a short message in the app snackbar (surface4). */
val LocalSnackbar = staticCompositionLocalOf<(String) -> Unit> { {} }

object Routes {
    const val ONBOARDING = "onboarding"
    const val SETUP = "setup"
    const val PERMISSIONS = "permissions"
    const val MAIN = "main"
    const val PLAN_EDIT = "plan/edit"
    const val ALARM = "alarm"
    const val MISSION_ADD = "mission/add"
    const val MISSION = "mission/{index}"
    const val RELIABILITY = "reliability"
    const val SETTINGS = "settings"
    const val REGISTER_CODE = "register_code"

    fun mission(index: Int) = "mission/$index"
}

enum class Tab(val label: String, val icon: ImageVector) {
    TODAY("Today", AscendIcons.Today),
    PLAN("Plan", AscendIcons.Plan),
    STATS("Stats", AscendIcons.Stats),
}

@Composable
fun AscendNavHost(startOnboarding: Boolean) {
    val nav = rememberNavController()
    val snackbarState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showSnackbar: (String) -> Unit = { msg -> scope.launch { snackbarState.showSnackbar(msg) } }
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    CompositionLocalProvider(LocalSnackbar provides showSnackbar) {
        Box(Modifier.fillMaxSize().background(AscendColors.surface0)) {
            NavHost(
                navController = nav,
                startDestination = if (startOnboarding) Routes.ONBOARDING else Routes.MAIN,
                enterTransition = { fadeIn(AscendMotion.standard()) + slideInHorizontally(AscendMotion.standard()) { (it * 0.066f).toInt() } },
                exitTransition = { fadeOut(tween(AscendMotion.STANDARD)) },
                popEnterTransition = { fadeIn(AscendMotion.standard()) },
                popExitTransition = { fadeOut(AscendMotion.standard()) + slideOutHorizontally(AscendMotion.standard()) { (it * 0.066f).toInt() } },
            ) {
                composable(Routes.ONBOARDING) {
                    OnboardingScreen(onFinish = { nav.navigate(Routes.SETUP) })
                }
                composable(Routes.SETUP) {
                    PlanSetupRoute(
                        onBack = { nav.popBackStack() },
                        onSaved = { nav.navigate(Routes.PERMISSIONS) { popUpTo(Routes.ONBOARDING) { inclusive = true } } },
                        onOpenAlarm = { nav.navigate(Routes.ALARM) },
                        onboarding = true,
                    )
                }
                composable(Routes.PERMISSIONS) {
                    var offer by rememberSaveable { mutableStateOf(false) }
                    ReliabilityRoute(onBack = null, onboarding = true, onNext = { offer = true }, onRegisterCode = { nav.navigate(Routes.REGISTER_CODE) })
                    if (offer) TestOfferSheet(onDone = { nav.navigate(Routes.MAIN) { popUpTo(Routes.PERMISSIONS) { inclusive = true } } })
                }
                composable(Routes.MAIN) {
                    MainTabs(tab, { tab = it }, nav)
                }
                composable(Routes.PLAN_EDIT) {
                    PlanSetupRoute(onBack = { nav.popBackStack() }, onSaved = { nav.popBackStack() }, onOpenAlarm = { nav.navigate(Routes.ALARM) })
                }
                composable(Routes.ALARM) {
                    AlarmDetailRoute(onBack = { nav.popBackStack() }, openMission = { nav.navigate(Routes.mission(it)) }, addMission = { nav.navigate(Routes.MISSION_ADD) })
                }
                composable(Routes.MISSION_ADD) {
                    MissionAddRoute(onBack = { nav.popBackStack() }, onAdded = { i ->
                        nav.navigate(Routes.mission(i)) { popUpTo(Routes.MISSION_ADD) { inclusive = true } }
                    })
                }
                composable(Routes.MISSION, arguments = listOf(navArgument("index") { type = NavType.IntType })) { entry ->
                    MissionConfigRoute(index = entry.arguments?.getInt("index") ?: 0, onBack = { nav.popBackStack() })
                }
                composable(Routes.RELIABILITY) { ReliabilityRoute(onBack = { nav.popBackStack() }, onRegisterCode = { nav.navigate(Routes.REGISTER_CODE) }) }
                composable(Routes.REGISTER_CODE) { RegisterCodeRoute(onBack = { nav.popBackStack() }) }
                composable(Routes.SETTINGS) {
                    SettingsRoute(
                        onBack = { nav.popBackStack() },
                        openAlarm = { nav.navigate(Routes.ALARM) },
                        openPlan = { nav.navigate(Routes.PLAN_EDIT) },
                        openReliability = { nav.navigate(Routes.RELIABILITY) },
                        onReset = { nav.navigate(Routes.ONBOARDING) { popUpTo(Routes.MAIN) { inclusive = true } } },
                    )
                }
            }
            SnackbarHost(
                snackbarState,
                modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 80.dp, start = 16.dp, end = 16.dp),
            ) { data ->
                Snackbar(data, containerColor = AscendColors.surface4, contentColor = AscendColors.textPrimary, shape = AscendShape.rS)
            }
        }
    }
}

@Composable
private fun TestOfferSheet(onDone: () -> Unit) {
    val vm = appViewModel { HomeViewModel(it) }
    AscendSheet(onDismiss = onDone, title = "Try a test alarm now?") {
        Text("Takes 2 minutes. Lock your phone and wait.", style = AscendType.body, color = AscendColors.textSecondary)
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Test now", {
            vm.testAlarm()
            onDone()
        })
        TextAction("Later", onDone, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun MainTabs(tab: Tab, onTab: (Tab) -> Unit, nav: NavHostController) {
    Column(Modifier.fillMaxSize()) {
        Crossfade(targetState = tab, animationSpec = tween(AscendMotion.STANDARD), modifier = Modifier.weight(1f), label = "tabs") { t ->
            when (t) {
                Tab.TODAY -> TodayRoute(nav, onTab)
                Tab.PLAN -> PlanTabRoute(onEdit = { nav.navigate(Routes.PLAN_EDIT) })
                Tab.STATS -> StatsRoute()
            }
        }
        BottomBar(tab, onTab)
    }
}

@Composable
fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(AscendColors.surface0)) {
        Hairline()
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).windowInsetsPadding(WindowInsets.navigationBars)) {
            Tab.entries.forEach { t ->
                val active = t == selected
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 64.dp)
                        .selectable(selected = active, role = Role.Tab) { onSelect(t) }
                        .padding(top = 10.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(t.icon, contentDescription = null, tint = if (active) AscendColors.textPrimary else AscendColors.textTertiary, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.width(16.dp).height(4.dp).clip(AscendShape.full).background(if (active) AscendColors.accent else AscendColors.surface0))
                    Spacer(Modifier.height(3.dp))
                    Text(t.label, style = AscendType.label, color = if (active) AscendColors.textPrimary else AscendColors.textTertiary)
                }
            }
        }
    }
}

@Composable
private fun TodayRoute(nav: NavHostController, onTab: (Tab) -> Unit) {
    val vm = appViewModel { HomeViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val use24h = LocalUse24h.current
    val snackbar = LocalSnackbar.current
    var skip by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        vm.refreshIssues()
        onPauseOrDispose { }
    }
    val zone = ZoneId.systemDefault()
    val state = remember(ui, use24h) {
        TodayModel.build(ui.settings, ui.progress, ui.armed, ui.records, ZonedDateTime.ofInstant(Instant.ofEpochMilli(ui.nowMs), zone), ui.issues, use24h, ui.sleep)
    }
    TodayScreen(
        state = state,
        actions = TodayActions(
            openAlarm = { nav.navigate(Routes.ALARM) },
            openReliability = { nav.navigate(Routes.RELIABILITY) },
            openSettings = { nav.navigate(Routes.SETTINGS) },
            openPlan = { onTab(Tab.PLAN) },
            createPlan = { nav.navigate(Routes.SETUP) },
            skipOnce = { skip = true },
            testAlarm = {
                val at = vm.testAlarm()
                val t = Instant.ofEpochMilli(at).atZone(zone).toLocalTime()
                snackbar("Test alarm at ${formatClock(t, use24h)}. Lock your phone.")
            },
            speedUp = vm::acceptSpeedUp,
            slowDown = vm::acceptSlowDown,
            lightsOut = vm::lightsOut,
            light = com.shadow.ascend.ui.components.LightActions(
                start = { vm.lightAction { d, now -> d.start(now) } },
                pause = { vm.lightAction { d, now -> d.pause(now) } },
                done = { vm.lightAction { d, now -> d.done(now) } },
            ),
        ),
    )
    if (skip) SkipOnceSheet(onDismiss = { skip = false })
}
