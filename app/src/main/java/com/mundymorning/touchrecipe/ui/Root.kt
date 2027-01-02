package com.mundymorning.touchrecipe.ui

import android.app.Activity
import android.content.Context
import android.provider.Settings
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.unit.dp
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.ui.components.LocalMinder
import com.mundymorning.touchrecipe.ui.components.MessageSlip
import com.mundymorning.touchrecipe.ui.components.SecondTap
import com.mundymorning.touchrecipe.ui.components.namedForTests
import com.mundymorning.touchrecipe.ui.components.rememberScope
import com.mundymorning.touchrecipe.ui.components.say
import com.mundymorning.touchrecipe.data.MotionPref
import com.mundymorning.touchrecipe.ui.art.GlowController
import com.mundymorning.touchrecipe.ui.art.TourHost
import com.mundymorning.touchrecipe.ui.art.LocalArt
import com.mundymorning.touchrecipe.ui.art.LocalGlowController
import com.mundymorning.touchrecipe.ui.art.LocalPaper
import com.mundymorning.touchrecipe.ui.components.LocalAppScope
import com.mundymorning.touchrecipe.ui.components.LocalSnack
import com.mundymorning.touchrecipe.ui.art.largeText
import com.mundymorning.touchrecipe.ui.screens.*
import com.mundymorning.touchrecipe.ui.theme.TouchRecipeTheme
import kotlinx.coroutines.flow.collectLatest

object Routes {
    const val SPLASH = "splash"; const val HUB = "hub"
    const val COLLECTION = "collection?search={search}&q={q}"; fun collection(search: Boolean = false, query: String = "") = "collection?search=$search&q=${android.net.Uri.encode(query)}"
    const val DETAIL = "detail/{id}"; fun detail(id: String) = "detail/$id"
    const val COOK = "cook/{id}?servings={servings}"; fun cook(id: String, servings: Int? = null) = "cook/$id?servings=${servings ?: -1}"
    const val IMPORT = "import"; const val MARKUP = "markup"; const val BROWSER = "browser"
    const val REVIEW = "review?edit={edit}"; fun review(editId: String? = null) = "review?edit=${editId ?: ""}"
    const val PLANNER = "planner"; const val DRAWER = "drawer"
    const val SETTINGS = "settings"; const val CATEGORIES = "categories"; const val BACKUP = "backup"; const val THEMES = "themes"
    const val PRIVACY = "privacy"; const val ABOUT = "about"; const val NOTICE = "notice/{file}"; fun notice(file: String) = "notice/$file"
    const val HELP = "help"; const val TOOLS = "tools"; const val PRINT = "print"
    const val RESCUE = "rescue/{id}"; fun rescue(draftId: String) = "rescue/$draftId"
    const val UNFINISHED = "unfinished"
    const val FAMILY = "family/{id}"; fun family(recipeId: String) = "family/$recipeId"
    const val VERSIONS = "versions/{id}"; fun versions(recipeId: String) = "versions/$recipeId"
    const val DELETED = "deleted"
    const val RECEIVE = "receive"
    const val SEND = "send?ids={ids}&book={book}"; fun send(vararg recipeIds: String) = "send?ids=${recipeIds.joinToString(",")}"; fun sendBook(id: String) = "send?book=$id"
    const val COOKBOOKS = "cookbooks"; const val COOKBOOK = "cookbook/{id}"; fun cookbook(id: String) = "cookbook/$id"
    const val PAGES = "pages/{what}?id={id}&n={n}"; fun pages(what: com.mundymorning.touchrecipe.ui.screens.Paper, id: String = "", servings: Int? = null) = "pages/${what.name}?id=$id&n=${servings ?: 0}"
    const val ORIGINAL = "original/{id}"; fun original(recipeId: String) = "original/$recipeId"
}

@Composable
inline fun <reified VM : ViewModel> vmOf(key: String? = null, crossinline create: () -> VM): VM =
    viewModel(key = key, factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
    })

private class PrefsGlow(val c: AppContainer) : GlowController {
    private val plays = 2   // teaches on the first two visits of each page, then stays out of the way; replay from Settings or Help
    private val shown = HashSet<String>()
    override fun shouldPlay(page: String) = page !in shown && c.prefs.glowPlays(page) < plays
    override fun played(page: String) { shown += page; c.prefs.markGlowPlayed(page) }
}

/**
 * The clock and the icons at the screen's edges: light on dark pages and on the painted kitchen, dark on paper. They follow the page
 * and the theme chosen in the app, not the phone's own dark setting. Nothing is laid over the picture behind the navigation buttons.
 */
