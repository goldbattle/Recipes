package com.aria.recipes

import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.mutableStateListOf
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RecipesTab() {
    val depth = when {
        Nav.draft != null -> 2
        Nav.recipe != null -> 1
        else -> 0
    }
    Stack(depth) { d ->
        when (d) {
            0 -> RecipeList()
            1 -> rememberLast(Store[Nav.recipe])?.let { RecipeDetail(it) }
            else -> rememberLast(Nav.draft)?.let { RecipeEdit(it) }
        }
    }
}

// ---------- List ----------


@Composable
private fun RecipeList() {
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val scan = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) {
        if (it.isNotEmpty()) importImages(ctx, it)
    }
    // Camera: one picture per page (front and back of a card), then read them all together.
    val shots = remember { mutableStateListOf<android.net.Uri>() }
    var askMore by remember { mutableStateOf(false) }
    val camera = rememberCamera { uri -> if (uri != null) shots += uri; askMore = shots.isNotEmpty() }
    if (askMore) androidx.compose.material3.AlertDialog(
        onDismissRequest = {},
        title = { Text(if (shots.size == 1) "1 page" else "${shots.size} pages") },
        text = { Text("Is there more, like the back of the card or the next page?") },
        confirmButton = {
            androidx.compose.material3.TextButton({ askMore = false; importImages(ctx, shots.toList()); shots.clear() }) {
                Text("Read Recipe", color = C.tint, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { androidx.compose.material3.TextButton({ askMore = false; camera() }) { Text("Take Another", color = C.tint) } },
        containerColor = C.card,
    )
    val categories by remember { derivedStateOf { Store.recipes.flatMap { it.categories }.distinct().sortedBy { it.lowercase() } } }
    val shown by remember {
        derivedStateOf {
            val q = query.trim()
            Store.recipes.filter { r ->
                (category.isEmpty() || category in r.categories) &&
                    (q.isEmpty() || r.name.contains(q, true) || r.ingredients.contains(q, true) ||
                        r.source.contains(q, true) || r.categories.any { it.contains(q, true) })
            }.let { list ->
                when (Prefs.sort) { // Store keeps A–Z order
                    Sort.Name -> list
                    Sort.Rating -> list.sortedByDescending { it.rating }
                    Sort.Recent -> list.sortedWith(compareByDescending<Recipe> { it.cooked }.thenByDescending { it.created })
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().background(C.plain).statusBarsPadding()) {
        NavBar {
            Box {
                var sortMenu by remember { mutableStateOf(false) }
                IconAction(Icons.AutoMirrored.Filled.Sort, "Sort") { sortMenu = true }
                DropdownMenu(sortMenu, { sortMenu = false }, containerColor = C.card) {
                    Sort.entries.forEach { s ->
                        DropdownMenuItem({ Text(s.label) }, { sortMenu = false; Prefs.updateSort(s) },
                            trailingIcon = { if (Prefs.sort == s) Icon(Icons.Filled.Check, null, tint = C.tint) })
                    }
                }
            }
            Box {
                IconAction(Icons.Filled.Add, "Add recipe") { menu = true }
                DropdownMenu(menu, { menu = false }, containerColor = C.card) {
                    fun go(action: () -> Unit) { menu = false; action() }
                    DropdownMenuItem({ Text("New Recipe") }, { go { Nav.draft = Recipe() } },
                        trailingIcon = { Icon(Icons.Filled.Edit, null) })
                    DropdownMenuItem({ Text("Scan with Camera") }, { go { shots.clear(); camera() } },
                        trailingIcon = { Icon(Icons.Filled.DocumentScanner, null) })
                    DropdownMenuItem({ Text("Scan from Photos") }, { go { scan.launch(PickVisualMediaRequest(ImageOnly)) } },
                        trailingIcon = { Icon(Icons.Filled.PhotoLibrary, null) })
                    DropdownMenuItem({ Text("Paste Text or Link") }, { go { importText(clipboardText(ctx)) } },
                        trailingIcon = { Icon(Icons.Filled.ContentPaste, null) })
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("title") {
                Text("Recipes", fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, bottom = 8.dp))
            }
            item("search") { SearchField(query, "Search recipes and ingredients", { query = it }, Modifier.padding(horizontal = 16.dp)) }
            if (categories.isNotEmpty()) item("cats") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Chip("All", category.isEmpty()) { category = "" } }
                    items(categories) { c -> Chip(c, category == c) { category = if (category == c) "" else c } }
                }
            } else item("gap") { Spacer(Modifier.height(10.dp)) }
            if (shown.isEmpty()) item("empty") { EmptyList(Store.recipes.isEmpty()) }
            items(shown, key = { it.id }) { RecipeRow(it) }
        }
    }
}

@Composable
private fun EmptyList(noRecipes: Boolean) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 60.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(if (noRecipes) "No Recipes Yet" else "No Results", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Text(
        if (noRecipes) "Find one in the Browser, share a link or photos from any app, or bring your recipes over from another app."
        else "Nothing matches that search.",
        fontSize = 15.sp, color = C.secondary, textAlign = TextAlign.Center,
    )
    if (noRecipes) {
        Spacer(Modifier.height(20.dp))
        Button("Open Browser") { Nav.tab = Tab.Browser }
        Spacer(Modifier.height(10.dp))
        Button("Import Recipes", filled = false) { Nav.tab = Tab.Settings }
    }
}

@Composable
private fun RecipeRow(r: Recipe) {
    Row(
        Modifier.fillMaxWidth().clickable { Nav.recipe = r.id }.padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val m = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))
        if (r.photo.isNotEmpty()) Thumb(Store.file(r, r.photo), m, size = 200)
        else Box(m.background(C.placeholder), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Restaurant, null, tint = C.tertiary) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(r.name.ifBlank { "Untitled" }, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (r.rating > 0) Box(Modifier.padding(top = 3.dp)) { Stars(r.rating, 12.dp) }
            val sub = r.categories.joinToString(", ").ifBlank { r.source }
            if (sub.isNotBlank()) Text(sub, fontSize = 14.sp, color = C.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Hairline(94.dp)
}

// ---------- Detail ----------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecipeDetail(r: Recipe) {
    val view = LocalView.current
    DisposableEffect(Unit) { // you're cooking from it: don't let the screen sleep
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    // Open in the foreground for 90 s and not cooked in the last day: ask whether you're cooking it.
    var ask by remember { mutableStateOf(false) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(r.id) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            delay(90_000)
            if (r.id !in Cook.asked && Store[r.id]?.let(::cookedRecently) == null) { Cook.asked += r.id; ask = true }
        }
    }
    if (ask) androidx.compose.material3.AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text("Cooking this now?") },
        text = { Text("Add today to the cooking history of “${r.name}”.") },
        confirmButton = {
            androidx.compose.material3.TextButton({ ask = false; logCooking(r.id) }) { Text("Yes", color = C.tint, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { androidx.compose.material3.TextButton({ ask = false }) { Text("Not Now", color = C.tint) } },
        containerColor = C.card,
    )
    val takePhoto = rememberTakePhoto(r.id)
    var tab by rememberSaveable(r.id) { mutableIntStateOf(0) }
    var bigPhoto by rememberSaveable(r.id) { mutableStateOf(false) }
    val scale = Cook.scale[r.id] ?: 1.0
    val crossed = Cook.crossed[r.id].orEmpty()
    val toggle = { k: String -> Cook.crossed[r.id] = if (k in crossed) crossed - k else crossed + k }
    // Pulling down while already at the top shows the photo large.
    val pull = remember(r.photo) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 12f && source == NestedScrollSource.UserInput && r.photo.isNotEmpty()) bigPhoto = true
                return Offset.Zero
            }
        }
    }
    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding().nestedScroll(pull)) {
        NavBar({ Nav.recipe = null }, "Recipes") {
            if (crossed.isNotEmpty()) TextAction("Reset") { Cook.crossed.remove(r.id) }
            TextAction("Edit") { Nav.draft = r }
        }
        LazyColumn(
            // Swipe left/right anywhere on the page to switch tabs.
            Modifier.pointerInput(r.id) {
                var dx = 0f
                val threshold = 60.dp.toPx()
                detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                    if (dx < -threshold) tab = minOf(tab + 1, 3) else if (dx > threshold) tab = maxOf(tab - 1, 0)
                }) { _, d -> dx += d }
            },
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            if (r.photo.isNotEmpty()) item("photo") {
                val f = Store.file(r, r.photo)
                AnimatedVisibility(bigPhoto, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Thumb(f, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth().height(260.dp)
                        .clip(RoundedCornerShape(16.dp)).clickable { Nav.photo = f }, size = 1080)
                }
            }
            item("head") { Header(r, scale, bigPhoto) { bigPhoto = !bigPhoto } }
            cookedRecently(r)?.let { today -> item("today") { CookedToday(r, today, takePhoto) } }
            stickyHeader("tabs") {
                Box(Modifier.fillMaxWidth().background(C.bg).padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Segmented(listOf("Ingredients", "Directions", "Notes", "History"), tab) { tab = it }
                }
            }
            item("body") {
                AnimatedContent(
                    tab,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(250)) { it * dir } + fadeIn(tween(200))) togetherWith
                            (slideOutHorizontally(tween(250)) { -it * dir } + fadeOut(tween(150))) using SizeTransform(clip = false)
                    },
                    label = "tab",
                ) { t ->
                    when (t) {
                        0 -> Ingredients(r, scale, crossed, toggle)
                        1 -> Directions(r, crossed, toggle)
                        2 -> Notes(r)
                        else -> History(r)
                    }
                }
            }
        }
    }
}

