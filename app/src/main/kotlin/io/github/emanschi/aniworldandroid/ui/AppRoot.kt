package io.github.emanschi.aniworldandroid.ui

import io.github.emanschi.aniworldandroid.ui.update.AnnouncementsScreen
import io.github.emanschi.aniworldandroid.ui.update.AnnouncementDialog
import androidx.compose.ui.semantics.clearAndSetSemantics
import io.github.emanschi.aniworldandroid.ui.settings.ErrorReportScreen
import io.github.emanschi.aniworldandroid.ui.settings.SettingsPage
import io.github.emanschi.aniworldandroid.ui.settings.SettingsPageScreen
import io.github.emanschi.aniworldandroid.ui.sync.StorageDamageDialog
import io.github.emanschi.aniworldandroid.ui.sync.SyncConflictDialog
import io.github.emanschi.aniworldandroid.ui.sync.SyncOnboardingDialog
import io.github.emanschi.aniworldandroid.ui.tutorial.TutorialScreen
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.navigation.NavBackStackEntry
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.emanschi.aniworldandroid.AppContainer
import io.github.emanschi.aniworldandroid.core.Aniworld
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.ui.home.CalendarScreen
import io.github.emanschi.aniworldandroid.ui.home.HomeScreen
import io.github.emanschi.aniworldandroid.ui.downloads.DownloadsScreen
import io.github.emanschi.aniworldandroid.ui.stats.StatsScreen
import io.github.emanschi.aniworldandroid.ui.library.FavoritesScreen
import io.github.emanschi.aniworldandroid.ui.settings.LoginScreen
import io.github.emanschi.aniworldandroid.ui.update.PatchNotesDialog
import io.github.emanschi.aniworldandroid.ui.update.PatchNotesScreen
import io.github.emanschi.aniworldandroid.ui.update.UpdateDialog
import io.github.emanschi.aniworldandroid.update.UpdateManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emanschi.aniworldandroid.ui.library.HistoryScreen
import io.github.emanschi.aniworldandroid.ui.search.AllSeriesScreen
import io.github.emanschi.aniworldandroid.ui.search.GenreSeriesScreen
import io.github.emanschi.aniworldandroid.ui.search.SearchScreen
import io.github.emanschi.aniworldandroid.ui.series.SeriesScreen
import io.github.emanschi.aniworldandroid.ui.settings.CustomSkipListScreen
import io.github.emanschi.aniworldandroid.ui.settings.LicenseDetailScreen
import io.github.emanschi.aniworldandroid.ui.settings.LicensesScreen
import io.github.emanschi.aniworldandroid.ui.settings.SettingsScreen
import io.github.emanschi.aniworldandroid.ui.theme.AniworldColors
import io.github.emanschi.aniworldandroid.ui.theme.AppBackground

/** Zugriff auf die gemeinsamen Objekte aus Composables (z. B. für Cover). */
val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("Kein AppContainer") }

/** Die fünf Bereiche der unteren Leiste wie in der iOS-App. */
enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Start", Icons.Filled.Home),
    Search("search", "Suche", Icons.Filled.Search),
    History("history", "Weiterschauen", Icons.Filled.PlayCircle),
    Favorites("favorites", "Favoriten", Icons.Filled.Favorite),
    Settings("settings", "Einstellungen", Icons.Filled.Settings),
}

/** Routen und Argumente der Navigation. */
object Routes {
    const val LICENSES = "licenses"
    const val SETTINGS_PAGE = "settings/{page}"
    const val REPORT = "report"

    fun settings(page: SettingsPage) = "settings/${page.name}"
    const val LICENSE = "licenses/{index}"
    const val CUSTOM_SKIPS = "custom-skips"
    const val LOGIN = "login"
    const val PATCHNOTES = "patchnotes"
    const val ANNOUNCEMENTS = "announcements"
    const val DOWNLOADS = "downloads"
    const val STATS = "stats"
    const val CALENDAR = "calendar"
    const val ALL_SERIES = "all-series"
    const val GENRE = "genre/{slug}?name={name}"

    fun genre(slug: String, name: String) = "genre/${Uri.encode(slug)}?name=${Uri.encode(name)}"
    const val SERIES = "series/{slug}?title={title}&url={url}&cover={cover}"

