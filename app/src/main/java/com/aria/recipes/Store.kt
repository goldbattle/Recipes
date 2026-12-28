package com.aria.recipes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.resume

private fun File.writeAtomic(text: String) {
    val tmp = File(path + ".tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(this)) error("Could not write $this")
}

/**
 * Every recipe is a folder under files/recipes/<id>/ holding recipe.json and its photos.
 * All recipes stay in memory: a few hundred load in well under a second and search is instant.
 */
object Store {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
    private lateinit var root: File
    val recipes = mutableStateListOf<Recipe>()
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    fun init(ctx: Context) {
        root = File(ctx.filesDir, "recipes").apply { mkdirs() }
        recipes += root.listFiles().orEmpty().mapNotNull { d ->
            // A draft whose app was killed before Save: photos and no recipe.json, never cleaned up otherwise.
            if (!File(d, "recipe.json").exists()) { d.deleteRecursively(); return@mapNotNull null }
            runCatching { Recipe.fromJson(JSONObject(File(d, "recipe.json").readText())) }.getOrNull()
        }.sortedBy { it.name.lowercase() }
        // Once, on the update that brought automatic categories: fill them in where a recipe has none.
        val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        if (!sp.getBoolean("categories2", false)) {
            recipes.replaceAll { r -> withCategories(r).also { if (it.categories != r.categories) write(it) } }
            sp.edit().putBoolean("categories2", true).apply()
        }
    }

    fun dir(id: String) = File(root, id)

    /** Bytes on the phone per recipe (its folder: recipe.json and every photo). Reads the disk: off the main thread. */
    fun sizes(): List<Pair<Recipe, Long>> = recipes.toList().map { r -> r to dir(r.id).walk().filter { it.isFile }.sumOf { it.length() } }
    fun file(r: Recipe, name: String) = File(dir(r.id), name)
    operator fun get(id: String?) = recipes.firstOrNull { it.id == id }
    fun byUrl(url: String) = recipes.firstOrNull { sameUrl(it.sourceUrl, url) }

    private fun write(r: Recipe) {
        dir(r.id).mkdirs()
        File(dir(r.id), "recipe.json").writeAtomic(r.toJson().toString(1))
    }

    private fun put(r: Recipe) {
        recipes.removeAll { it.id == r.id }
        val i = recipes.indexOfFirst { it.name.lowercase() > r.name.lowercase() }
        recipes.add(if (i < 0) recipes.size else i, r)
    }

    // ponytail: writes on the main thread; one small JSON file, move to IO if it ever janks.
    fun save(r: Recipe) {
        write(r)
        put(r)
        cleanup(r.id)
    }

    fun delete(r: Recipe) {
        dir(r.id).deleteRecursively()
        recipes.removeAll { it.id == r.id }
    }

    /** Drops photos a recipe no longer uses, or the whole folder of a draft that was never saved. */
    fun cleanup(id: String) {
        val r = get(id) ?: return run { dir(id).deleteRecursively() }
        dir(id).listFiles()?.forEach { if (it.name != "recipe.json" && it.name != r.photo && it.name != r.photoSource && it.name !in r.photos &&
            r.history.none { h -> it.name in h.photos }) it.delete() }
    }

    // ---------- Photos ----------

    private fun writePhoto(bmp: Bitmap, into: File, maxEdge: Int): String {
        into.mkdirs()
        val s = minOf(1.0, maxEdge.toDouble() / maxOf(bmp.width, bmp.height))
        val out = if (s < 1) Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true) else bmp
        val name = "${System.currentTimeMillis()}-${(1000..9999).random()}.jpg"
        File(into, name).outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return name
    }

    private fun decode(src: ImageDecoder.Source, maxEdge: Int) = ImageDecoder.decodeBitmap(src) { d, info, _ ->
        val s = minOf(1.0, maxEdge.toDouble() / maxOf(info.size.width, info.size.height))
        d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

    /** Gallery/shared image into [into]; originals keep enough resolution to read handwriting. Off the main thread. */
    fun importPhoto(ctx: Context, uri: Uri, into: File, maxEdge: Int = 2400) =
        writePhoto(decode(ImageDecoder.createSource(ctx.contentResolver, uri), maxEdge), into, maxEdge)

    /** The part of [src] inside [box] (fractions of its width and height) as a new photo in the same folder. Off the main thread. */
    fun crop(src: File, box: android.graphics.RectF): String {
        val bmp = decode(ImageDecoder.createSource(src), 4000)
        val x = (box.left * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val y = (box.top * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        val w = (box.width() * bmp.width).toInt().coerceIn(1, bmp.width - x)
        val h = (box.height() * bmp.height).toInt().coerceIn(1, bmp.height - y)
        return writePhoto(Bitmap.createBitmap(bmp, x, y, w, h), src.parentFile!!, 1600)
    }

    /** Downloads a web picture into [into], returning its file name. */
    fun download(url: String, into: File) =
        writePhoto(decode(ImageDecoder.createSource(ByteBuffer.wrap(fetch(url).use { it.readCapped() })), 1600), into, 1600)

    /** A recipe page or picture is well under this; a shared link to a video or an endless stream isn't read whole. */
    private fun java.io.InputStream.readCapped(max: Int = 15 shl 20): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 shl 10)
        while (true) {
            val n = read(buf).takeIf { it >= 0 } ?: break
            out.write(buf, 0, n)
            if (out.size() > max) error("Too big")
        }
        return out.toByteArray()
    }

    private fun fetch(url: String) = (URL(url).openConnection() as HttpURLConnection).run {
        setRequestProperty("User-Agent", UA)
        // Short: a site that stalls plain downloads gets opened in the Browser instead.
        connectTimeout = 6_000
        readTimeout = 8_000
        if (responseCode !in 200..299) error("HTTP $responseCode")
        inputStream
    }

    /** Downloads the recipe's web image as its photo; keeps the recipe photo-less if that fails. */
    suspend fun withPhoto(r: Recipe): Recipe = withContext(Dispatchers.IO) {
        if (r.imageUrl.isBlank() || r.photo.isNotEmpty()) r
        else runCatching { r.copy(photo = download(r.imageUrl, dir(r.id))) }.getOrDefault(r)
    }

    // ---------- Getting recipes in ----------

    /** A recipe page fetched directly (fast path for shared links); null when it has no recipe data. */
    suspend fun fromUrl(url: String): Recipe? = withContext(Dispatchers.IO) {
        val html = fetch(url).use { it.readCapped().toString(Charsets.UTF_8) }
        recipeFromLd(ldJsonBlocks(html), url, ogImage(html))?.let { withPhoto(it) }
    }

    /** Reads a photo on the phone (ML Kit's bundled model: nothing is uploaded). Null if it couldn't be read. */
    private suspend fun ocr(ctx: Context, f: File): Text? = suspendCancellableCoroutine { c ->
        recognizer.process(InputImage.fromFilePath(ctx, Uri.fromFile(f)))
            .addOnSuccessListener { c.resume(it) }
            .addOnFailureListener { c.resume(null) }
    }

    /** What ML Kit read off a photo, and its blocks → lines → words with printed fractions put right. */
    suspend fun readPhoto(ctx: Context, f: File): Pair<Text, List<List<List<OcrLine>>>>? {
        val t = ocr(ctx, f) ?: return null
        val bmp by lazy { BitmapFactory.decodeFile(f.path) }
        return t to t.textBlocks.map { b ->
            b.lines.map { l ->
                val words = l.elements.mapNotNull { e -> e.boundingBox?.let { OcrLine(e.text, it.left, it.top, it.right, it.bottom, l.confidence) } }
                val at = words.indexOfFirst { it.text !in BULLETS } // "• ¼ cup": the amount is after the bullet
                val first = words.getOrNull(at)
                val box = l.boundingBox
                val fixed = if (first != null && box != null && AMOUNT_LIKE.matches(first.text) && !READ_FINE.matches(first.text)) runCatching { readFraction(bmp, first, box) }.getOrNull() else null
                if (fixed == null) words else words.toMutableList().also { it[at] = first!!.copy(text = fixed) }
            }
        }
    }

    // "4", "14", "V2", "Ja", "8": what a printed amount with a fraction glyph comes back as.
    private val AMOUNT_LIKE = Regex("""[0-9VYJ/][0-9a-zA-Z/]{0,2}""")
    private val BULLETS = setOf("•", "▢", "◦", "·", "*", "-")
    private val READ_FINE = Regex("""\d/\d""")

    /** Looks at the ink of a line's leading amount: a stacked fraction there is redrawn full size and read again. */
    private suspend fun readFraction(bmp: Bitmap, first: OcrLine, line: android.graphics.Rect): String? {
        val h = line.height()
        val x0 = (minOf(line.left, first.left) - h).coerceAtLeast(0) // the reader can miss the numerator and slash: look left
        val y0 = (line.top - h / 4).coerceAtLeast(0)
        val w = (first.right + h / 3).coerceAtMost(bmp.width) - x0
        val ch = (line.bottom + h / 4).coerceAtMost(bmp.height) - y0
        if (w <= 0 || ch <= 0) return null
        val rgb = IntArray(w * ch).also { bmp.getPixels(it, 0, w, x0, y0, w, ch) }
        val gray = rgb.map { (android.graphics.Color.red(it) * 299 + android.graphics.Color.green(it) * 587 + android.graphics.Color.blue(it) * 114) / 1000 }
        val sorted = gray.sorted()
        val lo = sorted[sorted.size / 50]; val hi = sorted[sorted.size * 49 / 50]
        if (hi - lo < 60) return null
        val ink = BooleanArray(gray.size) { gray[it] < (lo + hi) / 2 }
        val a = findFraction(ink, w, ch, first.left - x0, first.right - x0) ?: return null
        // Redraw: each digit full height, black on white, "1 3/4" with a drawn slash.
        val d = 80
        fun glyph(b: Blob): Bitmap {
            val bw = b.right - b.left; val bh = b.bottom - b.top
            val px = IntArray(bw * bh) { android.graphics.Color.WHITE }
            for (p in b.pixels) px[(p / w - b.top) * bw + (p % w - b.left)] = android.graphics.Color.BLACK
            return Bitmap.createScaledBitmap(Bitmap.createBitmap(px, bw, bh, Bitmap.Config.ARGB_8888), maxOf(1, bw * d / bh), d, true)
        }
        val gap = d / 5
        val pieces = (a.whole + a.num + a.den).map(::glyph)
        val out = Bitmap.createBitmap(pieces.sumOf { it.width + gap } + d * 3, d * 3, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out).apply { drawColor(android.graphics.Color.WHITE) }
        val pen = android.graphics.Paint().apply { strokeWidth = d / 9f; color = android.graphics.Color.BLACK }
        var x = d.toFloat()
        pieces.forEachIndexed { i, g ->
            if (i == a.whole.size && i > 0) x += d / 2f
            if (i == a.whole.size + 1) { c.drawLine(x, d * 2f, x + d / 2f, d.toFloat(), pen); x += d / 2f + gap }
            c.drawBitmap(g, x, d.toFloat(), null); x += g.width + gap
        }
        val read = suspendCancellableCoroutine { k ->
            recognizer.process(InputImage.fromBitmap(out, 0)).addOnSuccessListener { k.resume(it.text) }.addOnFailureListener { k.resume("") }
        }
        return fractionText(a, read)
    }

    /** A page shot from above often comes out sideways (the phone can't tell which way is up when it's flat). ML Kit
     *  still finds the lines and says how they're turned: rotate the photo upright, in place, so the layout reads. */
    suspend fun straighten(ctx: Context, f: File) {
        repeat(2) { // a second pass when the first turn went the wrong way round
            val angles = ocr(ctx, f)?.textBlocks?.flatMap { b -> b.lines.map { it.angle } }.orEmpty().sorted()
            if (angles.size < 3) return
            val turn = Math.round(angles[angles.size / 2] / 90f) * 90
            if (turn % 360 == 0) return
            withContext(Dispatchers.IO) {
                val b = BitmapFactory.decodeFile(f.path) ?: return@withContext
                val m = android.graphics.Matrix().apply { postRotate(turn.toFloat()) }
                val r = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
                val tmp = File(f.path + ".tmp")
                tmp.outputStream().use { r.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                tmp.renameTo(f) // whole, or the original stays
            }
        }
    }

    /** Photos of a recipe card, magazine page or screenshot: kept as originals, read on-device, split into a draft. */
    suspend fun draftFromImages(ctx: Context, uris: List<Uri>): Recipe = withContext(Dispatchers.Default) {
        val draft = Recipe()
        val names = withContext(Dispatchers.IO) {
            uris.mapNotNull { runCatching { importPhoto(ctx, it, dir(draft.id)) }.getOrNull() }
        }
        if (names.isEmpty()) error("Couldn't open the photos")
        names.forEach { straighten(ctx, File(dir(draft.id), it)) }
        val read = names.mapNotNull { readPhoto(ctx, File(dir(draft.id), it)) }
        recipeFromOcr(read.map { it.second }).copy(id = draft.id, photo = names.first(), photos = names,
            original = read.joinToString("\n\n") { it.first.text }.trim())
    }

    // ---------- Moving over from other apps ----------

    /** Imports a .paprikarecipes export (same uid = replaced, so importing twice is harmless). */
    suspend fun importPaprika(ctx: Context, uri: Uri): Int {
        val imported = withContext(Dispatchers.IO) {
            val out = mutableListOf<Recipe>()
            ctx.contentResolver.openInputStream(uri)!!.use { input ->
                readPaprika(input) { j ->
                    var r = withCategories(Recipe.fromJson(j))
                    val d = dir(r.id).apply { mkdirs() }
                    val main = j.str("photo_data")
                    r = if (main.isEmpty()) r.copy(photo = "")
                    else r.copy(photo = r.photo.ifEmpty { "photo.jpg" }).also { File(d, it.photo).writeBytes(Base64.getMimeDecoder().decode(main)) }
                    val extra = j.optJSONArray("photos") ?: JSONArray()
                    val kept = (0 until extra.length()).mapNotNull { i ->
                        val o = extra.optJSONObject(i) ?: return@mapNotNull null
                        val name = o.str("filename") // only names fromJson accepted as safe
                        if (name !in r.photos || o.str("data").isEmpty()) null
                        else name.also { File(d, it).writeBytes(Base64.getMimeDecoder().decode(o.str("data"))) }
                    }
                    r = r.copy(photos = kept)
                    val historyPhotos = r.history.flatMap { it.photos }.toSet() // only names fromJson accepted
                    j.optJSONArray("cook_history_photos")?.let { a ->
                        for (i in 0 until a.length()) a.optJSONObject(i)?.takeIf { it.str("filename") in historyPhotos }
                            ?.let { File(d, it.str("filename")).writeBytes(Base64.getMimeDecoder().decode(it.str("data"))) }
                    }
                    write(r)
                    out += r
                }
            }
            out
        }
        imported.forEach { put(it); cleanup(it.id) }
        return imported.size
    }

    // ---------- Backups: a plain zip, one folder per recipe with recipe.json and its .jpg files ----------

    /** Restores a backup or imports another app's export, telling them apart by what's inside. */
    suspend fun importFile(ctx: Context, uri: Uri): Int {
        val first = withContext(Dispatchers.IO) {
            runCatching { ctx.contentResolver.openInputStream(uri)!!.use { ZipInputStream(it).nextEntry?.name } }.getOrNull()
        }
        return when {
            first == null -> importForeign(ctx, uri, zipped = false) // one .melarecipe or .json file
            first.endsWith(".paprikarecipe") -> importPaprika(ctx, uri)
            first.endsWith(".melarecipe") || first.endsWith(".json") && '/' !in first -> importForeign(ctx, uri, zipped = true)
            else -> importBackup(ctx, uri) // folders with recipe.json: ours, or Nextcloud Cookbook's
        }
    }

    /** Mela or schema.org JSON recipes: a single file, or a zip of them. Embedded (Mela) or linked images become the photo. */
    private suspend fun importForeign(ctx: Context, uri: Uri, zipped: Boolean): Int {
        val imported = withContext(Dispatchers.IO) {
            val texts = mutableListOf<String>()
            ctx.contentResolver.openInputStream(uri)!!.use { input ->
                if (!zipped) texts += input.readBytes().toString(Charsets.UTF_8)
                else ZipInputStream(input).let { zip ->
                    generateSequence { zip.nextEntry }.filter { !it.isDirectory }.forEach { texts += zip.readBytes().toString(Charsets.UTF_8) }
                }
            }
            texts.mapNotNull { text ->
                val r = foreignRecipe(text)?.let(::withCategories) ?: return@mapNotNull null
                val embedded = runCatching { JSONObject(text).optJSONArray("images")?.optString(0) }.getOrNull().orEmpty()
                val photo = if (embedded.isEmpty()) "" else runCatching {
                    dir(r.id).mkdirs()
                    File(dir(r.id), "photo.jpg").writeBytes(Base64.getMimeDecoder().decode(embedded))
                    "photo.jpg"
                }.getOrNull().orEmpty()
                (if (photo.isEmpty()) withPhoto(r) else r.copy(photo = photo)).also(::write)
            }
        }
        imported.forEach { put(it); cleanup(it.id) }
        return imported.size
    }

    /** Every recipe with its photo, originals and cooking-history photos. */
    suspend fun exportBackup(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val used = mutableSetOf<String>()
        ZipOutputStream(ctx.contentResolver.openOutputStream(uri)!!).use { zip ->
            for (r in recipes.toList()) {
                val base = r.name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().trim('.', ' ').take(80).ifBlank { "Recipe" } // no "..", nor names Windows can't make
                val folder = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }.first { used.add(it.lowercase()) }
                zip.putNextEntry(ZipEntry("$folder/recipe.json"))
                zip.write(r.toJson().toString(2).toByteArray())
                zip.closeEntry()
                for (f in (listOf(r.photo, r.photoSource) + r.photos + r.history.flatMap { it.photos }).filter { it.isNotEmpty() }.distinct().map { file(r, it) }) {
                    if (!f.exists()) continue
                    zip.putNextEntry(ZipEntry("$folder/${f.name}"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /** Unzips to a scratch folder first, so it doesn't matter what order the files are in (say, after re-zipping by hand). */
    private suspend fun importBackup(ctx: Context, uri: Uri): Int {
        val imported = withContext(Dispatchers.IO) {
            val tmp = File(ctx.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
            try {
                val folders = mutableMapOf<String, File>()
                ZipInputStream(ctx.contentResolver.openInputStream(uri)!!).use { zip ->
                    generateSequence { zip.nextEntry }.filter { !it.isDirectory }.forEach { e ->
                        val name = e.name.substringAfterLast('/')
                        // Entry paths are only used as map keys; files land under names checked here (no "../" tricks).
                        if (name != "recipe.json" && !Recipe.SAFE_FILE.matches(name)) return@forEach
                        val d = folders.getOrPut(e.name.substringBeforeLast('/', "")) { File(tmp, "${folders.size}").apply { mkdirs() } }
                        File(d, name).outputStream().use { zip.copyTo(it) }
                    }
                }
                folders.values.mapNotNull { d ->
                    val json = runCatching { File(d, "recipe.json").readText() }.getOrNull() ?: return@mapNotNull null
                    val r = runCatching { JSONObject(json).takeIf { it.has("uid") }?.let { Recipe.fromJson(it) } }.getOrNull()
                        ?: foreignRecipe(json)?.let(::withCategories)?.let { f -> // Nextcloud Cookbook keeps the picture as full.jpg beside it
                            val pics = d.list().orEmpty().filter { it.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp") }
                            f.copy(photo = pics.firstOrNull { it.startsWith("full") } ?: pics.firstOrNull().orEmpty(), imageUrl = "")
                        } ?: return@mapNotNull null
                    val dest = dir(r.id).apply { deleteRecursively(); mkdirs() }
                    d.listFiles()?.forEach { if (it.name != "recipe.json") it.copyTo(File(dest, it.name), overwrite = true) }
                    // A photo the backup didn't include isn't kept as a broken link.
                    fun has(n: String) = File(dest, n).exists()
                    r.copy(
                        photo = r.photo.takeIf(::has).orEmpty(),
                        photoSource = r.photoSource.takeIf(::has).orEmpty(),
                        photos = r.photos.filter(::has),
                        history = r.history.map { h -> h.copy(photos = h.photos.filter(::has)) },
                    ).also(::write)
                }
            } finally {
                tmp.deleteRecursively()
            }
        }
        imported.forEach { put(it); cleanup(it.id) }
        return imported.size
    }
}