private const val DAY = 24 * 3_600_000L

/** The history entry from the last 24 hours, if any. */
private fun cookedRecently(r: Recipe) = r.history.firstOrNull { System.currentTimeMillis() - it.time in 0 until DAY }

/** Marks [id] cooked today (reusing an entry from the last 24 h), then applies [change] to that entry. */
private fun logCooking(id: String, change: (Cooking) -> Cooking = { it }) {
    val cur = Store[id] ?: return
    val recent = cookedRecently(cur)
    val h = change((recent ?: Cooking(System.currentTimeMillis(), auto = false)).copy(auto = false))
    Store.save(cur.copy(history = (cur.history.filter { it !== recent } + h).sortedByDescending { it.time }))
}

/** Camera for today's cooking photo; a copy goes with the recipe. */
@Composable
private fun rememberTakePhoto(id: String): () -> Unit {
    val ctx = LocalContext.current
    return rememberCamera { uri ->
        if (uri != null) App.scope.launch {
            runCatching { withContext(Dispatchers.IO) { Store.importPhoto(ctx, uri, Store.dir(id), 1600) } }
                .onSuccess { name -> logCooking(id) { it.copy(photos = it.photos + name) } }
                .onFailure { toast("Couldn't add the photo") }
        }
    }
}

/**
 * The camera app. Each picture is saved to DCIM/Camera first, so it shows up in the Gallery like any other;
 * [onTaken] gets it, or null when no picture was taken.
 */
