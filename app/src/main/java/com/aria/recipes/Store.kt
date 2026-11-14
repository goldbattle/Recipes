package com.aria.recipes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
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
            runCatching { Recipe.fromJson(JSONObject(File(d, "recipe.json").readText())) }.getOrNull()
        }.sortedBy { it.name.lowercase() }
    }

    fun dir(id: String) = File(root, id)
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
        dir(id).listFiles()?.forEach { if (it.name != "recipe.json" && it.name != r.photo && it.name !in r.photos &&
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

    /** Downloads a web picture into [into], returning its file name. */
    fun download(url: String, into: File) =
        writePhoto(decode(ImageDecoder.createSource(ByteBuffer.wrap(fetch(url).use { it.readBytes() })), 1600), into, 1600)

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
        val html = fetch(url).use { it.readBytes().toString(Charsets.UTF_8) }
        recipeFromLd(ldJsonBlocks(html), url, ogImage(html))?.let { withPhoto(it) }
    }

    private suspend fun ocr(ctx: Context, f: File): String = suspendCancellableCoroutine { c ->
        recognizer.process(InputImage.fromFilePath(ctx, Uri.fromFile(f)))
            .addOnSuccessListener { c.resume(it.text) }
            .addOnFailureListener { c.resume("") }
    }

    /** Photos of a recipe card or screenshots: kept as originals, read on-device, split into a draft. */
    suspend fun draftFromImages(ctx: Context, uris: List<Uri>): Recipe {
        val draft = Recipe()
        val names = withContext(Dispatchers.IO) {
            uris.mapNotNull { runCatching { importPhoto(ctx, it, dir(draft.id)) }.getOrNull() }
        }
        if (names.isEmpty()) error("Couldn't open the photos")
        val text = names.map { ocr(ctx, File(dir(draft.id), it)) }.filter { it.isNotBlank() }.joinToString("\n\n")
        return parseText(cleanOcr(text)).copy(id = draft.id, photo = names.first(), photos = names, original = text)
    }

    // ---------- Moving over from other apps ----------

    /** Imports a .paprikarecipes export (same uid = replaced, so importing twice is harmless). */
    suspend fun importPaprika(ctx: Context, uri: Uri): Int {
        val imported = withContext(Dispatchers.IO) {
            val out = mutableListOf<Recipe>()
            ctx.contentResolver.openInputStream(uri)!!.use { input ->
                readPaprika(input) { j ->
                    var r = Recipe.fromJson(j)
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

    /** Writes every recipe, photos and originals inlined, as a .paprikarecipes archive. */
    suspend fun exportPaprika(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val b64 = Base64.getEncoder()
        val used = mutableSetOf<String>()
        ZipOutputStream(ctx.contentResolver.openOutputStream(uri)!!).use { zip ->
            for (r in recipes.toList()) {
                val j = r.toJson()
                file(r, r.photo).takeIf { r.photo.isNotEmpty() && it.exists() }?.let { j.put("photo_data", b64.encodeToString(it.readBytes())) }
                j.put("cook_history_photos", JSONArray(r.history.flatMap { it.photos }.map { file(r, it) }.filter { it.exists() }.map {
                    JSONObject().put("filename", it.name).put("data", b64.encodeToString(it.readBytes()))
                }))
                j.put("photos", JSONArray(r.photos.map { file(r, it) }.filter { it.exists() }.map {
                    JSONObject().put("filename", it.name).put("name", it.name).put("data", b64.encodeToString(it.readBytes()))
                }))
                val base = r.name.ifBlank { "Recipe" }.replace(Regex("""[\\/:*?"<>|]"""), "_").take(80)
                val name = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }.first { used.add(it) }
                zip.putNextEntry(ZipEntry("$name.paprikarecipe"))
                zip.write(ByteArrayOutputStream().also { GZIPOutputStream(it).use { gz -> gz.write(j.toString().toByteArray()) } }.toByteArray())
                zip.closeEntry()
            }
        }
    }
}
