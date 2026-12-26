package com.aria.recipes

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Reads the photos of every case in the git-ignored e2e/ folder with ML Kit, exactly as an import would (same resize),
 * and saves what was read (blocks → lines → words, with boxes) for GroundTruthTest to replay on the JVM.
 * Run with tools/e2e.sh, which pulls the dumps back into e2e/<case>/ocr.json.
 */
@RunWith(AndroidJUnit4::class)
class OcrDumpTest {
    private val test = InstrumentationRegistry.getInstrumentation().context
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun dump() = runBlocking {
        Store.init(app)
        val out = File(app.getExternalFilesDir(null), "ocr").apply { deleteRecursively(); mkdirs() }
        for (case in test.assets.list("").orEmpty().filter { "expected.json" in test.assets.list(it).orEmpty() }) {
            val images = test.assets.list(case).orEmpty().sorted().filter { it.substringAfterLast('.').lowercase() in IMAGES }
            if (images.isEmpty()) continue
            val pages = JSONArray()
            for (f in images) {
                val src = File(app.cacheDir, "e2e-$f").also { o -> test.assets.open("$case/$f").use { i -> o.outputStream().use { i.copyTo(it) } } }
                val name = Store.importPhoto(app, android.net.Uri.fromFile(src), app.cacheDir)
                Store.straighten(app, File(app.cacheDir, name))
                val blocks = Store.readPhoto(app, File(app.cacheDir, name))?.second ?: continue
                pages.put(JSONArray(blocks.map { b -> JSONArray(b.map { l -> JSONArray(l.map { w ->
                    JSONObject().put("t", w.text).put("l", w.left).put("tp", w.top).put("r", w.right).put("b", w.bottom).put("c", w.confidence.toDouble())
                }) }) }))
            }
            File(out, "$case.json").writeText(pages.toString())
        }
    }

    companion object { val IMAGES = setOf("jpg", "jpeg", "png", "heic", "webp") }
}