@Composable
private fun rememberCamera(onTaken: (android.net.Uri?) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pending
        pending = null
        if (uri != null && !ok) runCatching { ctx.contentResolver.delete(uri, null, null) }
        onTaken(uri?.takeIf { ok })
    }
    return {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "IMG_${System.currentTimeMillis()}.jpg")
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "DCIM/Camera")
        }
        val uri = runCatching { ctx.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull()
        if (uri == null) toast("Couldn't start the camera")
        else try { pending = uri; camera.launch(uri) } catch (_: android.content.ActivityNotFoundException) {
            ctx.contentResolver.delete(uri, null, null); pending = null; toast("No camera app")
        }
    }
}

/** One line under the title once you've cooked it today: today's photos and a camera button. */
@Composable
private fun CookedToday(r: Recipe, today: Cooking, takePhoto: () -> Unit) = Row(
    Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.Filled.CheckCircle, null, tint = C.tint, modifier = Modifier.size(16.dp))
    Text("Cooked today", fontSize = 13.sp, color = C.secondary, modifier = Modifier.padding(start = 5.dp, end = 8.dp))
    today.photos.takeLast(4).forEach { n ->
        val f = Store.file(r, n)
        Thumb(f, Modifier.padding(end = 4.dp).size(28.dp).clip(RoundedCornerShape(6.dp)).clickable { Nav.photo = f }, size = 120)
    }
    Spacer(Modifier.weight(1f))
    Row(Modifier.clip(RoundedCornerShape(14.dp)).background(C.fill).clickable(onClick = takePhoto).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.PhotoCamera, null, tint = C.tint, modifier = Modifier.size(16.dp))
        Text("Add Photo", fontSize = 13.sp, color = C.tint, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
    }
}

