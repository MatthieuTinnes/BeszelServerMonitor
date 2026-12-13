package app.matthieu.beszelservermonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.local.Session
import app.matthieu.beszelservermonitor.ui.components.BentoIcons
import app.matthieu.beszelservermonitor.ui.screens.alerts.AlertsScreen
import app.matthieu.beszelservermonitor.ui.screens.containers.ContainersScreen
import app.matthieu.beszelservermonitor.ui.screens.disks.DisksScreen
import app.matthieu.beszelservermonitor.ui.screens.fleet.FleetScreen
import app.matthieu.beszelservermonitor.ui.screens.settings.SettingsScreen
import app.matthieu.beszelservermonitor.ui.screens.system.SystemScreen
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.serialization.Serializable

@Serializable data object FleetRoute
@Serializable data class ContainersRoute(val systemId: String? = null)
@Serializable data object AlertsRoute
@Serializable data object SettingsRoute
@Serializable data class SystemRoute(val id: String)
@Serializable data class DisksRoute(val id: String, val tab: Int = 0)

/** ViewModel scoped to the current destination, built from the app container. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(noinline create: (AppContainer) -> VM): VM {
    val container = (LocalContext.current.applicationContext as BeszelApp).container
    return viewModel { create(container) }
}

/** Bottom padding that keeps content clear of the floating navigation pill. */
val FloatingNavClearance = 110.dp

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
                )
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

/** The floating pill of design C: the selected item shows its label on the accent colour. */
@Composable
private fun FloatingNav(current: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val bento = LocalBento.current
    val items: List<Pair<ImageVector, String>> = listOf(
        BentoIcons.Fleet to stringResource(R.string.nav_fleet),
        BentoIcons.Containers to stringResource(R.string.nav_containers),
        BentoIcons.Bell to stringResource(R.string.nav_alerts),
        BentoIcons.Settings to stringResource(R.string.nav_settings),
    )
    Row(
        modifier
            .height(64.dp)
            // The light pill is white like the cards it floats over: a shadow lifts it off them.
            .shadow(if (bento.isDark) 0.dp else 10.dp, RoundedCornerShape(32.dp))
            .clip(RoundedCornerShape(32.dp))
            .background(bento.nav)
            .border(1.dp, bento.navLine, RoundedCornerShape(32.dp))
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEachIndexed { i, (icon, label) ->
            val selected = i == current
            Row(
                Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (selected) bento.accent else bento.nav)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .semantics {
                        this.selected = selected
                        contentDescription = label
                    }
                    .padding(horizontal = if (selected) 16.dp else 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, contentDescription = null, tint = if (selected) bento.onAccent else bento.navMute, modifier = Modifier.size(21.dp))
                if (selected) Text(label, style = BentoType.label, color = bento.onAccent)
            }
        }
    }
}