    fun series(s: SeriesSummary): String =
        "series/${Uri.encode(s.slug)}?title=${Uri.encode(s.title)}&url=${Uri.encode(s.url)}&cover=${Uri.encode(s.coverUrl.orEmpty())}"

    fun seriesFrom(entry: NavBackStackEntry): SeriesSummary {
        val args = entry.arguments
        val slug = args?.getString("slug").orEmpty()
        return SeriesSummary(
            slug = slug,
            title = args?.getString("title").orEmpty().ifEmpty { slug },
            url = args?.getString("url").orEmpty().ifEmpty { "${Aniworld.BASE_URL}/anime/$slug" },
            coverUrl = args?.getString("cover")?.ifEmpty { null },
        )
    }
}

/** Gemeinsame Aktionen der Screens. */
class AppNavigator(private val nav: NavHostController) {
    fun openSeries(series: SeriesSummary) = nav.navigate(Routes.series(series))
    fun back() = nav.popBackStack()
}

@Composable
fun AppRoot(container: AppContainer) {
    CompositionLocalProvider(LocalAppContainer provides container) {
        val nav = rememberNavController()
        val context = LocalContext.current
        // Einmal nach einem Update: was ist neu. Danach ggf. der Hinweis auf eine neuere Version.
        var patchNotes by remember { mutableStateOf(container.updates.consumePatchNotes(container.hadLibraryBefore)) }
        val updateCheck by container.updates.check.collectAsStateWithLifecycle()
        val postponed by container.updates.postponed.collectAsStateWithLifecycle()
        val tutorial by container.tutorial.pending.collectAsStateWithLifecycle()
        val announcements by container.announcements.unread.collectAsStateWithLifecycle()
        val syncState by container.sync.state.collectAsStateWithLifecycle()
        val playbackNotice by container.playback.notice.collectAsStateWithLifecycle()
        val downloadNotice by container.downloads.notice.collectAsStateWithLifecycle()
        val update = (updateCheck as? UpdateManager.CheckState.Available)?.update?.takeIf { it.version != postponed }
        // Immer nur eine Meldung auf einmal, das Wichtigste zuerst.
        val conflict = syncState.conflict
        val damage = syncState.damage
        val notes = patchNotes
        val playback = playbackNotice
        val download = downloadNotice
        val sync = syncState.notice
        when {
            damage != null -> StorageDamageDialog(container.sync, damage)
            conflict != null -> SyncConflictDialog(container.sync, conflict)
            playback != null -> NoticeDialog(playback.title, playback.message, container.playback::clearNotice)
            download != null -> NoticeDialog("Downloads", download, container.downloads::clearNotice)
            sync != null -> NoticeDialog("Synchronisierung", sync, container.sync::dismissNotice)
            notes != null -> PatchNotesDialog(notes) { patchNotes = null }
            tutorial != null -> Unit // liegt über der App, siehe unten
            announcements.isNotEmpty() -> AnnouncementDialog(announcements) { container.announcements.markSeen(announcements) }
            update != null -> UpdateDialog(container.updates, update)
            syncState.showOnboarding -> SyncOnboardingDialog(container.sync) { nav.navigate(Routes.settings(SettingsPage.Sync)) }
        }
        val backStack by nav.currentBackStackEntryAsState()
        var currentTab by rememberSaveable { mutableStateOf(Tab.Home) }
        // Zurück zu einem Tab-Start (z. B. per Zurück-Taste) markiert diesen Tab.
        Tab.entries.firstOrNull { it.route == backStack?.destination?.route }?.let { currentTab = it }
        val openSeries: (SeriesSummary) -> Unit = { nav.navigate(Routes.series(it)) }
        // Tap auf eine „Neue Folge“-Mitteilung: Serie öffnen.
        val pendingSeries by container.pendingOpenSeries.collectAsStateWithLifecycle()
        LaunchedEffect(pendingSeries) {
            pendingSeries?.let {
                container.pendingOpenSeries.value = null
                openSeries(it)
            }
        }
        // Tap auf das Statistik-Widget.
        val pendingStats by container.pendingOpenStats.collectAsStateWithLifecycle()
        LaunchedEffect(pendingStats) {
            if (pendingStats) {
                container.pendingOpenStats.value = false
                nav.navigate(Routes.STATS)
            }
        }
        Box(Modifier.fillMaxSize()) {
        val showsTutorial = tutorial != null && notes == null && damage == null && conflict == null
        Scaffold(
            // Screenreader sollen während des Tutorials nicht in die App dahinter geraten.
            modifier = if (showsTutorial) Modifier.clearAndSetSemantics { } else Modifier,
            containerColor = AniworldColors.Background,
            bottomBar = { BottomBar(nav, currentTab) { currentTab = it } },
        ) { padding ->
            AppBackground(Modifier.padding(bottom = padding.calculateBottomPadding())) {
                NavHost(
                    nav,
                    startDestination = Tab.Home.route,
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = { PageTransitions.enter(this) },
                    exitTransition = { PageTransitions.exit(this) },
                    popEnterTransition = { PageTransitions.popEnter(this) },
                    popExitTransition = { PageTransitions.popExit(this) },
                    predictivePopEnterTransition = { PageTransitions.popEnter(this) },
                    predictivePopExitTransition = { PageTransitions.popExit(this) },
                ) {
                    page(Tab.Home.route) {
                        HomeScreen(
                            onOpenSeries = openSeries,
                            onResume = container.playback::resume,
                            onOpenCalendar = { nav.navigate(Routes.CALENDAR) },
                            onOpenDownloads = { nav.navigate(Routes.DOWNLOADS) },
                        )
                    }
                    page(Routes.CALENDAR) { CalendarScreen(onBack = { nav.popBackStack() }, onOpenSeries = openSeries) }
                    page(Tab.Search.route) {
                        SearchScreen(onOpenSeries = openSeries, onOpenAllSeries = { nav.navigate(Routes.ALL_SERIES) })
                    }
                    page(Routes.ALL_SERIES) { AllSeriesScreen(onBack = { nav.popBackStack() }, onOpenSeries = openSeries) }
                    page(
                        Routes.GENRE,
                        arguments = listOf("slug", "name").map { navArgument(it) { type = NavType.StringType; defaultValue = "" } },
                    ) { entry ->
                        val slug = entry.arguments?.getString("slug").orEmpty()
                        GenreSeriesScreen(
                            slug = slug,
                            name = entry.arguments?.getString("name").orEmpty().ifEmpty { slug },
                            onBack = { nav.popBackStack() },
                            onOpenSeries = openSeries,
                        )
                    }
                    page(Tab.History.route) { HistoryScreen(onOpenSeries = openSeries, onResume = container.playback::resume, onOpenStats = { nav.navigate(Routes.STATS) }) }
                    page(Routes.STATS) { StatsScreen(onBack = { nav.popBackStack() }) }
                    page(Tab.Favorites.route) { FavoritesScreen(onOpenSeries = openSeries, onOpenDownloads = { nav.navigate(Routes.DOWNLOADS) }) }
                    page(Routes.DOWNLOADS) { DownloadsScreen(onBack = { nav.popBackStack() }, onOpenSeries = openSeries) }
                    page(Tab.Settings.route) {
                        SettingsScreen(onOpenPage = { nav.navigate(Routes.settings(it)) }, onOpenReport = { nav.navigate(Routes.REPORT) })
                    }
                    page(Routes.REPORT) { ErrorReportScreen(onBack = { nav.popBackStack() }) }
                    page(Routes.SETTINGS_PAGE) { entry ->
                        SettingsPageScreen(
                            page = SettingsPage.entries.firstOrNull { it.name == entry.arguments?.getString("page") } ?: SettingsPage.Info,
                            onBack = { nav.popBackStack() },
                            onOpenLicenses = { nav.navigate(Routes.LICENSES) },
                            onOpenCustomSkips = { nav.navigate(Routes.CUSTOM_SKIPS) },
                            onOpenLogin = { nav.navigate(Routes.LOGIN) },
                            onOpenPatchNotes = { nav.navigate(Routes.PATCHNOTES) },
                            onOpenAnnouncements = { nav.navigate(Routes.ANNOUNCEMENTS) },
                            onOpenDownloads = { nav.navigate(Routes.DOWNLOADS) },
                            onOpenStats = { nav.navigate(Routes.STATS) },
                        )
                    }
                    page(Routes.LICENSES) { LicensesScreen(onBack = { nav.popBackStack() }, onOpenItem = { nav.navigate("licenses/$it") }) }
                    page(Routes.LICENSE, arguments = listOf(navArgument("index") { type = NavType.IntType })) { entry ->
                        LicenseDetailScreen(entry.arguments?.getInt("index") ?: 0, onBack = { nav.popBackStack() })
                    }
                    page(Routes.PATCHNOTES) { PatchNotesScreen(container.updates, onBack = { nav.popBackStack() }) }
                    page(Routes.ANNOUNCEMENTS) { AnnouncementsScreen(container.announcements, onBack = { nav.popBackStack() }) }
                    page(Routes.LOGIN) { LoginScreen(onClose = { nav.popBackStack() }) }
                    page(Routes.CUSTOM_SKIPS) { CustomSkipListScreen(onBack = { nav.popBackStack() }) }
                    page(
                        Routes.SERIES,
                        arguments = listOf("slug", "title", "url", "cover").map {
                            navArgument(it) { type = NavType.StringType; defaultValue = "" }
                        },
                    ) { entry ->
                        SeriesScreen(
                            series = remember(entry) { Routes.seriesFrom(entry) },
                            onBack = { nav.popBackStack() },
                            onOpenGenre = { nav.navigate(Routes.genre(it.slug, it.name)) },
                            onPlay = { s, ep, eps, fromStart -> container.playback.play(s, ep, eps, fromStart = fromStart) },
                            onResume = container.playback::resume,
                        )
                    }
                }
            }
        }
            tutorial?.takeIf { showsTutorial }?.let { TutorialScreen(it, container.tutorial::finish) }
        }
    }
}

