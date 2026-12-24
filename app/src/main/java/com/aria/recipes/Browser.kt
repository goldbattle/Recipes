package com.aria.recipes

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.net.URLEncoder

/** Built-in start page: a recipe search and a list of popular recipe sites. */
/** Sites on the start page, for finding something new. */
private val SITES = listOf(
    "Allrecipes" to "allrecipes.com", "Serious Eats" to "seriouseats.com", "BBC Good Food" to "bbcgoodfood.com",
    "RecipeTin Eats" to "recipetineats.com", "Budget Bytes" to "budgetbytes.com", "Simply Recipes" to "simplyrecipes.com",
    "King Arthur Baking" to "kingarthurbaking.com/recipes", "Sally's Baking Addiction" to "sallysbakingaddiction.com",
    "Smitten Kitchen" to "smittenkitchen.com", "Love and Lemons" to "loveandlemons.com", "Minimalist Baker" to "minimalistbaker.com",
    "The Kitchn" to "thekitchn.com", "Food52" to "food52.com/recipes", "Epicurious" to "epicurious.com",
    "Food Network" to "foodnetwork.com/recipes",
)

/** Browser state that outlives the screen (the WebView itself lives as long as the activity). */
object Web {
    /** Showing the start page (search and sites) instead of the web page. */
    var home by mutableStateOf(true)
    /** Next page load starts a new history (it was opened from the start page). */
    var fresh = false
    var url by mutableStateOf("")
    var progress by mutableIntStateOf(100)
    /** Recipe detected on the current page, ready to save with one tap. */
    var found by mutableStateOf<Recipe?>(null)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
    /** Recipe being reviewed under the page before it's saved; null = not reviewing. */
    var draft by mutableStateOf<Recipe?>(null)
    /** Review panel open at half height (false = just its title bar, so the page gets the room). */
    var expanded by mutableStateOf(true)
    /** Picture you pressed and held on the page, waiting for "use as photo". */
    var image by mutableStateOf<String?>(null)
    /** Asking whether to save the review before going to the start page. */
    var leaving by mutableStateOf(false)
}

/** Collects JSON-LD blocks, plus a synthetic one from schema.org microdata for older sites. */
private const val DETECT_JS = """(function(){
  var ld=[].map.call(document.querySelectorAll('script[type="application/ld+json"]'),function(s){return s.textContent});
  var q=function(sel){return [].map.call(document.querySelectorAll(sel),function(e){return (e.innerText||e.content||'').trim()}).filter(Boolean)};
  var add=function(name,ing,dir,img,yld){ing=q(ing);if(!ing.length)return;img=document.querySelector(img);
    ld.push(JSON.stringify({'@type':'Recipe',name:q(name)[0]||document.title,recipeIngredient:ing,recipeInstructions:q(dir),
      recipeYield:q(yld)[0]||'',image:img?(img.src||img.content||''):''}));};
  add('[itemprop=name]','[itemprop=recipeIngredient],[itemprop=ingredients]','[itemprop=recipeInstructions]','[itemprop=image]','[itemprop=recipeYield]');
  // Print pages of the common recipe plugins carry no JSON-LD: WP Recipe Maker, Tasty Recipes, Mediavine Create.
  add('.wprm-recipe-name','.wprm-recipe-ingredient','.wprm-recipe-instruction-text','.wprm-recipe-image img','.wprm-recipe-servings-container');
  add('.tasty-recipes-title,.tasty-recipes h2','.tasty-recipes-ingredients li','.tasty-recipes-instructions li','.tasty-recipes-image img','.tasty-recipes-yield');
  add('.mv-create-title','.mv-create-ingredients li','.mv-create-instructions li','.mv-create-image img','.mv-create-yield');
  var og=document.querySelector('meta[property="og:image"]');
  return JSON.stringify({ld:ld,image:og?og.content:''});
})()"""

/** The selected text if you selected some, else the whole page. */
private const val CLIP_JS = """(function(){
  var s=String(window.getSelection()); var sel=s.length>40;
  return JSON.stringify({sel:sel,text:(sel?s:document.body.innerText).slice(0,60000),title:document.title});
})()"""