/** Compact: small photo beside the title, one line of times. Tap the photo to show it large. */
@Composable
private fun Header(r: Recipe, scale: Double, bigPhoto: Boolean, onPhoto: () -> Unit) = Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 2.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (r.photo.isNotEmpty() && !bigPhoto) {
            Thumb(Store.file(r, r.photo), Modifier.size(76.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onPhoto), size = 300)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(r.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Stars(r.rating, 18.dp) { Store.save(r.copy(rating = it)) }
                val source = r.source.ifBlank { host(r.sourceUrl) }
                if (source.isNotBlank()) Text(
                    source, color = if (r.sourceUrl.isNotBlank()) C.tint else C.secondary, fontSize = 14.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp).clickable(enabled = r.sourceUrl.isNotBlank()) { Nav.open(r.sourceUrl) },
                )
            }
        }
    }
    val serves = scaleLine(r.servings, scale).let { if (scale != 1.0 && it == r.servings && it.isNotBlank()) "$it ×${fmtNum(scale)}" else it }
    val meta = listOf("Prep" to r.prepTime, "Cook" to r.cookTime, "Total" to r.totalTime, "Serves" to serves).filter { it.second.isNotBlank() }
    if (meta.isNotEmpty()) Text(
        buildAnnotatedString {
            meta.forEachIndexed { i, (k, v) ->
                if (i > 0) append("   ·   ")
                append("$k ")
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = if (k == "Serves" && scale != 1.0) C.tint else C.label)) { append(v) }
            }
        },
        fontSize = 13.sp, color = C.secondary, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp),
    )
}

private val SCALES = listOf(0.5, 1.0, 1.5, 2.0, 3.0, 4.0)