/** Seite mit eigenem, deckendem Hintergrund, damit beim Wechsel nicht zwei Seiten durcheinander scheinen. */
private fun NavGraphBuilder.page(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable (NavBackStackEntry) -> Unit,
) = composable(route, arguments) { entry -> AppBackground { content(entry) } }

/** Unterseiten schieben sich von rechts herein und beim Zurückgehen wieder hinaus; Bereiche der unteren Leiste blenden kurz über. */
private object PageTransitions {
    private const val MILLIS = 280
    private const val FADE_MILLIS = 160
    private val slide = tween<IntOffset>(MILLIS, easing = FastOutSlowInEasing)
    private val tabs = Tab.entries.map { it.route }.toSet()

    private fun isTab(entry: NavBackStackEntry) = entry.destination.route in tabs

    fun enter(s: AnimatedContentTransitionScope<NavBackStackEntry>): EnterTransition =
        if (isTab(s.targetState)) fadeIn(tween(FADE_MILLIS)) else slideInHorizontally(slide) { it }

    fun exit(s: AnimatedContentTransitionScope<NavBackStackEntry>): ExitTransition =
        if (isTab(s.targetState)) fadeOut(tween(1, delayMillis = FADE_MILLIS)) /* bleibt darunter stehen */ else slideOutHorizontally(slide) { -it / 4 }

