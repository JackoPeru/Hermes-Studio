package com.hermes.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.hermes.studio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var repo: StudioRepo
    private lateinit var updater: com.hermes.studio.update.AppUpdateManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = StudioRepo(applicationContext)
        updater = (application as HermesStudioApp).updateManager
        setContent {
            HermesTheme {
                val nav = rememberNavController()
                var online by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                // Navigazione top-level senza duplicati nel back-stack.
                fun goTop(route: String) {
                    nav.navigate(route) {
                        popUpTo(nav.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
                LaunchedEffect(Unit) {
                    // Test autenticato reale: capabilities, non health (no-auth darebbe falso online).
                    try { repo.api().capabilities(); online = true } catch (_: Exception) { online = false }
                    launch(Dispatchers.IO) { runCatching { updater.checkForUpdates() } }
                    launch(Dispatchers.IO) { runCatching { updater.ensureBackgroundChecksConfigured() } }
                }
                // Rientro in app: il badge "Server connesso" non deve restare verde a caso.
                val lc = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
                DisposableEffect(lc) {
                    val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            scope.launch(Dispatchers.IO) {
                                online = try { repo.api().capabilities(); true } catch (_: Exception) { false }
                            }
                        }
                    }
                    lc.addObserver(obs)
                    onDispose { lc.removeObserver(obs) }
                }
                Scaffold(
                    topBar = {
                        // Rilettura periodica: dopo un cambio server il nome host non resta vecchio.
                        val label by produceState("") {
                            while (true) {
                                value = try { repo.baseUrl().substringAfter("://").substringBefore("/") }
                                catch (_: Exception) { "" }
                                kotlinx.coroutines.delay(3000)
                            }
                        }
                        HermesTopBar(online, label) {
                            // Naviga SUBITO: offline il test di rete non deve
                            // trattenere l'apertura delle Impostazioni.
                            goTop("settings")
                            scope.launch(Dispatchers.IO) {
                                online = try { repo.api().capabilities(); true } catch (_: Exception) { false }
                            }
                        }
                    },
                    bottomBar = {
                        val back by nav.currentBackStackEntryAsState()
                        val r = back?.destination?.route?.substringBefore("?")
                        NavigationBar(containerColor = Card, modifier = Modifier.imePadding()) {
                            NavigationBarItem(
                                selected = r == "home", onClick = { goTop("home") },
                                icon = { Icon(Icons.Filled.Home, null) }, label = { Text("Home") },
                                colors = navColors()
                            )
                            NavigationBarItem(
                                selected = r == "create", onClick = { goTop("create") },
                                icon = { Icon(Icons.Filled.AutoAwesome, null) }, label = { Text("Crea") },
                                colors = navColors()
                            )
                            NavigationBarItem(
                                selected = r == "library", onClick = { goTop("library") },
                                icon = { Icon(Icons.Filled.Image, null) }, label = { Text("Libreria") },
                                colors = navColors()
                            )
                            NavigationBarItem(
                                selected = r == "settings", onClick = { goTop("settings") },
                                icon = { Icon(Icons.Filled.Settings, null) }, label = { Text("Impostazioni") },
                                colors = navColors()
                            )
                        }
                    }
                ) { pad ->
                    NavHost(nav, "home", Modifier.padding(pad)) {
                        composable("home") { HomeScreen(repo) { nav.navigate(it) } }
                        composable(
                            "create?tab={tab}&prompt={prompt}",
                            arguments = listOf(
                                navArgument("tab") { type = NavType.StringType; nullable = true; defaultValue = null },
                                navArgument("prompt") { type = NavType.StringType; nullable = true; defaultValue = null }
                            )
                        ) { backStack ->
                            CreateScreen(
                                repo,
                                initialTab = backStack.arguments?.getString("tab"),
                                initialPrompt = backStack.arguments?.getString("prompt"),
                                onOpenAsset = { nav.navigate(it) }
                            )
                        }
                        composable("library") {
                            LibraryScreen(repo, onAsset = { nav.navigate(it) }, onReuse = { nav.navigate(it) })
                        }
                        composable(
                            "project/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.StringType })
                        ) { backStack ->
                            ProjectDetailScreen(
                                repo, backStack.arguments?.getString("id") ?: "",
                                onAsset = { nav.navigate(it) }
                            )
                        }
                        composable(
                            "asset/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.StringType })
                        ) { backStack ->
                            AssetDetailScreen(
                                repo, backStack.arguments?.getString("id") ?: "",
                                onReusePrompt = { nav.navigate(it) },
                                onDeleted = { nav.popBackStack() },
                                onViewer = { nav.navigate(it) }
                            )
                        }
                        composable(
                            "job/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.StringType })
                        ) { backStack ->
                            JobDetailScreen(
                                repo, backStack.arguments?.getString("id") ?: "",
                                onReusePrompt = { nav.navigate(it) },
                                onOpenAsset = { nav.navigate(it) }
                            )
                        }
                        composable(
                            "viewer/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.StringType })
                        ) { backStack ->
                            FullscreenViewerScreen(
                                repo, backStack.arguments?.getString("id") ?: "",
                                onClose = { nav.popBackStack() }
                            )
                        }
                        composable("settings") { SettingsScreen(repo, updater) }
                    }
                }
            }
        }
    }
}

@Composable
private fun navColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = Color.White,
    selectedTextColor = Color.White,
    unselectedIconColor = Color(0xFF9AA0B4),
    unselectedTextColor = Color(0xFF9AA0B4),
    indicatorColor = Color(0xFF9B5CFF)
)
