package com.aria.recipes

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        context = this
        Prefs.init(this)
        Store.init(this)
    }

    companion object {
        /** Outlives screens, so downloads and imports finish when you navigate away. */
        val scope = MainScope()
        lateinit var context: Context
            private set
    }
}

object Prefs {
    private lateinit var sp: android.content.SharedPreferences
    var blockAds by mutableStateOf(true)
        private set
    var sort by mutableStateOf(Sort.Recent)
        private set
    /** Sites swiped off the browser's start page. */
    var hiddenSites by mutableStateOf(emptySet<String>())
        private set

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        blockAds = sp.getBoolean("blockAds", true)
        sort = Sort.entries.getOrElse(sp.getInt("sort", 0)) { Sort.Recent }
        hiddenSites = sp.getStringSet("hiddenSites", null).orEmpty().toSet()
    }

    fun updateHiddenSites(s: Set<String>) { hiddenSites = s; sp.edit().putStringSet("hiddenSites", s).apply() }

    fun updateBlockAds(on: Boolean) { blockAds = on; sp.edit().putBoolean("blockAds", on).apply() }
    fun updateSort(s: Sort) { sort = s; sp.edit().putInt("sort", s.ordinal).apply() }
}

enum class Sort(val label: String) { Recent("Recently Cooked"), Name("A–Z"), Rating("Rating") }

enum class Tab { Recipes, Browser, Settings }

object Nav {
    var tab by mutableStateOf(Tab.Recipes)
    var recipe by mutableStateOf<String?>(null)
    /** Recipe being edited (new or existing); saved only when you tap Save. */
    var draft by mutableStateOf<Recipe?>(null)
    var photo by mutableStateOf<File?>(null)
    var busy by mutableStateOf<String?>(null)
    /** A page for the Browser tab to load. */
    var browse by mutableStateOf<String?>(null)

    fun open(url: String) { browse = url; tab = Tab.Browser }
    fun show(r: Recipe) { tab = Tab.Recipes; draft = null; recipe = r.id }
    fun closeDraft() { draft?.let { Store.cleanup(it.id) }; draft = null }
}

/** What you've crossed off and how much you're making, per recipe, for as long as the app is running. */
object Cook {
    val crossed = mutableStateMapOf<String, Set<String>>()
    val scale = mutableStateMapOf<String, Double>()
    /** Recipes already asked "are you cooking this?" this session, so it's asked once. */
    val asked = mutableSetOf<String>()
}

private val URL_RE = Regex("""https?://\S+""")

/** Shared or pasted text: a link is downloaded and saved, anything else becomes a draft to check. */
fun importText(text: String) {
    val url = URL_RE.find(text)?.value?.trimEnd('.', ',', ')')
    if (url != null && text.length - url.length < 200) return importUrl(url)
    if (text.isBlank()) return toast("Nothing to import")
    Nav.tab = Tab.Recipes
    Nav.draft = withCategories(parseText(text).copy(original = text.trim()))
}

fun importUrl(url: String) {
    Store.byUrl(url)?.let { return Nav.show(it) }
    Nav.busy = "Getting recipe…"
    App.scope.launch {
        val r = runCatching { Store.fromUrl(url) }.getOrNull()
        Nav.busy = null
        if (r == null) {
            // Some sites block plain downloads; the browser renders the page and detects it there.
            Nav.open(url)
        } else {
            // Check it over before it's kept: the editor's Cancel throws it away.
            Nav.tab = Tab.Recipes
            Nav.recipe = null
            Nav.draft = withCategories(r)
        }
    }
}

fun importImages(ctx: Context, uris: List<Uri>) {
    Nav.busy = "Reading photos…"
    App.scope.launch {
        val r = runCatching { Store.draftFromImages(ctx, uris) }
        Nav.busy = null
        r.onSuccess { Nav.tab = Tab.Recipes; Nav.draft = withCategories(it) }.onFailure { toast(it.message ?: "Couldn't read the photos") }
    }
}

fun clipboardText(ctx: Context) =
    ctx.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()

