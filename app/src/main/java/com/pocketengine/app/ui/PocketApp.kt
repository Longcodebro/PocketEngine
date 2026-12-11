package com.pocketengine.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pocketengine.app.ui.debts.DebtScreen
import com.pocketengine.app.ui.entries.EntryFormScreen
import com.pocketengine.app.ui.entries.EntryListScreen
import com.pocketengine.app.ui.funds.FundScreen
import com.pocketengine.app.ui.home.HomeScreen
import com.pocketengine.app.ui.search.SearchScreen
import com.pocketengine.app.ui.session.SessionScreen
import com.pocketengine.app.ui.settings.BackupScreen
import com.pocketengine.app.ui.settings.MoreScreen
import com.pocketengine.app.ui.settings.SecurityScreen
import com.pocketengine.app.ui.settings.TrashScreen
import com.pocketengine.app.ui.sources.SourceScreen
import com.pocketengine.app.ui.tags.TagScreen
import com.pocketengine.app.ui.theme.Accent
import com.pocketengine.app.ui.theme.BackgroundCanvas
import com.pocketengine.app.ui.theme.BorderSubtle
import com.pocketengine.app.ui.theme.Muted
import com.pocketengine.app.ui.theme.Primary
import com.pocketengine.app.ui.theme.PrimaryContainer

object Routes {
    const val HOME = "home"
    const val ENTRIES = "entries"
    const val ENTRY_FORM = "entryForm"
    const val FUNDS = "funds"
    const val SESSION = "session"
    const val MORE = "more"
    const val SOURCES = "sources"
    const val DEBTS = "debts"
    const val TAGS = "tags"
    const val SEARCH = "search"
    const val BACKUP = "backup"
    const val SECURITY = "security"
    const val TRASH = "trash"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Tổng quan", Icons.Filled.Home),
    Tab(Routes.ENTRIES, "Giao dịch", Icons.AutoMirrored.Filled.List),
    Tab(Routes.FUNDS, "Quỹ", Icons.Filled.Star),
    Tab(Routes.SESSION, "Phiên", Icons.Filled.PlayArrow),
    Tab(Routes.MORE, "Thêm", Icons.Filled.Menu)
)

private val tabRoutes = tabs.map { it.route }.toSet()

@Composable
fun PocketApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in tabRoutes

    Scaffold(
        containerColor = BackgroundCanvas,
        bottomBar = {
            if (showBottomBar) {
                Column {
                    HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
                    NavigationBar(
                        containerColor = Color.White,
                        tonalElevation = 0.dp
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = {
                                    Text(
                                        tab.label,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Accent,
                                    selectedTextColor = Primary,
                                    indicatorColor = PrimaryContainer,
                                    unselectedIconColor = Muted,
                                    unselectedTextColor = Muted
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(padding)
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    onAddEntry = { navController.navigate(Routes.ENTRY_FORM) },
                    onOpenSources = { navController.navigate(Routes.SOURCES) },
                    onOpenSession = { navController.navigate(Routes.SESSION) },
                    onOpenSearch = { navController.navigate(Routes.SEARCH) },
                    onEditEntry = { id -> navController.navigate("${Routes.ENTRY_FORM}?entryId=$id") }
                )
            }
            composable(Routes.ENTRIES) {
                EntryListScreen(
                    onAddEntry = { navController.navigate(Routes.ENTRY_FORM) },
                    onEditEntry = { id -> navController.navigate("${Routes.ENTRY_FORM}?entryId=$id") },
                    onOpenSearch = { navController.navigate(Routes.SEARCH) }
                )
            }
            composable("${Routes.ENTRY_FORM}?entryId={entryId}") { entry ->
                EntryFormScreen(
                    entryId = entry.arguments?.getString("entryId"),
                    onDone = { navController.popBackStack() }
                )
            }
            composable(Routes.FUNDS) { FundScreen() }
            composable(Routes.SESSION) {
                SessionScreen(onOpenHub = { navController.navigate(Routes.SESSION) })
            }
            composable(Routes.MORE) {
                MoreScreen(
                    onSources = { navController.navigate(Routes.SOURCES) },
                    onTags = { navController.navigate(Routes.TAGS) },
                    onDebts = { navController.navigate(Routes.DEBTS) },
                    onSearch = { navController.navigate(Routes.SEARCH) },
                    onBackup = { navController.navigate(Routes.BACKUP) },
                    onSecurity = { navController.navigate(Routes.SECURITY) },
                    onTrash = { navController.navigate(Routes.TRASH) }
                )
            }
            composable(Routes.SOURCES) { SourceScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.DEBTS) { DebtScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.TAGS) { TagScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.SEARCH) { SearchScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.BACKUP) { BackupScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.SECURITY) { SecurityScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.TRASH) { TrashScreen(onBack = { navController.popBackStack() }) }
        }
    }
}
