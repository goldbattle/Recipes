package com.aria.recipes

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
private const val HOME = "file:///android_asset/start.html"

/** Browser state that outlives the screen (the WebView itself lives as long as the activity). */
object Web {
    var url by mutableStateOf("")
    var progress by mutableIntStateOf(100)
    /** Recipe detected on the current page, ready to save with one tap. */
    var found by mutableStateOf<Recipe?>(null)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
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
    loadUrl(Web.url.ifEmpty { HOME })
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

private fun save(r: Recipe) {
    Nav.busy = "Saving…"
    App.scope.launch {
        val withPhoto = Store.withPhoto(r)
        Store.save(withPhoto)
        Nav.busy = null
        toast("Saved “${r.name}”")
    }
}

private fun clip(web: WebView) = web.evaluateJavascript(CLIP_JS) { res ->
    val j = jsResult(res) ?: return@evaluateJavascript toast("Couldn't read this page")
    val url = web.url.orEmpty()
    val parsed = parseText(j.optString("text"))
    val title = j.optString("title").split(" - ", " | ", " – ").first().trim()
    Nav.tab = Tab.Recipes
    Nav.draft = parsed.copy(name = if (j.optBoolean("sel") && parsed.name.isNotBlank()) parsed.name else title, sourceUrl = url, source = host(url))
}

@Composable
fun BrowserScreen(web: WebView) {
    LaunchedEffect(Nav.browse) {
        Nav.browse?.let { web.loadUrl(it); Nav.browse = null }
    }
    var text by remember(Web.url) { mutableStateOf(Web.url) }
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding()) {
        // Everything on one row at the top, so the page gets the height.
        Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.Filled.ChevronLeft, "Back", Web.canBack) { web.goBack() }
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
                    DropdownMenuItem({ Text("Home") }, { menu = false; web.loadUrl(HOME) }, trailingIcon = { Icon(Icons.Filled.Home, null) })
                    DropdownMenuItem({ Text("Clip Page") }, { menu = false; clip(web) }, trailingIcon = { Icon(Icons.Filled.ContentCut, null) })
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (Web.progress < 100) Box(Modifier.fillMaxWidth(Web.progress / 100f).fillMaxHeight().background(C.tint))
        }
        AndroidView({ web.also { (it.parent as? ViewGroup)?.removeView(it) } }, Modifier.weight(1f).fillMaxWidth())
        // Bottom bar only once the page has a recipe.
        val found = Web.found
        val saved = found?.let { Store.byUrl(it.sourceUrl) } ?: Store.byUrl(Web.url)
        AnimatedVisibility(found != null || saved != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(C.separator))
                Box(Modifier.fillMaxWidth().background(C.bar).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                    if (saved != null) Button("Saved ✓ Open", filled = false) { Nav.show(saved) }
                    else Button("Save Recipe") { found?.let(::save) }
                }
            }
        }
    }
}