// ponytail: hand-picked ad networks recipe sites use; swap for a downloaded EasyList/hosts file if ads slip through.
private val AD_HOSTS = setOf(
    "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "googletagservices.com",
    "google-analytics.com", "googletagmanager.com", "amazon-adsystem.com", "adnxs.com", "rubiconproject.com",
    "pubmatic.com", "openx.net", "criteo.com", "criteo.net", "taboola.com", "outbrain.com", "moatads.com",
    "scorecardresearch.com", "quantserve.com", "mediavine.com", "adthrive.com", "raptive.com", "ezoic.net", "ezoic.com",
    "ezodn.com", "33across.com", "sharethrough.com", "teads.tv", "yieldmo.com", "indexww.com", "casalemedia.com",
    "smartadserver.com", "adsrvr.org", "lijit.com", "sovrn.com", "triplelift.com", "gumgum.com", "media.net",
    "advertising.com", "yahoo-mbcs.com", "connatix.com", "primis.tech", "springserve.com", "aniview.com",
    "jwpltx.com", "adform.net", "bidswitch.net", "3lift.com", "kargo.com", "freestar.com", "pub.network",
    "adlightning.com", "confiant-integrations.net", "zergnet.com", "revcontent.com", "mgid.com", "nativo.com",
)

private fun isAd(host: String?): Boolean {
    var h = host ?: return false
    while ('.' in h) {
        if (h in AD_HOSTS) return true
        h = h.substringAfter('.')
    }
    return false
}

/** evaluateJavascript hands back the JSON encoding of the returned string. */
private fun jsResult(res: String?) = runCatching { JSONObject(JSONTokener(res).nextValue() as String) }.getOrNull()

@SuppressLint("SetJavaScriptEnabled")
fun createWebView(ctx: Context) = WebView(ctx).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    webViewClient = object : WebViewClient() {
        // intent:, market: and other app links would only show an error page
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme !in setOf("http", "https")

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            if (Prefs.blockAds && isAd(request.url.host)) WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            Web.url = url
            Web.found = null
        }

        override fun onPageFinished(view: WebView, url: String) = detect(view)

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            // Opened from the start page: start a fresh history, so Back leads back to the start page.
            if (Web.fresh && url != "about:blank") { view.clearHistory(); Web.fresh = false }
            if (!sameUrl(url, Web.url)) Web.found = null
            Web.url = url
            Web.canBack = view.canGoBack()
            Web.canForward = view.canGoForward()
            detect(view)
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, p: Int) {
            Web.progress = p
            if (p == 100) detect(view)
        }
    }
    // Press and hold a picture on the page to use it for the recipe.
    setOnLongClickListener {
        val hit = hitTestResult
        if (hit.type != WebView.HitTestResult.IMAGE_TYPE && hit.type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) return@setOnLongClickListener false
        requestImageRef(Handler(Looper.getMainLooper()) { m ->
            (m.data.getString("url") ?: hit.extra)?.takeIf { it.startsWith("http") }?.let { Web.image = it }
            true
        }.obtainMessage())
        true
    }
    if (Web.url.isNotEmpty()) loadUrl(Web.url)
}

/** Leaves the start page for [url]; a review left on the last page goes with it. */
private fun go(web: WebView, url: String) {
    discard()
    Web.home = false
    Web.fresh = true
    web.loadUrl(url)
}

/** Same page for going back: bot checks and redirects add entries that differ only by tracking parameters. */
fun pageKey(url: String): String {
    val u = url.substringBefore('#')
    val q = u.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !it.startsWith("__cf") }
    return u.substringBefore('?') + if (q.isEmpty()) "" else "?" + q.joinToString("&")
}

/**
 * Back button and gesture: to the previous *different* page, skipping entries that would just bounce
 * forward again (a bot check, a redirect); with none, back to the start page.
 */