@Composable
private fun Ingredients(r: Recipe, scale: Double, crossed: Set<String>, toggle: (String) -> Unit) = Column(Modifier.padding(horizontal = 16.dp)) {
    Row(Modifier.padding(start = 4.dp, top = 2.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Scale", fontSize = 15.sp, color = C.secondary, modifier = Modifier.width(52.dp))
        Segmented(listOf("½", "1", "1½", "2", "3", "4"), SCALES.indexOf(scale)) { Cook.scale[r.id] = SCALES[it] }
    }
    val lines = r.ingredients.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return@Column Footnote("No ingredients yet. Tap Edit to add them.")
    Group {
        lines.forEachIndexed { i, l ->
            if (i > 0) Hairline(if (isHeader(l)) 0.dp else 52.dp)
            if (isHeader(l)) SubHeader(l)
            else {
                val done = "i$i" in crossed
                val s = scaleLine(l, scale)
                val bold = amountRanges(s)
                Row(Modifier.fillMaxWidth().clickable { toggle("i$i") }.padding(horizontal = 16.dp, vertical = 11.dp)) {
                    Icon(if (done) Icons.Filled.CheckCircle else Icons.Outlined.Circle, null,
                        tint = if (done) C.tint else C.tertiary, modifier = Modifier.padding(top = 1.dp).size(22.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(
                        buildAnnotatedString {
                            append(s)
                            bold.forEach { addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), it.first, it.last + 1) }
                        },
                        fontSize = 17.sp, lineHeight = 23.sp, color = if (done) C.tertiary else C.label,
                        textDecoration = if (done) TextDecoration.LineThrough else null,
                    )
                }
            }
        }
    }
    Footnote(if (scale != 1.0) "Amounts scaled ×${fmtNum(scale)}. Tap an ingredient to cross it off." else "Tap an ingredient to cross it off.")
}

@Composable
private fun SubHeader(l: String) = Text(
    l.trimEnd(':').uppercase(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.secondary, letterSpacing = 0.3.sp,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp),
)

@Composable
private fun Directions(r: Recipe, crossed: Set<String>, toggle: (String) -> Unit) = Column(Modifier.padding(horizontal = 16.dp)) {
    val ctx = LocalContext.current
    val list = steps(r.directions)
    if (list.isEmpty()) return@Column Footnote("No directions yet. Tap Edit to add them.")
    val numbers = run { var n = 0; list.map { if (isHeader(it)) 0 else ++n } }
    // The step you're on: the first one not crossed off.
    val current = list.indices.firstOrNull { numbers[it] > 0 && "d$it" !in crossed }
    Group {
        list.forEachIndexed { i, s ->
            if (i > 0) Hairline(if (isHeader(s)) 0.dp else 52.dp)
            if (isHeader(s)) SubHeader(s)
            else {
                val done = "d$i" in crossed
                Row(
                    Modifier.fillMaxWidth().background(if (i == current && crossed.isNotEmpty()) C.highlight else Color.Transparent)
                        .clickable { toggle("d$i") }.padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text("${numbers[i]}", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (done) C.tertiary else C.tint,
                        modifier = Modifier.width(36.dp))
                    Text(
                        withTimers(s, r.name, ctx), fontSize = 17.sp, lineHeight = 25.sp, color = if (done) C.tertiary else C.label,
                        textDecoration = if (done) TextDecoration.LineThrough else null,
                    )
                }
            }
        }
    }
    Footnote("Tap a step when it's done. Tap a time to start a timer.")
}

private fun withTimers(s: String, label: String, ctx: Context) = buildAnnotatedString {
    var at = 0
    for ((range, secs) in timers(s)) {
        append(s.substring(at, range.first))
        withLink(LinkAnnotation.Clickable("timer$secs", TextLinkStyles(SpanStyle(color = C.tint, fontWeight = FontWeight.SemiBold))) {
            startTimer(ctx, secs, label)
        }) { append(s.substring(range)) }
        at = range.last + 1
    }
    append(s.substring(at))
}

private val HISTORY_DATE = java.time.format.DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy")

@Composable
private fun History(r: Recipe) = Column(Modifier.padding(horizontal = 16.dp)) {
    Button("I Cooked This Today", Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Store.save(r.copy(history = listOf(Cooking(System.currentTimeMillis(), auto = false)) + r.history))
    }
    Footnote("Keep a recipe open a while and you're asked whether you're cooking it. Tap a date to change it; add a note or photos to remember the occasion.")
    r.history.forEach { CookingCard(r, it) }
}

@Composable
private fun CookingCard(r: Recipe, h: Cooking) {
    val ctx = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    // Entries are matched by time; edits read the stored recipe so nothing written meanwhile is lost.
    fun update(old: Long, change: (Cooking) -> Cooking?) = Store[r.id]?.let { cur ->
        Store.save(cur.copy(history = cur.history.mapNotNull { if (it.time == old) change(it) else it }.sortedByDescending { it.time }))
    }
    val addPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        App.scope.launch {
            val names = withContext(Dispatchers.IO) { uris.mapNotNull { runCatching { Store.importPhoto(ctx, it, Store.dir(r.id), 1600) }.getOrNull() } }
            update(h.time) { it.copy(photos = it.photos + names) }
        }
    }
    val at = java.time.Instant.ofEpochMilli(h.time).atZone(java.time.ZoneId.systemDefault())
    Group(Modifier.padding(top = 12.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable {
                android.app.DatePickerDialog(ctx, { _, y, m, d ->
                    val t = at.withYear(y).withMonth(m + 1).withDayOfMonth(d).toInstant().toEpochMilli()
                    update(h.time) { it.copy(time = t) }
                }, at.year, at.monthValue - 1, at.dayOfMonth).show()
            }) {
                Text(at.format(HISTORY_DATE), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(if (h.auto) "Auto · was open a while" else "Cooked", fontSize = 13.sp, color = if (h.auto) C.secondary else C.tint)
            }
            if (h.auto) TextAction("Confirm") { update(h.time) { it.copy(auto = false) } }
            IconAction(Icons.Filled.Delete, "Delete") { confirm = true }
        }
        Hairline()
        TextArea(h.note, "Add a note: the occasion, who was there, what you changed", 44.dp) { n -> update(h.time) { it.copy(note = n) } }
        LazyRow(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(h.photos, key = { it }) { n ->
                val f = Store.file(r, n)
                Box {
                    Thumb(f, Modifier.size(84.dp).clip(RoundedCornerShape(10.dp)).clickable { Nav.photo = f })
                    Icon(Icons.Filled.Cancel, "Remove", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(22.dp)
                        .clickable { update(h.time) { it.copy(photos = it.photos - n) } })
                }
            }
            item("add") {
                Box(Modifier.size(84.dp).clip(RoundedCornerShape(10.dp)).background(C.fill)
                    .clickable { addPhotos.launch(PickVisualMediaRequest(ImageOnly)) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.AddPhotoAlternate, "Add photos", tint = C.tint)
                }
            }
        }
    }
    if (confirm) ConfirmDialog("Delete this entry?", "Delete", "Its note and photos are removed.", { confirm = false }) {
        update(h.time) { null }
    }
}