/** Starts a countdown in the Clock app without leaving the recipe. */
fun startTimer(ctx: Context, seconds: Int, label: String) = try {
    ctx.startActivity(
        Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label.take(40)).putExtra(AlarmClock.EXTRA_SKIP_UI, true),
    )
    val parts = listOf(seconds / 3600 to "hr", seconds % 3600 / 60 to "min", seconds % 60 to "sec").filter { it.first > 0 }
    toast("Timer set: " + parts.joinToString(" ") { "${it.first} ${it.second}" })
} catch (_: ActivityNotFoundException) {
    toast("No clock app to run the timer")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        C.dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        enableEdgeToEdge()
        setContent { AppTheme { Root() } }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Things shared into the app: links, text messages, photos of a recipe card. */
    private fun handle(i: Intent) {
        val images = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        if (images.isNotEmpty() && i.type.orEmpty().startsWith("image")) importImages(this, images)
        else importText(i.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Root() {
        // Created on first visit to the Browser tab: starting WebView costs launch time.
        val web = remember { lazy { createWebView(this) } }
        BackHandler(Nav.photo != null || Nav.draft != null || Nav.recipe != null || Nav.tab != Tab.Recipes) {
            when {
                Nav.photo != null -> Nav.photo = null
                Nav.tab == Tab.Browser && !Web.home && Web.draft != null && Web.expanded -> Web.expanded = false
                Nav.tab == Tab.Browser && !Web.home -> browserBack(web.value)
                Nav.tab != Tab.Recipes -> Nav.tab = Tab.Recipes
                Nav.draft != null -> Nav.closeDraft()
                else -> Nav.recipe = null
            }
        }
        Box(Modifier.fillMaxSize().background(C.bg)) {
            // Edge-to-edge: the window doesn't shrink for the keyboard, so every screen ends above it here.
            Column(Modifier.fillMaxSize().imePadding()) {
                Box(Modifier.weight(1f)) {
                    when (Nav.tab) {
                        Tab.Recipes -> RecipesTab()
                        Tab.Browser -> BrowserScreen(web.value)
                        Tab.Settings -> SettingsScreen()
                    }
                }
                // Reviewing a recipe under a page needs all the height it can get.
                if (!WindowInsets.isImeVisible && !(Nav.tab == Tab.Browser && !Web.home && Web.draft != null)) TabBar()
            }
            AnimatedVisibility(Nav.photo != null, enter = fadeIn(), exit = fadeOut()) {
                rememberLast(Nav.photo)?.let { PhotoOverlay(it) }
            }
            Nav.busy?.let { Busy(it) }
        }
    }
}

@Composable
private fun Busy(text: String) = Box(
    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).clickable(remember { MutableInteractionSource() }, null) {},
    contentAlignment = Alignment.Center,
) {
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).background(C.card).padding(horizontal = 28.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = C.tint, modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(12.dp))
        Text(text, fontSize = 15.sp, color = C.label)
    }
}

@Composable
private fun TabBar() = Column(Modifier.fillMaxWidth().background(C.bar)) {
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(C.separator))
    Row(Modifier.fillMaxWidth().navigationBarsPadding().height(54.dp)) {
        TabItem(Tab.Recipes, "Recipes", Icons.AutoMirrored.Filled.MenuBook)
        TabItem(Tab.Browser, "Browser", Icons.Filled.Explore)
        TabItem(Tab.Settings, "Settings", Icons.Filled.Settings)
    }
}

@Composable
private fun RowScope.TabItem(tab: Tab, label: String, icon: ImageVector) {
    val selected = Nav.tab == tab
    val tint = if (selected) C.tint else C.secondary
    Column(
        Modifier.weight(1f).fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) {
            // Tapping the current tab pops back to its root, like iOS.
            if (selected && tab == Tab.Recipes) { Nav.closeDraft(); Nav.recipe = null }
            Nav.tab = tab
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(26.dp))
        Text(label, fontSize = 10.sp, color = tint)
    }
}

/** Apps you can move over from, and where each one's export is. */
private val MIGRATE = listOf(
    "Paprika" to "Settings › Export Recipes (.paprikarecipes)",
    "Mela" to "select recipes › Share › Export (.melarecipes)",
    "Nextcloud Cookbook" to "zip the Recipes folder from Nextcloud Files",
    "Other apps (schema.org JSON)" to "a .json recipe, or a .zip of them",
)