fun browserBack(web: WebView) {
    val list = web.copyBackForwardList()
    val cur = list.currentItem?.url?.let(::pageKey)
    val to = (list.currentIndex - 1 downTo 0).firstOrNull { i -> !sameUrl(pageKey(list.getItemAtIndex(i).url), cur.orEmpty()) }
    if (to != null) web.goBackOrForward(to - list.currentIndex) else goHome()
}

/** To the start page, first asking about a review that hasn't been saved. */
private fun goHome() { if (Web.draft != null) Web.leaving = true else Web.home = true }

private fun saveDraft() {
    val r = Web.draft ?: return
    val saved = r.copy(name = r.name.trim().ifBlank { "Untitled Recipe" })
    Store.save(saved)
    Web.draft = null
    toast("Saved “${saved.name}”")
}

private fun detect(v: WebView) {
    val at = v.url ?: return
    v.evaluateJavascript(DETECT_JS) { res ->
        val j = jsResult(res) ?: return@evaluateJavascript
        if (v.url != at) return@evaluateJavascript
        val blocks = j.optJSONArray("ld")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        recipeFromLd(blocks, at, j.optString("image"))?.let { Web.found = it }
    }
}

private fun toUrl(t: String): String {
    val s = t.trim()
    return when {
        s.startsWith("http://") || s.startsWith("https://") -> s
        ' ' !in s && '.' in s -> "https://$s"
        else -> "https://www.google.com/search?q=" + URLEncoder.encode(s, "UTF-8")
    }
}

private fun clip(web: WebView) = web.evaluateJavascript(CLIP_JS) { res ->
    val j = jsResult(res) ?: return@evaluateJavascript toast("Couldn't read this page")
    val url = web.url.orEmpty()
    val parsed = parseText(j.optString("text"))
    val title = j.optString("title").split(" - ", " | ", " – ").first().trim()
    discard()
    Web.draft = withCategories(parsed.copy(name = if (j.optBoolean("sel") && parsed.name.isNotBlank()) parsed.name else title, sourceUrl = url, source = host(url)))
    Web.expanded = true
}

/** Opens the review panel with what was detected on the page (or a blank recipe for this page). */
private fun review(web: WebView): Recipe {
    Web.draft?.let { return it }
    val url = web.url.orEmpty()
    val r = withCategories(Web.found ?: Recipe(name = web.title.orEmpty(), sourceUrl = url, source = host(url)))
    Web.draft = r
    Web.expanded = true
    App.scope.launch {
        val p = Store.withPhoto(r).photo
        Web.draft?.takeIf { it.id == r.id && it.photo.isEmpty() }?.let { Web.draft = it.copy(photo = p) }
    }
    return r
}

private fun discard() {
    Web.draft?.let { Store.cleanup(it.id) } // never saved, so its folder goes
    Web.draft = null
}

private fun usePicture(web: WebView, url: String, original: Boolean) {
    val id = review(web).id
    Nav.busy = "Getting picture…"
    App.scope.launch {
        val name = runCatching { withContext(Dispatchers.IO) { Store.download(url, Store.dir(id)) } }.getOrNull()
        Nav.busy = null
        val d = Web.draft?.takeIf { it.id == id }
        when {
            name == null -> toast("Couldn't get that picture")
            d != null -> Web.draft = if (original) d.copy(photos = d.photos + name) else d.copy(photo = name)
        }
    }
}

/** Whatever you've selected on the page, for filling in a section by hand. */
private fun selection(web: WebView, use: (String) -> Unit) = web.evaluateJavascript("String(window.getSelection())") { res ->
    val s = runCatching { JSONTokener(res).nextValue() as String }.getOrNull()?.trim().orEmpty()
    if (s.isEmpty()) toast("First select text on the page: press and hold, then drag") else use(s)
}