    fun popEnter(s: AnimatedContentTransitionScope<NavBackStackEntry>): EnterTransition =
        if (isTab(s.initialState)) EnterTransition.None else slideInHorizontally(slide) { -it / 4 }

    fun popExit(s: AnimatedContentTransitionScope<NavBackStackEntry>): ExitTransition =
        if (isTab(s.initialState)) fadeOut(tween(FADE_MILLIS)) else slideOutHorizontally(slide) { it }
}

@Composable
private fun NoticeDialog(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AniworldColors.SurfaceHigh,
        title = { Text(title, color = Color.White) },
        text = { Text(message, color = AniworldColors.TextSecondary) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK", color = AniworldColors.Accent) } },
    )
}

@Composable
private fun BottomBar(nav: NavHostController, current: Tab, onSelect: (Tab) -> Unit) {
    NavigationBar(containerColor = AniworldColors.Surface) {
        for (tab in Tab.entries) {
            NavigationBarItem(
                selected = tab == current,
                onClick = {
                    onSelect(tab)
                    nav.navigate(tab.route) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.label, maxLines = 1, softWrap = false, fontSize = 10.sp) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = AniworldColors.Accent,
                    selectedTextColor = AniworldColors.Accent,
                    unselectedIconColor = AniworldColors.TextSecondary,
                    unselectedTextColor = AniworldColors.TextSecondary,
                    indicatorColor = Color.Transparent,
                ),
            )
        }
    }
}