@Composable
private fun SystemBars(activity: Activity?, light: Boolean) {
    LaunchedEffect(activity, light) {
        val a = activity as? androidx.activity.ComponentActivity ?: return@LaunchedEffect
        val clear = android.graphics.Color.TRANSPARENT; val style = if (light) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        a.enableEdgeToEdge(style, style)
        if (android.os.Build.VERSION.SDK_INT >= 29) a.window.isNavigationBarContrastEnforced = false
    }
}

fun systemReducedMotion(context: Context): Boolean =
    runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

@Composable
fun TouchRecipeRoot(c: AppContainer, activity: Activity? = null) {
    val context = LocalContext.current
    val theme by c.prefs.theme.collectAsState()
    val motion by c.prefs.motion.collectAsState()
    val textSize by c.prefs.textSize.collectAsState()
    val glow by c.prefs.glowGuide.collectAsState()
    val reduced = motion == MotionPref.REDUCED || systemReducedMotion(context)
    val snack = remember { SnackbarHostState() }
    val nav = rememberNavController()
    DisposableEffect(nav) { val turned = NavController.OnDestinationChangedListener { _, _, _ -> SecondTap.moved() }; nav.addOnDestinationChangedListener(turned); onDispose { nav.removeOnDestinationChangedListener(turned) } }
    val share by c.pendingShare.collectAsState()

    LaunchedEffect(share) {
        // the two pages where words are picked hand over what they have so far and go back to the import page by themselves
        if (share != null && nav.currentDestination?.route !in listOf(Routes.IMPORT, Routes.MARKUP, Routes.BROWSER)) {
            nav.navigate(Routes.IMPORT) { launchSingleTop = true }
        }
    }

    LaunchedEffect(Unit) { c.notKept.collectLatest { snack.say("That couldn’t be saved. The phone may be full.") } }

    val route by c.pendingRoute.collectAsState()
    val here by nav.currentBackStackEntryAsState()
    // Waits for the opening screen to finish, so a link that started the app isn't lost.
    val arrived = here?.destination?.route.let { it != null && it != Routes.SPLASH }
    LaunchedEffect(route, arrived) {
        val wanted = route ?: return@LaunchedEffect
        if (!arrived) return@LaunchedEffect
        c.pendingRoute.value = null
        // "planner/2026-12-28" opens the planner on the week holding that day.
        val day = wanted.removePrefix("planner/").takeIf { wanted.startsWith("planner/") }?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        if (day != null) c.selectedWeek.value = com.mundymorning.touchrecipe.core.planner.Planner.weekStart(day, if (c.prefs.sundayStart.value) java.time.DayOfWeek.SUNDAY else java.time.DayOfWeek.MONDAY)
        val target = when (wanted.substringBefore('/')) { "planner" -> Routes.PLANNER; "import" -> Routes.IMPORT; "collection" -> Routes.collection(); "tools" -> Routes.TOOLS; "cook" -> Routes.cook(wanted.substringAfter('/')); else -> wanted.takeIf { it.startsWith("detail/") } }
        if (target != null) nav.navigate(target) { launchSingleTop = true }
    }

    val baseDensity = androidx.compose.ui.platform.LocalDensity.current
    TouchRecipeTheme(theme, reduced, glow) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(baseDensity.density, (baseDensity.fontScale * textSize.scale).coerceAtMost(2.2f)), LocalArt provides c.art, LocalGlowController provides remember { PrefsGlow(c) }, LocalSnack provides snack, LocalAppScope provides rememberScope(c.minder), LocalMinder provides c.minder) {
            Box(Modifier.fillMaxSize().namedForTests()) {
                val enter: androidx.compose.animation.AnimatedContentTransitionScope<*>.() -> EnterTransition = { if (reduced) EnterTransition.None else fadeIn(tween(220)) }
                val exit: androidx.compose.animation.AnimatedContentTransitionScope<*>.() -> ExitTransition = { if (reduced) ExitTransition.None else fadeOut(tween(160)) }
                NavHost(nav, Routes.SPLASH, Modifier.fillMaxSize(), enterTransition = enter, exitTransition = exit, popEnterTransition = enter, popExitTransition = exit) {
                    composable(Routes.SPLASH) { SplashScreen(c) { nav.navigate(Routes.HUB) { popUpTo(Routes.SPLASH) { inclusive = true } } } }
                    composable(Routes.HUB) { HubScreen(c, nav) }
                    composable(Routes.COLLECTION, listOf(navArgument("search") { type = NavType.BoolType; defaultValue = false }, navArgument("q") { type = NavType.StringType; defaultValue = "" })) { CollectionScreen(c, nav, it.arguments?.getBoolean("search") ?: false, it.arguments?.getString("q").orEmpty()) }
                    composable(Routes.DETAIL, listOf(navArgument("id") { type = NavType.StringType })) { TourHost("detail") { DetailScreen(c, nav, it.arguments!!.getString("id")!!) } }
                    composable(Routes.COOK, listOf(navArgument("id") { type = NavType.StringType }, navArgument("servings") { type = NavType.IntType; defaultValue = -1 })) { TourHost("cook") { CookScreen(c, nav, it.arguments!!.getString("id")!!, it.arguments?.getInt("servings")?.takeIf { n -> n > 0 }) } }
                    composable(Routes.IMPORT) { ImportScreen(c, nav) }
                    composable(Routes.MARKUP) { MarkupScreen(c, nav) }
                    composable(Routes.BROWSER) { BrowserScreen(c, nav) }
                    composable(Routes.REVIEW, listOf(navArgument("edit") { type = NavType.StringType; defaultValue = "" })) { TourHost("review") { ReviewScreen(c, nav, it.arguments?.getString("edit").orEmpty().ifEmpty { null }) } }
                    composable(Routes.PLANNER) { PlannerScreen(c, nav) }
                    composable(Routes.DRAWER) { DrawerScreen(c, nav) }
                    composable(Routes.SETTINGS) { SettingsScreen(c, nav) }
                    composable(Routes.CATEGORIES) { CategoriesScreen(c, nav) }
                    composable(Routes.BACKUP) { BackupScreen(c, nav) }
                    composable(Routes.THEMES) { ThemesScreen(c, nav) }
                    composable(Routes.HELP) { HelpScreen(c, nav) }
                    composable(Routes.ABOUT) { AboutScreen(c, nav) }
                    composable(Routes.PRIVACY) { PrivacyScreen(nav) }
                    composable(Routes.NOTICE, listOf(navArgument("file") { type = NavType.StringType })) { NoticeScreen(nav, it.arguments!!.getString("file")!!) }
                    composable(Routes.TOOLS) { ToolsScreen(c, nav) }
                    composable(Routes.PRINT) { PrintShareScreen(c, nav) }
                    composable(Routes.RESCUE, listOf(navArgument("id") { type = NavType.StringType })) { RescueScreen(c, nav, it.arguments!!.getString("id")!!) }
                    composable(Routes.UNFINISHED) { UnfinishedScreen(c, nav) }
                    composable(Routes.FAMILY, listOf(navArgument("id") { type = NavType.StringType })) { TourHost("family") { FamilyScreen(c, nav, it.arguments!!.getString("id")!!) } }
                    composable(Routes.VERSIONS, listOf(navArgument("id") { type = NavType.StringType })) { VersionsScreen(c, nav, it.arguments!!.getString("id")!!) }
                    composable(Routes.DELETED) { DeletedScreen(c, nav) }
                    composable(Routes.RECEIVE) { ReceiveScreen(c, nav) }
                    composable(Routes.SEND, listOf(navArgument("ids") { type = NavType.StringType; defaultValue = "" }, navArgument("book") { type = NavType.StringType; defaultValue = "" })) { SendScreen(c, nav, it.arguments?.getString("ids").orEmpty().split(',').filter { s -> s.isNotBlank() }, it.arguments?.getString("book").orEmpty()) }
                    composable(Routes.COOKBOOKS) { CookbooksScreen(c, nav) }
                    composable(Routes.COOKBOOK, listOf(navArgument("id") { type = NavType.StringType })) { CookbookScreen(c, nav, it.arguments!!.getString("id")!!) }
                    composable(Routes.PAGES, listOf(navArgument("what") { type = NavType.StringType }, navArgument("id") { type = NavType.StringType; defaultValue = "" }, navArgument("n") { type = NavType.IntType; defaultValue = 0 })) {
                        PagesScreen(c, nav, Paper.valueOf(it.arguments!!.getString("what")!!), it.arguments?.getString("id").orEmpty(), it.arguments?.getInt("n")?.takeIf { n -> n > 0 })
                    }
                    composable(Routes.ORIGINAL, listOf(navArgument("id") { type = NavType.StringType })) { OriginalScreen(c, nav, it.arguments!!.getString("id")!!) }
                }
                val at = here?.destination?.route
                SystemBars(activity, light = LocalPaper.current.dark || at == Routes.HUB || ((at == Routes.DRAWER || at == Routes.IMPORT) && !largeText) || (at == Routes.COLLECTION && !plainShelf))
                ReceiveShareHost(c, nav, arrived)
                // Top, over the pages' decorative title space: a bottom snackbar would cover (and swallow taps on) Save, Next, Add Item.
                SnackbarHost(snack, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 68.dp)) { MessageSlip(it) }
            }
        }
    }
}