private fun lines(s: String) = s.lines().map { it.trim().trimStart('•', '-', '*', '▢', '☐').trim() }.filter { it.isNotEmpty() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowserScreen(web: WebView) {
    LaunchedEffect(Nav.browse) {
        Nav.browse?.let { go(web, it); Nav.browse = null }
    }
    if (Web.home) return StartPage(web)
    var text by remember(Web.url) { mutableStateOf(Web.url) }
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding()) {
        // Everything on one row at the top, so the page gets the height.
        Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // On the first page, Back returns to the start page.
            IconAction(Icons.Filled.ChevronLeft, "Back") { browserBack(web) }
            IconAction(Icons.Filled.ChevronRight, "Forward", Web.canForward) { web.goForward() }
            SearchField(
                text, "Search or enter website", { text = it }, Modifier.weight(1f),
                icon = if (Web.url.startsWith("https")) Icons.Filled.Lock else Icons.Filled.Search,
                ime = ImeAction.Go, display = host(Web.url).ifEmpty { null },
                onSubmit = { web.loadUrl(toUrl(text)) },
            )
            Box {
                IconAction(Icons.Filled.MoreVert, "More") { menu = true }
                DropdownMenu(menu, { menu = false }, containerColor = C.card) {
                    DropdownMenuItem({ Text("Reload") }, { menu = false; web.reload() }, trailingIcon = { Icon(Icons.Filled.Refresh, null) })
                    DropdownMenuItem({ Text("Home") }, { menu = false; goHome() }, trailingIcon = { Icon(Icons.Filled.Home, null) })
                    DropdownMenuItem({ Text("Clip Page") }, { menu = false; clip(web) }, trailingIcon = { Icon(Icons.Filled.ContentCut, null) })
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (Web.progress < 100) Box(Modifier.fillMaxWidth(Web.progress / 100f).fillMaxHeight().background(C.tint))
        }
        AndroidView({ web.also { (it.parent as? ViewGroup)?.removeView(it) } }, Modifier.weight(1f).fillMaxWidth())
        val draft = Web.draft
        // Typing in the review: give it most of what the keyboard leaves, the page keeps a strip.
        if (draft != null) Review(web, draft, if (Web.expanded) Modifier.weight(if (WindowInsets.isImeVisible) 3f else 1.25f) else Modifier)
        else {
            // Bottom bar only once the page has a recipe.
            val found = Web.found
            val saved = found?.let { Store.byUrl(it.sourceUrl) } ?: Store.byUrl(Web.url)
            AnimatedVisibility(found != null || saved != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column {
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(C.separator))
                    Box(Modifier.fillMaxWidth().background(C.bar).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                        if (saved != null) Button("Saved ✓ Open", filled = false) { Nav.show(saved) }
                        else Button("Review Recipe") { review(web) }
                    }
                }
            }
        }
    }
    if (Web.leaving) {
        fun leave(keep: Boolean) { if (keep) saveDraft() else discard(); Web.leaving = false; Web.home = true }
        AlertDialog(
            onDismissRequest = { Web.leaving = false },
            title = { Text("Save this recipe?") },
            text = { Text("“${Web.draft?.name?.ifBlank { null } ?: "New Recipe"}” hasn't been saved yet.") },
            confirmButton = {
                Row {
                    TextButton({ leave(false) }) { Text("Discard", color = C.red) }
                    TextButton({ leave(true) }) { Text("Save", color = C.tint, fontWeight = FontWeight.SemiBold) }
                }
            },
            dismissButton = { TextButton({ Web.leaving = false }) { Text("Cancel", color = C.tint) } },
            containerColor = C.card,
        )
    }
    Web.image?.let { url ->
        AlertDialog(
            onDismissRequest = { Web.image = null },
            title = { Text("Use this picture") },
            text = {
                Column {
                    TextButton({ Web.image = null; usePicture(web, url, original = false) }) { Text("As the Recipe Photo", color = C.tint) }
                    TextButton({ Web.image = null; usePicture(web, url, original = true) }) { Text("Add to Original Photos", color = C.tint) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton({ Web.image = null }) { Text("Cancel", color = C.tint) } },
            containerColor = C.card,
        )
    }
}

/**
 * Sites your recipes came from with how many each, the one you added or cooked from most recently
 * first, so the start page follows what you actually use.
 */
/** "Www.Example.com" and "example.com" are the same site. */
fun site(source: String) = source.trim().lowercase().removePrefix("www.")

fun recentSites(recipes: List<Recipe>, max: Int = 8): List<Pair<String, Int>> {
    fun added(r: Recipe) = runCatching {
        java.time.LocalDateTime.parse(r.created, Recipe.STAMP).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrDefault(0L)
    return recipes.filter { '.' in it.source }.groupBy { site(it.source) }.entries
        .sortedByDescending { (_, rs) -> rs.maxOf { maxOf(it.cooked, added(it)) } }
        .take(max).map { (site, rs) -> site to rs.size }
}

/** Browser tab's front page, styled like the rest of the app: search, your sites, popular sites. */
@Composable
private fun StartPage(web: WebView) {
    var query by rememberSaveable { mutableStateOf("") }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    val hidden = Prefs.hiddenSites
    if (hidden.isEmpty()) showHidden = false
    val yours by remember { derivedStateOf { recentSites(Store.recipes.filter { site(it.source) !in Prefs.hiddenSites }) } }
    // Popular ones you already use are in Your Sites.
    val popular = SITES.filter { (_, s) -> s !in hidden && yours.none { it.first == s.substringBefore('/') } }
    fun hide(site: String) = Prefs.updateHiddenSites(hidden + site)
    Page("Find a Recipe") {
        item("search") {
            SearchField(query, "Search recipes or enter a website", { query = it }, onSubmit = {
                val q = query.trim()
                // A plain search is for recipes, so say so; a website goes straight there.
                if (q.isNotEmpty()) go(web, toUrl(if (' ' in q || '.' !in q) (if ("recipe" in q.lowercase()) q else "$q recipe") else q))
            })
            Footnote("Open any recipe page and a Review Recipe button appears at the bottom.")
        }
        if (Web.url.isNotEmpty()) item("last") {
            SectionHeader("Last Page")
            // "Banana Bread - Site.com" → "Banana Bread": the site is on the line below.
            val title = web.title.orEmpty().split(" - ", " | ", " – ").first().trim().ifEmpty { host(Web.url) }
            Group { Cell(title, chevron = true, subtitle = host(Web.url)) { Web.home = false } }
        }
        if (yours.isNotEmpty()) item("yours") {
            SectionHeader("Your Sites")
            Group {
                yours.forEachIndexed { i, (site, n) ->
                    if (i > 0) Hairline()
                    key(site) {
                        Swipeable({ hide(site) }) { Cell(site, if (n == 1) "1 recipe" else "$n recipes", chevron = true) { go(web, "https://$site") } }
                    }
                }
            }
            Footnote("Where your recipes come from, most recently added or cooked first. Swipe one away to hide it.")
        }
        if (popular.isNotEmpty()) item("sites") {
            SectionHeader("Popular Sites")
            Group {
                popular.forEachIndexed { i, (name, site) ->
                    if (i > 0) Hairline()
                    key(site) { Swipeable({ hide(site) }) { Cell(name, chevron = true) { go(web, "https://$site") } } }
                }
            }
        }
        if (hidden.isNotEmpty()) item("hidden") {
            Group(Modifier.padding(top = 24.dp)) {
                val n = "${hidden.size} Hidden ${if (hidden.size == 1) "Site" else "Sites"}"
                Cell(if (showHidden) "Done" else "Show $n", color = C.tint) { showHidden = !showHidden }
                // Swipe one back if it was hidden by accident.
                if (showHidden) hidden.sorted().forEach { site ->
                    Hairline()
                    key(site) {
                        Swipeable({ Prefs.updateHiddenSites(Prefs.hiddenSites - site) }, "Show", Color(0xFF34C759)) {
                            Cell(SITES.firstOrNull { it.second == site }?.first ?: site, color = C.secondary)
                        }
                    }
                }
            }
            if (showHidden) Footnote("Swipe a site to put it back on the list.")
        }
    }
}

/** A row you can swipe left for an action (hide, or show again), with the action's label behind it like iOS. */
@Composable
private fun Swipeable(onSwipe: () -> Unit, label: String = "Hide", color: Color = Color(0xFFFF3B30), content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    LaunchedEffect(state.currentValue) { if (state.currentValue == SwipeToDismissBoxValue.EndToStart) onSwipe() }
    SwipeToDismissBox(
        state, enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(Modifier.fillMaxSize().background(color).padding(end = 20.dp), contentAlignment = Alignment.CenterEnd) {
                Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        },
    ) { Box(Modifier.background(C.card)) { content() } }
}

/** The detected recipe, editable under the live page: fix fields, pull in selected text or pictures, then save or discard. */
@Composable
private fun Review(web: WebView, r: Recipe, modifier: Modifier) = Column(modifier.fillMaxWidth().background(C.bg).navigationBarsPadding()) {
    fun set(change: Recipe.() -> Recipe) { Web.draft = Web.draft?.change() }
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(C.separator))
    Row(Modifier.fillMaxWidth().background(C.bar).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        TextAction("Discard", color = C.red) { discard() }
        Row(Modifier.weight(1f).clickable { Web.expanded = !Web.expanded }.padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(r.name.ifBlank { "New Recipe" }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(if (Web.expanded) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess, if (Web.expanded) "Shrink" else "Expand", tint = C.secondary)
        }
        TextAction("Save", bold = true) { saveDraft() }
    }
    if (Web.expanded) LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item("photos") {
            LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                items(listOf(r.photo).filter { it.isNotEmpty() } + r.photos, key = { it }) { n ->
                    Box {
                        Thumb(Store.file(r, n), Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).clickable { Nav.photo = Store.file(r, n) })
                        Icon(Icons.Filled.Cancel, "Remove", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(22.dp)
                            .clickable { set { if (n == photo) copy(photo = "") else copy(photos = photos - n) } })
                    }
                }
                item("hint") {
                    Text("Press and hold a picture on the page to add it.", fontSize = 13.sp, color = C.secondary, modifier = Modifier.width(170.dp))
                }
            }
        }
        item("fields") {
            Group(Modifier.padding(top = 12.dp)) {
                FieldCell("Name", r.name, "Required") { set { copy(name = it) } }
                Hairline()
                FieldCell("Servings", r.servings, "4 servings") { set { copy(servings = it) } }
                Hairline()
                FieldCell("Total time", r.totalTime, "45 mins") { set { copy(totalTime = it) } }
            }
            Footnote("Press and hold text on the page to select it, then tap “Use Selection” on a section.")
        }
        item("ingredients") {
            Section("Ingredients", web) { s -> set { copy(ingredients = lines(s).joinToString("\n") { prettyAmount(it) }) } }
            Group { TextArea(r.ingredients, "2 cups flour\n1 tsp salt", 100.dp) { set { copy(ingredients = it) } } }
        }
        item("directions") {
            Section("Directions", web) { s -> set { copy(directions = lines(s).joinToString("\n\n")) } }
            Group { TextArea(r.directions, "Mix the flour and salt…", 120.dp) { set { copy(directions = it) } } }
        }
        item("notes") {
            Section("Notes", web) { s -> set { copy(notes = s) } }
            Group { TextArea(r.notes, "Optional", 56.dp) { set { copy(notes = it) } } }
        }
        item("more") {
            Spacer(Modifier.height(20.dp))
            Group {
                Cell("More Fields…", chevron = true) {
                    // Categories, times, description, nutrition: the full editor, still unsaved.
                    Nav.draft = r
                    Web.draft = null
                    Nav.tab = Tab.Recipes
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, web: WebView, use: (String) -> Unit) =
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f)) { SectionHeader(title) }
        Text("Use Selection", color = C.tint, fontSize = 15.sp, modifier = Modifier.clickable { selection(web, use) }.padding(horizontal = 4.dp, vertical = 7.dp))
    }