@Composable
private fun Storage() {
    val ctx = LocalContext.current
    var sizes by remember { mutableStateOf<List<Pair<Recipe, Long>>?>(null) }
    LaunchedEffect(Unit) { sizes = withContext(Dispatchers.IO) { Store.sizes() } } // fresh each time Settings opens
    fun size(b: Long) = android.text.format.Formatter.formatShortFileSize(ctx, b)
    var all by remember { mutableStateOf(false) }
    SectionHeader("Storage")
    Group {
        val s = sizes
        Cell("Recipes and photos", s?.let { size(it.sumOf { p -> p.second }) } ?: "…")
        s?.sortedByDescending { it.second }?.take(if (all) s.size else 5)?.forEach { (r, b) ->
            Hairline()
            Cell(r.name.ifBlank { "Untitled" }, size(b), subtitle = listOfNotNull(
                "${r.photos.size} original${if (r.photos.size == 1) "" else "s"}".takeIf { r.photos.isNotEmpty() },
                "${r.history.sumOf { it.photos.size }} cooking photos".takeIf { r.history.any { it.photos.isNotEmpty() } },
            ).joinToString(" · ").ifEmpty { null }) { Nav.show(r) }
        }
        if (s != null && s.size > 5) { Hairline(); Cell(if (all) "Show Fewer" else "Show All ${s.size}", color = C.tint) { all = !all } }
    }
    Footnote("Kept on this phone only, largest first. Scanned originals take the most room: tap a recipe, then remove photos you don't need in its editor or under History.")
}

@Composable
private fun SettingsScreen() {
    val ctx = LocalContext.current
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        Nav.busy = "Importing…"
        App.scope.launch {
            val n = runCatching { Store.importFile(ctx, uri) }
            Nav.busy = null
            toast(n.fold({ "Imported $it recipes" }, { "Import failed: ${it.message}" }))
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        Nav.busy = "Exporting…"
        App.scope.launch {
            val r = runCatching { Store.exportBackup(ctx, uri) }
            Nav.busy = null
            toast(r.fold({ "Exported ${Store.recipes.size} recipes" }, { "Export failed: ${it.message}" }))
        }
    }
    Page("Settings") {
        item {
            SectionHeader("Backup")
            Group {
                Cell("Export Backup", chevron = true) {
                    exporter.launch("Recipes Backup ${java.time.LocalDate.now()}.zip")
                }
                Hairline()
                // One importer for everything: it tells the formats apart by what's inside the file.
                Cell("Restore from Backup", chevron = true) { importer.launch(arrayOf("*/*")) }
            }
            Footnote(
                "A backup is a .zip with a folder per recipe: recipe.json plus its photos, originals and cooking-history pictures. " +
                    "Restoring a backup replaces those recipes here and leaves any others alone, so restoring twice doesn't duplicate them.",
            )
            Storage()
            SectionHeader("Migrate")
            Group {
                MIGRATE.forEachIndexed { i, (app, _) ->
                    if (i > 0) Hairline()
                    Cell(app, chevron = true) { importer.launch(arrayOf("*/*")) }
                }
            }
            Footnote("Export from your old app, then pick the file here.\n" + MIGRATE.joinToString("\n") { (app, how) -> "$app: $how" })
            SectionHeader("Browser")
            Group {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Block Ads", fontSize = 17.sp, modifier = Modifier.weight(1f))
                    androidx.compose.material3.Switch(
                        Prefs.blockAds, Prefs::updateBlockAds,
                        colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = C.tint),
                    )
                }
            }
            Footnote("Blocks the ad networks recipe sites use. Turn off if a page doesn't load right; reload the page after switching.")
            SectionHeader("Adding recipes")
            Group {
                Text(
                    "• Browser tab: open any recipe page, tap Review Recipe when it lights up.\n" +
                        "• From any app: Share a link, a text message, or photos of a recipe card to Recipes.\n" +
                        "• Recipes › + : scan photos, paste text, or type one in.",
                    fontSize = 15.sp, color = C.label, lineHeight = 21.sp, modifier = Modifier.padding(16.dp),
                )
            }
            SectionHeader("About")
            Group { Cell("Recipes", "${Store.recipes.size}") }
        }
    }
}
