package com.aria.recipes

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Runs every case in the git-ignored e2e/ folder through the same import the app uses and scores it against the
 * case's expected.json. A case is a folder holding photos/screenshots (read with ML Kit, in name order), a saved
 * page.html (the web importer), or description.txt (shared text). Run with tools/e2e.sh; the report lands in
 * e2e/report.md. Fails if any case isn't fully right, so the report is the to-do list.
 */
@RunWith(AndroidJUnit4::class)
class GroundTruthTest {
    private val test = InstrumentationRegistry.getInstrumentation().context
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun groundTruth() = runBlocking {
        Store.init(app)
        val cases = test.assets.list("").orEmpty().filter { "expected.json" in test.assets.list(it).orEmpty() }.sorted()
        val results = cases.map { run(it) }
        val report = buildString {
            val ok = results.count { it.pass }
            appendLine("# Ground truth: $ok of ${results.size} cases fully right\n")
            appendLine("| case | title | ingredients | directions | servings |")
            appendLine("|---|---|---|---|---|")
            results.forEach { appendLine("| ${it.name} | ${it.title} | ${it.ingredients} | ${it.directions} | ${it.servings} |") }
            appendLine("\nIngredients: lines matched / expected (extra = lines that shouldn't be there). Directions: word overlap.")
            results.filter { !it.pass }.forEach { appendLine("\n## ${it.name}\n"); appendLine(it.detail) }
        }
        File(app.getExternalFilesDir(null), "e2e-report.md").writeText(report)
        println(report)
        assertTrue("${results.count { !it.pass }} of ${results.size} cases differ; see e2e/report.md", results.all { it.pass })
    }

    private class Result(val name: String, val pass: Boolean, val title: String, val ingredients: String,
                         val directions: String, val servings: String, val detail: String)

    private suspend fun run(name: String): Result {
        val files = test.assets.list(name).orEmpty().sorted()
        val exp = JSONObject(read("$name/expected.json"))
        val r: Recipe? = runCatching {
            when {
                "page.html" in files -> recipeFromLd(ldJsonBlocks(read("$name/page.html")), exp.optString("url"))
                "description.txt" in files -> parseText(read("$name/description.txt"))
                else -> {
                    val uris = files.filter { it.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "heic", "webp") }.map { f ->
                        val out = File(app.cacheDir, "e2e-$name-$f")
                        test.assets.open("$name/$f").use { i -> out.outputStream().use { i.copyTo(it) } }
                        Uri.fromFile(out)
                    }
                    Store.draftFromImages(app, uris).also { Store.cleanup(it.id) }
                }
            }
        }.getOrNull()
        val d = StringBuilder()
        if (r == null) d.appendLine("**Nothing imported.**")

        val wantTitle = exp.optString("title")
        val titleOk = loose(r?.name.orEmpty()) == loose(wantTitle)
        if (!titleOk) d.appendLine("- title: got \"${r?.name.orEmpty()}\", want \"$wantTitle\"")

        val want = exp.optJSONArray("ingredients")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
        val got = r?.ingredients.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
        val left = got.toMutableList()
        val missing = want.filter { w -> left.indexOfFirst { loose(it) == loose(w) }.let { i -> if (i >= 0) left.removeAt(i); i < 0 } }
        missing.forEach { w -> d.appendLine("- ingredient missing: \"$w\"" + (closest(w, left)?.let { " (closest: \"$it\")" } ?: "")) }
        left.forEach { d.appendLine("- ingredient extra: \"$it\"") }

        val wantSteps = exp.optJSONArray("directions")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
        val dirScore = overlap(wantSteps.joinToString(" "), r?.directions.orEmpty())
        if (dirScore < 1.0) {
            d.appendLine("- directions ${pct(dirScore)} the same. Got:\n\n```\n${r?.directions.orEmpty()}\n```")
        }

        val wantServ = exp.optString("servings")
        val servOk = wantServ.isEmpty() || loose(wantServ) in loose(r?.servings.orEmpty())
        if (!servOk) d.appendLine("- servings: got \"${r?.servings.orEmpty()}\", want \"$wantServ\"")

        val pass = r != null && titleOk && missing.isEmpty() && left.isEmpty() && dirScore >= 1.0 && servOk
        return Result(name, pass, if (titleOk) "ok" else "**wrong**",
            "${want.size - missing.size}/${want.size}" + if (left.isNotEmpty()) " (+${left.size} extra)" else "",
            pct(dirScore), if (wantServ.isEmpty()) "-" else if (servOk) "ok" else "**wrong**", d.toString())
    }

    private fun read(path: String) = test.assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) }

    companion object {
        private val FRACTIONS = mapOf('½' to "1/2", '⅓' to "1/3", '⅔' to "2/3", '¼' to "1/4", '¾' to "3/4", '⅛' to "1/8",
            '⅜' to "3/8", '⅝' to "5/8", '⅞' to "7/8", '⅕' to "1/5", '⅙' to "1/6")

        /** Same words and amounts, ignoring case, punctuation and how fractions are typed (1½ = 1 1/2 = 1-1/2). */
        fun loose(s: String) = s.lowercase()
            .replace(Regex("[½⅓⅔¼¾⅛⅜⅝⅞⅕⅙]")) { " " + FRACTIONS.getValue(it.value[0]) }.replace('⁄', '/')
            .replace(Regex("(\\d)-(\\d+/\\d)"), "$1 $2")
            .replace(Regex("[^a-z0-9/]+"), " ").trim()

        private fun words(s: String) = loose(s).split(' ').filter { it.isNotEmpty() }

        /** Word overlap of two texts, 0..1 (2 × common subsequence / total words). */
        fun overlap(a: String, b: String): Double {
            val x = words(a); val y = words(b)
            if (x.isEmpty() && y.isEmpty()) return 1.0
            val dp = Array(x.size + 1) { IntArray(y.size + 1) }
            for (i in x.indices.reversed()) for (j in y.indices.reversed())
                dp[i][j] = if (x[i] == y[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            return 2.0 * dp[0][0] / (x.size + y.size)
        }

        private fun closest(w: String, pool: List<String>) = pool.maxByOrNull { overlap(w, it) }?.takeIf { overlap(w, it) >= 0.5 }
        private fun pct(x: Double) = "${(x * 100).toInt()}%"
    }
}