@Composable
private fun Notes(r: Recipe) = Column(Modifier.padding(horizontal = 16.dp)) {
    if (r.description.isNotBlank()) {
        SectionHeader("About")
        Group { Text(r.description, fontSize = 17.sp, lineHeight = 23.sp, modifier = Modifier.padding(16.dp)) }
    }
    if (r.notes.isNotBlank()) {
        SectionHeader("Notes")
        Group { SelectionContainer { Text(r.notes, fontSize = 17.sp, lineHeight = 23.sp, modifier = Modifier.padding(16.dp)) } }
    }
    if (r.nutrition.isNotBlank()) {
        SectionHeader("Nutrition")
        Group { SelectionContainer { Text(r.nutrition, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(16.dp)) } }
    }
    if (r.photos.isNotEmpty() || r.original.isNotBlank()) {
        SectionHeader("Original")
        if (r.photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(r.photos) { n ->
                val f = Store.file(r, n)
                Thumb(f, Modifier.size(130.dp, 170.dp).clip(RoundedCornerShape(12.dp)).clickable { Nav.photo = f })
            }
        }
        if (r.original.isNotBlank()) Group(Modifier.padding(top = 10.dp)) {
            SelectionContainer { Text(r.original, fontSize = 15.sp, lineHeight = 21.sp, color = C.secondary, modifier = Modifier.padding(16.dp)) }
        }
        Footnote("Exactly as it was sent to you, kept with the recipe even after you edit it.")
    }
    SectionHeader("Info")
    Group {
        if (r.categories.isNotEmpty()) { Cell("Categories", r.categories.joinToString(", ")); Hairline() }
        if (r.sourceUrl.isNotBlank()) { Cell("Source", r.source.ifBlank { host(r.sourceUrl) }, chevron = true) { Nav.open(r.sourceUrl) }; Hairline() }
        Cell("Added", r.created.take(10))
    }
}

// ---------- Edit ----------

