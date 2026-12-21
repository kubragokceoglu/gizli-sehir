package com.gizlisehir.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Route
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.gizlisehir.app.core.AppContainer
import com.gizlisehir.app.core.AuthState
import com.gizlisehir.app.ui.admin.AdminScreen
import com.gizlisehir.app.ui.auth.AuthScreen
import com.gizlisehir.app.ui.auth.SurveyScreen
import com.gizlisehir.app.ui.components.LoadingState
import com.gizlisehir.app.ui.map.ExploreScreen
import com.gizlisehir.app.ui.places.AddPlaceScreen
import com.gizlisehir.app.ui.places.PlaceDetailScreen
import com.gizlisehir.app.ui.profile.PrivacyScreen
import com.gizlisehir.app.ui.profile.ProfileScreen
import com.gizlisehir.app.ui.profile.ProfileSectionScreen
import com.gizlisehir.app.ui.recommendations.ForYouScreen
import com.gizlisehir.app.ui.routes.RouteScreen
import com.gizlisehir.app.ui.map.rememberRetainedMap

/** Oturum durumuna göre: açılış -> giriş ekranı -> ilgi anketi -> ana uygulama. */
@Composable
fun AppRoot(container: AppContainer) {
    val auth by container.session.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { container.session.restore() }

    when (val a = auth) {
        AuthState.Loading -> LoadingState(message = "Gizli Şehir açılıyor…")
        AuthState.LoggedOut -> AuthScreen(container)
        is AuthState.LoggedIn -> if (!a.user.surveyDone) {
            SurveyScreen(container, onDone = {})
        } else {
            MainNavigation(container)
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("explore", "Keşfet", Icons.Outlined.Explore),
    Tab("foryou", "Sana Özel", Icons.Outlined.AutoAwesome),
    Tab("route", "Rota", Icons.Outlined.Route),
    Tab("profile", "Profil", Icons.Outlined.Person),
)

@Composable
private fun MainNavigation(container: AppContainer) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBar = TABS.any { it.route == currentRoute }
    // Keşfet haritası sekmeler arasında yaşar (her dönüşte yeniden kurulup takılmasın); çıkışta yok edilir
    val exploreMap = rememberRetainedMap()

    Scaffold(
        bottomBar = {
            if (showBar) {
                NavigationBar {
                    TABS.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { nav.navigateTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { inner ->
        val padding = if (showBar) inner else PaddingValues()
        val openPlace: (Int) -> Unit = { id -> nav.navigate("place/$id") }
        NavHost(nav, startDestination = "explore", modifier = Modifier) {
            composable("explore") {
                ExploreScreen(container, padding, exploreMap, onOpenPlace = openPlace, onSuggestPlace = { nav.navigate("add") })
            }
            composable("foryou") { ForYouScreen(container, padding, onOpenPlace = openPlace) }
            composable("route") { RouteScreen(container, padding, onOpenPlace = openPlace) }
            composable("profile") {
                ProfileScreen(
                    container, padding,
                    onOpenSection = { nav.navigate("section/$it") },
                    onEditInterests = { nav.navigate("survey") },
                    onOpenAdmin = { nav.navigate("admin") },
                    onOpenPrivacy = { nav.navigate("privacy") },
                )
            }
            composable("place/{id}", arguments = listOf(navArgument("id") { type = NavType.IntType })) { entry ->
                PlaceDetailScreen(container, entry.arguments?.getInt("id") ?: 0, onBack = { nav.popBackStack() })
            }
            composable("add") { AddPlaceScreen(container, onBack = { nav.popBackStack() }) }
            composable("survey") { SurveyScreen(container, onDone = { nav.popBackStack() }) }
            composable("admin") { AdminScreen(container, onBack = { nav.popBackStack() }, onOpenPlace = openPlace) }
            composable("privacy") { PrivacyScreen(container, onBack = { nav.popBackStack() }) }
            composable("section/{name}") { entry ->
                ProfileSectionScreen(
                    container, entry.arguments?.getString("name") ?: "favorites",
                    onBack = { nav.popBackStack() }, onOpenPlace = openPlace,
                )
            }
        }
    }
}

private fun NavHostController.navigateTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
