package com.example.ui.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.example.data.local.AppSettingsEntity
import com.example.ui.MainViewModel
import com.example.ui.components.LocalFloatingNavBarHeight
import com.example.ui.components.MawaqeetFloatingBottomBar
import com.example.ui.components.MawaqeetScreenBackground
import com.example.ui.components.MawaqeetTopBar
import com.example.ui.screens.home.HomeAndNavRegistry
import com.example.ui.screens.settings.SettingsDestination
import com.example.ui.theme.LocalMawaqeetTokens

internal const val HOME_ROUTE = "home"

internal val PRIMARY_TAB_ROOTS = setOf(
    "home",
    "prayer_hub",
    "adhkar_hub",
    "appointments_hub",
    "tasks",
    "calendar",
    "notes",
    "sakinah",
    "settings",
    "tasbeeh"
)

/** Switch top-level tabs without growing the active stack on every tap. */
internal fun NavController.navigatePrimaryTab(target: String) {
    if (target !in PRIMARY_TAB_ROOTS) return
    val currentRoute = currentDestination?.route
    val normalizedCurrentRoute = currentRoute?.substringBefore("?")
    val isAlreadyOnTarget = normalizedCurrentRoute == target ||
        (target == "settings" && currentRoute?.startsWith("settings?") == true)
    if (isAlreadyOnTarget) {
        if (target == "settings" && currentRoute != "settings") {
            // Reset contextual settings back to main Settings hub when user explicitly taps Settings tab
            navigate("settings") {
                popUpTo(graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = false
            }
        }
        return
    }
    // Tapping the root of the currently open subsection takes the user back to it.
    if (target != HOME_ROUTE && runCatching { getBackStackEntry(target) }.isSuccess) {
        if (popBackStack(target, inclusive = false)) return
    }
    navigate(target) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        // Home is the permanent start entry; do not restore a detached child stack
        // accidentally associated with it by the flat navigation graph.
        restoreState = target != HOME_ROUTE
    }
}

@Composable
internal fun MawaqeetNavigation(
    navController: NavHostController,
    vm: MainViewModel,
    settingsState: State<AppSettingsEntity>,
    pendingDeepLinkRoute: String?,
    onDeepLinkConsumed: () -> Unit
) {
    val bottomNavCsv = settingsState.value.bottomNavCsv
    val backEntry by navController.currentBackStackEntryAsState()
    val rawRoute = backEntry?.destination?.route ?: HOME_ROUTE
    val isSettingsRoute = rawRoute == "settings" || rawRoute.startsWith("settings?")
    // Normalize optional widget deep-link arguments for title, selected tab and chrome state.
    val route = if (isSettingsRoute) "settings" else rawRoute.substringBefore("?")
    val contextualDest = remember(rawRoute) {
        if (isSettingsRoute) null else SettingsDestination.contextualDestinationForRoute(rawRoute)
    }
    val isRootDestination = route in PRIMARY_TAB_ROOTS
    var hideBottomBarForNoteEditor by remember { mutableStateOf(false) }

    LaunchedEffect(pendingDeepLinkRoute) {
        val target = pendingDeepLinkRoute
        if (!target.isNullOrBlank()) {
            runCatching {
                navController.navigate(target) {
                    popUpTo(HOME_ROUTE) { saveState = true }
                    launchSingleTop = true
                    restoreState = target != HOME_ROUTE
                }
            }
            onDeepLinkConsumed()
        }
    }

    val pageTitle = when {
        route == HOME_ROUTE -> "مواقيت"
        route == "prayer_hub" -> "الصلاة"
        route == "obligatory_prayers" -> "الصلوات المكتوبة"
        route == "sunnah_rawatib" -> "السنن الرواتب"
        route == "eclipse_prayer" -> "صلاة الخسوف والكسوف"
        route == "istikhara_prayer" -> "صلاة الاستخارة"
        route == "duha_prayer" -> "صلاة الضحى"
        route == "adhkar_hub" -> "الأذكار"
        route == "mosque_adhkar_hub" -> "أذكار المسجد"
        route.startsWith("adhkar_list/") -> backEntry?.arguments?.getString("title") ?: "الأذكار"
        route == "wadhkuru_allah" -> "واذكروا الله"
        route == "tasbeeh" -> "السبحة"
        route == "calendar" -> "التقويم"
        route == "tasks" -> "المهام"
        route == "notes" -> "الملاحظات"
        route == "sakinah" -> "سكينة"
        route == "settings" -> "الإعدادات"
        route == "trash_hub" -> "سلة المهملات"
        route == "appointments_hub" -> "المواعيد"
        route == "normal_appointments" -> "المواعيد"
        route == "occasions" -> "المناسبات"
        route == "medication" -> "الدواء"
        route == "financial" -> "الالتزامات المالية"
        route == "study" -> "الدراسة"
        route == "travel" -> "السفر والرحلات"
        else -> "مواقيت"
    }

    val bottomNavItems = remember(bottomNavCsv) {
        HomeAndNavRegistry.resolveBottomNav(bottomNavCsv)
    }

    val bgVariant = when (route) {
        "home" -> 0
        "calendar", "settings" -> 1
        else -> 2
    }

    val density = LocalDensity.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var measuredFloatingBarVisualHeight by remember { mutableStateOf(76.dp) }
    val showBottomBar = !(route == "notes" && hideBottomBarForNoteEditor)
    val effectiveBarHeight = if (showBottomBar) measuredFloatingBarVisualHeight else 0.dp

    CompositionLocalProvider(LocalFloatingNavBarHeight provides effectiveBarHeight) {
        MawaqeetScreenBackground(variant = bgVariant) {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    val isDarkCurrent = LocalMawaqeetTokens.current.isDark
                    MawaqeetTopBar(
                        title = pageTitle,
                        subtitle = if (route == "sakinah") "التركيز الهادئ وتنظيم استخدام الهاتف" else null,
                        showBack = !isRootDestination,
                        onBack = { navController.popBackStack() },
                        isDark = isDarkCurrent,
                        onToggleDark = {
                            val nextDark = !isDarkCurrent
                            vm.updateSettings {
                                it.copy(isDarkMode = nextDark, themeMode = if (nextDark) "DARK" else "LIGHT")
                            }
                        },
                        trailingAction = if (contextualDest != null) {
                            {
                                IconButton(
                                    onClick = {
                                        navController.navigate(SettingsDestination.routeFor(contextualDest)) {
                                            launchSingleTop = true
                                        }
                                    },
                                    modifier = Modifier.testTag("top_bar_contextual_settings_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = "إعدادات ${contextualDest.titleAr}",
                                        tint = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                            }
                        } else null
                    )
                }
            ) { innerPadding ->
                MawaqeetNavHost(
                    navController = navController,
                    vm = vm,
                    settingsState = settingsState,
                    innerPadding = innerPadding,
                    onEditorOpenChanged = { hideBottomBarForNoteEditor = it },
                    modifier = Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding())
                )
            }

            // Customizable Floating navigation bar (hidden only during full-screen Note view/edit canvas)
            if (showBottomBar) {
                MawaqeetFloatingBottomBar(
                    items = bottomNavItems,
                    currentRoute = route,
                    onNavigate = navController::navigatePrimaryTab,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .onSizeChanged { size ->
                            val totalDp = with(density) { size.height.toDp() }
                            val visualDp = (totalDp - navBarBottom).coerceAtLeast(56.dp)
                            if (visualDp != measuredFloatingBarVisualHeight) {
                                measuredFloatingBarVisualHeight = visualDp
                            }
                        }
                )
            }
        }
    }
}