/** The photos a recipe was read from, pinned above the editor: pinch to zoom, tap a page to switch, fold away. */
@Composable
private fun ColumnScope.Originals(r: Recipe) {
    var open by rememberSaveable(r.id) { mutableStateOf(true) }
    var page by rememberSaveable(r.id) { mutableIntStateOf(0) }
    val shown = r.photos[page.coerceIn(r.photos.indices)]
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Original", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(end = 8.dp))
        if (open && r.photos.size > 1) Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            r.photos.forEachIndexed { i, _ -> Chip("Page ${i + 1}", r.photos[i] == shown) { page = i } }
        } else Spacer(Modifier.weight(1f))
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Hide photos" else "Show photos", tint = C.secondary,
            modifier = Modifier.clip(CircleShape).clickable { open = !open }.padding(10.dp))
    }
    if (open) ZoomImage(Store.file(r, shown), Modifier.weight(0.8f).fillMaxWidth().background(Color.Black))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipeEdit(start: Recipe) {
    val ctx = LocalContext.current
    var r by remember(start.id) { mutableStateOf(start) }
    var cats by remember(start.id) { mutableStateOf(start.categories.joinToString(", ")) }
    var confirmDelete by remember { mutableStateOf(false) }
    var cropping by remember { mutableStateOf<String?>(null) } // a photo of this recipe, to crop into its main photo
    val isNew = Store[start.id] == null
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) App.scope.launch {
            runCatching { withContext(Dispatchers.IO) { Store.importPhoto(ctx, uri, Store.dir(r.id), 1600) } }
                .onSuccess { r = r.copy(photo = it, photoSource = "", photoBox = emptyList()) }.onFailure { toast("Couldn't open that photo") }
        }
    }
    val addOriginals = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        App.scope.launch {
            val names = withContext(Dispatchers.IO) { uris.mapNotNull { runCatching { Store.importPhoto(ctx, it, Store.dir(r.id)) }.getOrNull() } }
            r = r.copy(photos = r.photos + names)
        }
    }
    fun catList() = cats.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    Page(if (isNew) "New Recipe" else "Edit Recipe", onBack = { Nav.closeDraft() }, backLabel = "Cancel", actions = {
        TextAction("Save", bold = true) {
            val saved = r.copy(name = r.name.trim().ifBlank { "Untitled Recipe" }, categories = catList())
            Store.save(saved)
            Store.cleanup(saved.id) // a photo replaced or cropped
            Nav.show(saved)
        }
    }, top = { if (r.photos.isNotEmpty()) Originals(r) }) {
        item("photo") {
            Box(
                Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp)).background(C.card)
                    .clickable { pickPhoto.launch(PickVisualMediaRequest(ImageOnly)) },
                contentAlignment = Alignment.Center,
            ) {
                if (r.photo.isNotEmpty()) {
                    Thumb(Store.file(r, r.photo), Modifier.fillMaxSize(), size = 800)
                    Text("Change Photo", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 5.dp))
                    Text("Crop", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.45f)).clickable { cropping = r.photoSource.ifEmpty { r.photo } }.padding(horizontal = 10.dp, vertical = 5.dp))
                } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.AddPhotoAlternate, null, tint = C.tint, modifier = Modifier.size(30.dp))
                    Text("Add Photo", color = C.tint, fontSize = 15.sp)
                }
            }
        }
        item("fields") {
            Spacer(Modifier.height(16.dp))
            Group {
                FieldCell("Name", r.name, "Required") { r = r.copy(name = it) }
                Hairline()
                FieldCell("Servings", r.servings, "4 servings") { r = r.copy(servings = it) }
                Hairline()
                FieldCell("Prep time", r.prepTime, "15 mins") { r = r.copy(prepTime = it) }
                Hairline()
                FieldCell("Cook time", r.cookTime, "30 mins") { r = r.copy(cookTime = it) }
                Hairline()
                FieldCell("Total time", r.totalTime, "45 mins") { r = r.copy(totalTime = it) }
                Hairline()
                FieldCell("Source", r.source, "Grandma") { r = r.copy(source = it) }
                Hairline()
                FieldCell("Link", r.sourceUrl, "https://") { r = r.copy(sourceUrl = it) }
            }
        }
        item("cats") {
            SectionHeader("Categories")
            Group { FieldCell("Categories", cats, "Dinner, Family") { cats = it } }
            val existing = Store.recipes.flatMap { it.categories }.distinct().sortedBy { it.lowercase() }
            if (existing.isNotEmpty()) FlowRow(
                Modifier.padding(top = 10.dp, start = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                existing.forEach { c ->
                    val on = c in catList()
                    Chip(c, on) { cats = (if (on) catList() - c else catList() + c).joinToString(", ") }
                }
            }
        }
        item("ingredients") {
            SectionHeader("Ingredients")
            Group { TextArea(r.ingredients, "2 cups flour\n1 tsp salt", 120.dp) { r = r.copy(ingredients = it) } }
            Footnote("One per line. End a line with a colon to make it a heading, like “For the sauce:”.")
        }
        item("directions") {
            SectionHeader("Directions")
            Group { TextArea(r.directions, "Mix the flour and salt…", 160.dp) { r = r.copy(directions = it) } }
            Footnote("Leave a blank line between steps.")
        }
        item("description") {
            SectionHeader("Description")
            Group { TextArea(r.description, "Optional", 56.dp) { r = r.copy(description = it) } }
        }
        item("notes") {
            SectionHeader("Notes")
            Group { TextArea(r.notes, "Optional", 56.dp) { r = r.copy(notes = it) } }
        }
        item("nutrition") {
            SectionHeader("Nutrition")
            Group { TextArea(r.nutrition, "Optional", 56.dp) { r = r.copy(nutrition = it) } }
        }
        item("original") {
            SectionHeader("Original")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(r.photos, key = { it }) { n ->
                    Box {
                        Thumb(Store.file(r, n), Modifier.size(110.dp, 140.dp).clip(RoundedCornerShape(12.dp)).clickable { cropping = n })
                        Icon(Icons.Filled.Cancel, "Remove", tint = Color.White,
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clickable { r = r.copy(photos = r.photos - n) })
                    }
                }
                item("add") {
                    Column(
                        Modifier.size(110.dp, 140.dp).clip(RoundedCornerShape(12.dp)).background(C.card)
                            .clickable { addOriginals.launch(PickVisualMediaRequest(ImageOnly)) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Filled.AddPhotoAlternate, null, tint = C.tint, modifier = Modifier.size(28.dp))
                        Text("Add", color = C.tint, fontSize = 15.sp)
                    }
                }
            }
            if (r.original.isNotBlank()) Group(Modifier.padding(top = 10.dp)) {
                Text(r.original, fontSize = 15.sp, lineHeight = 21.sp, color = C.secondary, modifier = Modifier.padding(16.dp))
            }
            Footnote("Photos and text exactly as you received them, like a recipe card from Grandma. Kept with the recipe for good. Tap one to crop part of it into the recipe's photo.")
        }
        if (!isNew) item("delete") {
            Spacer(Modifier.height(28.dp))
            Group { Cell("Delete Recipe", color = C.red) { confirmDelete = true } }
        }
    }
    cropping?.let { n ->
        CropDialog(Store.file(r, n), if (n == r.photoSource) r.photoBox else emptyList(), { cropping = null }) { box ->
            cropping = null
            App.scope.launch {
                // The whole picture is kept as the source, so cropping again starts from all of it.
                runCatching { withContext(Dispatchers.IO) { if (box.width() >= 0.999f && box.height() >= 0.999f) n else Store.crop(Store.file(r, n), box) } }
                    .onSuccess { r = if (it == n) r.copy(photo = n, photoSource = "", photoBox = emptyList())
                        else r.copy(photo = it, photoSource = n, photoBox = listOf(box.left, box.top, box.right, box.bottom)) }.onFailure { toast("Couldn't crop that photo") }
            }
        }
    }
    if (confirmDelete) ConfirmDialog("Delete “${r.name}”?", "Delete", "The recipe and its photos are removed.", { confirmDelete = false }) {
        Store.delete(start)
        Nav.draft = null
        Nav.recipe = null
    }
}
