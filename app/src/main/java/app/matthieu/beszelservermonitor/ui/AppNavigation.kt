package app.matthieu.beszelservermonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.matthieu.beszelservermonitor.AppContainer
import app.matthieu.beszelservermonitor.BeszelApp
import app.matthieu.beszelservermonitor.data.local.Session
import app.matthieu.beszelservermonitor.ui.screens.alerts.AlertsScreen
import app.matthieu.beszelservermonitor.ui.screens.containers.ContainersScreen
import app.matthieu.beszelservermonitor.ui.screens.disks.DisksScreen
import app.matthieu.beszelservermonitor.ui.screens.fleet.FleetScreen
import app.matthieu.beszelservermonitor.ui.screens.guests.GuestsScreen
import app.matthieu.beszelservermonitor.ui.screens.settings.SettingsScreen
import app.matthieu.beszelservermonitor.ui.screens.system.SystemScreen
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.serialization.Serializable

@Serializable data object FleetRoute
@Serializable data class ContainersRoute(val systemId: String? = null)
@Serializable data object AlertsRoute
@Serializable data object SettingsRoute
@Serializable data class SystemRoute(val id: String)
@Serializable data class GuestsRoute(val id: String)
@Serializable data class DisksRoute(val id: String, val tab: Int = 0)

/** ViewModel scoped to the current destination, built from the app container. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(noinline create: (AppContainer) -> VM): VM {
    val container = (LocalContext.current.applicationContext as BeszelApp).container
    return viewModel { create(container) }
}

/** [startDestination] is one of the routes above; only the store screenshots open elsewhere than the fleet. */
@Composable
fun AppNavigation(
    session: Session,
    openSystem: String? = null,
    onSystemOpened: () -> Unit = {},
    startDestination: Any = FleetRoute,
) {
    val nav = rememberNavController()
    // Opened from a notification: show that system on top of the current screen.
    LaunchedEffect(openSystem) {
        if (openSystem != null) {
            nav.navigate(SystemRoute(openSystem)) { launchSingleTop = true }
            onSystemOpened()
        }
    }
    val entry by nav.currentBackStackEntryAsState()
    val destination = entry?.destination
    val bento = LocalBento.current

    fun goTop(route: Any) {
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Box(Modifier.fillMaxSize().background(bento.bg)) {
        NavHost(nav, startDestination = startDestination, modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            composable<FleetRoute> {
                FleetScreen(
                    onSystem = { nav.navigate(SystemRoute(it)) },
                    onAlerts = { goTop(AlertsRoute) },
                    onContainers = { goTop(ContainersRoute()) },
                )
            }
            composable<SystemRoute> { backStack ->
                val route = backStack.toRoute<SystemRoute>()
                SystemScreen(
                    systemId = route.id,
                    onBack = { nav.popBackStack() },
                    onDisks = { tab -> nav.navigate(DisksRoute(route.id, tab)) },
                    onContainers = { nav.navigate(ContainersRoute(route.id)) },
                    onGuests = { nav.navigate(GuestsRoute(route.id)) },
                )
            }
            composable<GuestsRoute> { backStack ->
                GuestsScreen(systemId = backStack.toRoute<GuestsRoute>().id, onBack = { nav.popBackStack() })
            }
            composable<DisksRoute> { backStack ->
                val route = backStack.toRoute<DisksRoute>()
                DisksScreen(systemId = route.id, initialTab = route.tab, onBack = { nav.popBackStack() })
            }
            composable<ContainersRoute> { backStack ->
                val route = backStack.toRoute<ContainersRoute>()
                ContainersScreen(
                    systemId = route.systemId,
                    onBack = if (route.systemId != null) ({ nav.popBackStack() }) else null,
                )
            }
            composable<AlertsRoute> {
                AlertsScreen(onSystem = { nav.navigate(SystemRoute(it)) })
            }
            composable<SettingsRoute> {
                SettingsScreen(session)
            }
        }

        val topLevel = destination?.let {
            it.hasRoute(FleetRoute::class) || it.hasRoute(AlertsRoute::class) || it.hasRoute(SettingsRoute::class) ||
                (it.hasRoute(ContainersRoute::class) && entry?.toRoute<ContainersRoute>()?.systemId == null)
        } ?: true
        if (topLevel) {
            FloatingNav(
                current = when {
                    destination?.hasRoute(ContainersRoute::class) == true -> 1
                    destination?.hasRoute(AlertsRoute::class) == true -> 2
                    destination?.hasRoute(SettingsRoute::class) == true -> 3
                    else -> 0
                },
                onSelect = { i -> goTop(listOf(FleetRoute, ContainersRoute(), AlertsRoute, SettingsRoute)[i]) },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp),
            )
        }
    }
}
