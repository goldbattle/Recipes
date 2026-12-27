package com.aria.recipes

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.InputStream
import java.net.URI
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.roundToInt

// Pure Kotlin (no Android), so all of it runs in plain JVM unit tests.

/** One recipe, stored as recipe.json in its own folder alongside its photos. */
data class Recipe(
    val id: String = UUID.randomUUID().toString().uppercase(),
    val name: String = "",
    val description: String = "",
    val ingredients: String = "",
    val directions: String = "",
    val notes: String = "",
    val nutrition: String = "",
    val servings: String = "",
    val prepTime: String = "",
    val cookTime: String = "",
    val totalTime: String = "",
    val source: String = "",
    val sourceUrl: String = "",
    val categories: List<String> = emptyList(),
    val rating: Int = 0,
    /** File name of the main photo inside the recipe's folder, "" for none. */
    val photo: String = "",
    /** When [photo] was cropped: the whole picture it came from, and the box (left, top, right, bottom, 0..1), so a re-crop can widen it again. */
    val photoSource: String = "",
    val photoBox: List<Float> = emptyList(),
    /** Originals kept exactly as received (a photographed recipe card, a screenshot). */
    val photos: List<String> = emptyList(),
    /** Text exactly as it was shared or read off the photos, so nothing is lost to a bad parse. */
    val original: String = "",
    val imageUrl: String = "",
    /** Times it was cooked, newest first: logged automatically or added by you, with notes and photos. */
    val history: List<Cooking> = emptyList(),
    val created: String = LocalDateTime.now().format(STAMP),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("uid", id).put("name", name).put("description", description)
        .put("ingredients", ingredients).put("directions", directions).put("notes", notes)
        .put("nutritional_info", nutrition).put("servings", servings)
        .put("prep_time", prepTime).put("cook_time", cookTime).put("total_time", totalTime)
        .put("source", source).put("source_url", sourceUrl).put("categories", JSONArray(categories))
        .put("rating", rating).put("photo", photo)
        .apply { if (photoSource.isNotEmpty()) put("photo_source", photoSource).put("photo_box", JSONArray(photoBox.map { it.toDouble() })) }
        .put("photos", JSONArray(photos.map { JSONObject().put("filename", it).put("name", it) }))
        .put("original", original).put("image_url", imageUrl).put("created", created)
        .put("cook_history", JSONArray(history.map {
            JSONObject().put("time", it.time).put("auto", it.auto).put("note", it.note).put("photos", JSONArray(it.photos))
        }))

    /** Last time cooked (epoch ms), 0 if never. */
    val cooked get() = history.maxOfOrNull { it.time } ?: 0L

    companion object {
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        private val SAFE_ID = Regex("[A-Za-z0-9-]{1,64}")
        val SAFE_FILE = Regex("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,99}")

        /** Ids and file names come from imported files, so anything that could escape the recipe folder is dropped. */
        fun fromJson(j: JSONObject) = Recipe(
            id = j.str("uid").takeIf { SAFE_ID.matches(it) } ?: UUID.randomUUID().toString().uppercase(),
            name = j.str("name"), description = j.str("description"),
            ingredients = j.str("ingredients"), directions = j.str("directions"), notes = j.str("notes"),
            nutrition = j.str("nutritional_info"), servings = j.str("servings"),
            prepTime = j.str("prep_time"), cookTime = j.str("cook_time"), totalTime = j.str("total_time"),
            source = j.str("source"), sourceUrl = j.str("source_url"),
            categories = strings(j.opt("categories")).filter { it.isNotBlank() },
            rating = j.optInt("rating").coerceIn(0, 5),
            photo = j.str("photo").takeIf { SAFE_FILE.matches(it) }.orEmpty(),
            photoSource = j.str("photo_source").takeIf { SAFE_FILE.matches(it) }.orEmpty(),
            photoBox = j.optJSONArray("photo_box")?.let { a -> (0 until a.length()).map { a.optDouble(it).toFloat().coerceIn(0f, 1f) } }
                ?.takeIf { it.size == 4 && it[0] < it[2] && it[1] < it[3] }.orEmpty(),
            photos = j.optJSONArray("photos")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it)?.str("filename")?.takeIf { n -> SAFE_FILE.matches(n) } }
            }.orEmpty(),
            original = j.str("original"), imageUrl = j.str("image_url"),
            history = j.optJSONArray("cook_history")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
                    Cooking(o.optLong("time"), o.optBoolean("auto"), o.str("note"), strings(o.opt("photos")).filter { SAFE_FILE.matches(it) })
                }.sortedByDescending { it.time }
            }.orEmpty(),
            created = j.str("created").ifEmpty { LocalDateTime.now().format(STAMP) },
        )
    }
}

/** One time a recipe was cooked. [auto] = logged because it was open a while; false = you said you cooked it. */
data class Cooking(val time: Long, val auto: Boolean, val note: String = "", val photos: List<String> = emptyList())

fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)

private fun strings(v: Any?): List<String> = when (v) {
    is JSONArray -> (0 until v.length()).flatMap { strings(v.opt(it)) }
    is String -> listOf(v)
    is Number -> listOf(v.toString())
    else -> emptyList()
}

/** Reads a .paprikarecipes export (for moving over from Paprika): a zip of gzipped JSON recipes, photos inlined as base64. */
fun readPaprika(input: InputStream, each: (JSONObject) -> Unit) = ZipInputStream(input).let { zip ->
    generateSequence { zip.nextEntry }.filter { !it.isDirectory }.forEach {
        each(JSONObject(GZIPInputStream(zip).bufferedReader().readText())) // not closed: that would close the zip
    }
}

// ---------- Other apps' recipe files ----------

/**
 * A recipe from another app's JSON: Mela (.melarecipe) or schema.org Recipe JSON (Nextcloud Cookbook,
 * Mealie, Tandoor and most others that export "JSON-LD"). Null when it's neither.
 */
fun foreignRecipe(text: String): Recipe? {
    val j = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return recipeFromLd(listOf(text), "")
    if (j.has("title") && j.opt("ingredients") is String) {
        val link = j.str("link")
        return Recipe(
            name = j.str("title"), description = j.str("text"),
            // Mela marks group headings with "#".
            ingredients = j.str("ingredients").lines().joinToString("\n") { l ->
                if (l.trimStart().startsWith("#")) l.trimStart('#', ' ').trimEnd(':') + ":" else l
            },
            directions = j.str("instructions"), notes = j.str("notes"), nutrition = j.str("nutrition"),
            servings = j.str("yield"), prepTime = j.str("prepTime"), cookTime = j.str("cookTime"), totalTime = j.str("totalTime"),
            categories = strings(j.opt("categories")), sourceUrl = link, source = if (link.isBlank()) "" else host(link),
        )
    }
    return recipeFromLd(listOf(text), j.str("url"))?.copy(categories = strings(j.opt("recipeCategory")).filter { it.isNotBlank() })
}

// ---------- Quantities and scaling ----------

private val FRACTIONS = mapOf(
    '½' to 1.0 / 2, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3, '¼' to 1.0 / 4, '¾' to 3.0 / 4, '⅛' to 1.0 / 8,
    '⅜' to 3.0 / 8, '⅝' to 5.0 / 8, '⅞' to 7.0 / 8, '⅙' to 1.0 / 6, '⅚' to 5.0 / 6, '⅕' to 1.0 / 5,
)
private const val UF = "½⅓⅔¼¾⅛⅜⅝⅞⅙⅚⅕"
private const val NUM = """(?:\d+\s+(?:and\s+)?\d+/\d+|\d+/\d+|\d+(?:\s+and)?\s*[$UF]|[$UF]|\d+(?:\.\d+)?|\.\d+)"""
private const val AMOUNT = """$NUM(?:\s*(?:-|–|to)\s*$NUM)?(?![\d/-])"""
private val NUM_RE = Regex(NUM)
/** Leading amount, after an optional bullet: "1 1/2", "½", "2-3", "4 to 6". "2-inch" and "1/2-inch" are sizes, not amounts. */
private val QTY = Regex("""^(\s*(?:[-•*▢]\s*)?(?:(?:about|approx\.?|approximately|up to|scant|heaping|generous)\s+)?)($AMOUNT)""", RegexOption.IGNORE_CASE)
private const val UNITS = """g|gr|grams?|kg|kilograms?|mg|ml|l|lit(?:er|re)s?|millilit(?:er|re)s?|oz|ounces?|fl\.?\s?oz|lbs?|pounds?|cups?|tbsps?|tablespoons?|tsps?|teaspoons?|sticks?|pints?|quarts?"""
private val PAREN = Regex("""\(([^()]*)\)""")
/** Inside parentheses only amounts with a unit scale: "(30ml)", "(5 ounces/142 grams)"; not "(120-130° F)" or "(2 inch)". */
private val UNIT_AMOUNT = Regex("""(?<![\d.])($AMOUNT)(?=\s*(?:$UNITS)\b)""", RegexOption.IGNORE_CASE)
private val METRIC = Regex("""^\s*(?:g|gr|kg|mg|ml|mL|cl|dl|l|L|grams?|kilograms?|millilit(?:er|re)s?|lit(?:er|re)s?)\b""")

fun parseNum(s: String): Double {
    val t = s.trim()
    FRACTIONS[t.last()]?.let { return (t.dropLast(1).trim().removeSuffix("and").trim().toIntOrNull() ?: 0) + it }
    return t.split(Regex("\\s+")).filter { it != "and" }.sumOf { p ->
        if ('/' in p) p.substringBefore('/').toDouble() / p.substringAfter('/').toDouble() else p.toDouble()
    }
}

/** Kitchen-friendly: 1.5 -> "1 1/2", 0.33 -> "1/3"; decimals for metric amounts, whole numbers from 20 up. */
fun fmtNum(x: Double, decimal: Boolean = false): String {
    if (decimal) return "%.2f".format(Locale.US, x).trimEnd('0').trimEnd('.')
    if (x >= 20) return x.roundToInt().toString()
    val whole = x.toInt()
    val (n, d) = listOf(0 to 1, 1 to 8, 1 to 4, 1 to 3, 3 to 8, 1 to 2, 5 to 8, 2 to 3, 3 to 4, 7 to 8, 1 to 1)
        .minBy { abs(x - whole - it.first.toDouble() / it.second) }
    if (abs(x - whole - n.toDouble() / d) > 0.03) return fmtNum(x, true)
    val w = whole + if (n == d) 1 else 0
    return when {
        n == 0 || n == d -> "$w"
        w == 0 -> "$n/$d"
        else -> "$w $n/$d"
    }
}

private fun scaleAmount(q: String, f: Double, decimal: Boolean) = NUM_RE.replace(q) { m ->
    val v = parseNum(m.value) * f
    if (v.isFinite() && v > 0) fmtNum(v, decimal || '.' in m.value) else m.value
}

/**
 * The leading amount, plus every later amount that has a unit: "(30ml)", "about 3 1/2 cups", "plus 2 tablespoons".
 * A parenthesis right after the count is a package size and stays: "2 (14 ounce) cans".
 */
private fun amounts(line: String): Pair<MatchResult?, List<MatchResult>> {
    val lead = QTY.find(line)
    var from = lead?.range?.last?.plus(1) ?: 0
    if (lead != null) PAREN.find(line, from)?.takeIf { line.substring(from, it.range.first).isBlank() }?.let { from = it.range.last + 1 }
    return lead to UNIT_AMOUNT.findAll(line, from).toList()
}

/** Scales every amount in an ingredient line: "1 pound flour, about 3 1/2 cups" x2 -> "2 pound flour, about 7 cups". */
fun scaleLine(line: String, f: Double): String {
    if (f == 1.0) return line
    val (lead, rest) = amounts(line)
    val out = StringBuilder()
    var at = 0
    fun metricAfter(m: MatchResult) = METRIC.containsMatchIn(line.substring(m.range.last + 1))
    if (lead != null) {
        out.append(lead.groupValues[1]).append(scaleAmount(lead.groupValues[2], f, metricAfter(lead)))
        at = lead.range.last + 1
    }
    for (a in rest) {
        out.append(line, at, a.range.first).append(scaleAmount(a.value, f, metricAfter(a)))
        at = a.range.last + 1
    }
    return out.append(line.substring(at)).toString()
}

/** The parts of a line to draw bold: its amounts. */
fun amountRanges(line: String): List<IntRange> = amounts(line).let { (lead, rest) ->
    listOfNotNull(lead?.let { 0..it.range.last }) + rest.map { it.range }
}

/** "0.5 teaspoon salt" -> "1/2 teaspoon salt", as sites mean it; metric amounts stay decimal. */
fun prettyAmount(line: String): String {
    val m = QTY.find(line) ?: return line
    val tail = line.substring(m.range.last + 1)
    if ('.' !in m.groupValues[2] || METRIC.containsMatchIn(tail)) return line
    return m.groupValues[1] + NUM_RE.replace(m.groupValues[2]) { fmtNum(parseNum(it.value)) } + tail
}

/** Where the leading amount ends, so it can be drawn bold. */
fun qtyEnd(line: String) = QTY.find(line)?.range?.last?.plus(1) ?: 0

/** "For the sauce:" style group headings inside an ingredient or direction list. */
fun isHeader(line: String) = line.trimEnd().endsWith(":") && line.length < 60 && qtyEnd(line) == 0

/** Directions as steps: blank-line separated paragraphs, or one per line when there are no blank lines. */
fun steps(directions: String): List<String> {
    val paras = directions.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
    return if (paras.size == 1) paras[0].lines().map { it.trim() }.filter { it.isNotEmpty() } else paras
}

// ---------- Timers in directions ----------

private val WORDS = linkedMapOf(
    "forty-five" to 45, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "sixty" to 60, "one" to 1,
    "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
    "an" to 1, "a" to 1,
)
private val DURATION = Regex(
    """\b(\d+(?:\.\d+)?|${WORDS.keys.joinToString("|")})(?:\s*(?:-|–|to)\s*\d+(?:\.\d+)?)?\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)(?:\s+(?:and\s+)?(\d+)\s*(minutes?|mins?|seconds?|secs?))?\b""",
    RegexOption.IGNORE_CASE,
)

/** Every "4 minutes" / "1 to 2 hours" / "an hour" in [text], with its length in seconds (the low end of a range). */
fun timers(text: String): List<Pair<IntRange, Int>> = DURATION.findAll(text).mapNotNull { m ->
    val n = m.groupValues[1].lowercase().let { WORDS[it]?.toDouble() ?: it.toDoubleOrNull() } ?: return@mapNotNull null
    fun secs(unit: String) = if (unit.startsWith("h", true)) 3600 else if (unit.startsWith("m", true)) 60 else 1
    // "1 hour 35 minutes" is one timer; the second part only counts when it's a smaller unit.
    val extra = m.groupValues[3].toIntOrNull()?.takeIf { secs(m.groupValues[4]) < secs(m.groupValues[2]) }?.times(secs(m.groupValues[4])) ?: 0
    m.range to (n * secs(m.groupValues[2])).roundToInt() + extra
}.filter { it.second > 0 }.toList()

// ---------- Plain text (a text message, OCR of a recipe card) ----------

private val ING_HDR = Regex("""(?i)^(ingredients?|you(?:'|’)?ll need|what you(?:'|’)?ll need|you need)\s*:?$""")
private val DIR_HDR = Regex("""(?i)^(directions?|instructions?|method|steps|preparation|how to make(?: it)?)\s*:?$""")
private val NOTE_HDR = Regex("""(?i)^(notes?|tips?)\s*:?$""")
private val SERVES = Regex("""(?i)^(?:serves|servings|yield|yields|makes)\b\s*:?\s*(.+)$""")
private val STEP_NUM = Regex("""(?i)^\s*(?:\d+[.)]\s|step\s*\d)""")
private val STEP_PREFIX = Regex("""(?i)^\s*(?:[-•*▢◦·]|\d+[.)]|step\s*\d+[:.]?)\s*""")
private val INLINE_ING = Regex("""(?i)^ingredients?\s*:\s*(.+,.+)$""")
private val BULLET = Regex("""^\s*[-•*▢◦·]\s*""")

fun looksLikeIngredient(l: String): Boolean {
    if (l.isBlank() || l.length > 80 || STEP_NUM.containsMatchIn(l)) return false
    if (QTY.containsMatchIn(l) || MISREAD_AMOUNT.containsMatchIn(l)) return true
    return l.length <= 50 && (BULLET.containsMatchIn(l) || l.contains("to taste", ignoreCase = true))
}

/**
 * Splits free text into a recipe. Uses "Ingredients"/"Directions" headings when present; otherwise lines that
 * start with an amount are ingredients and the rest are steps. The first short line that isn't an ingredient is the name.
 */
fun parseText(text: String): Recipe {
    val lines = text.lines().map { it.trim() }
    val headed = lines.any { ING_HDR.matches(it) || INLINE_ING.matches(it) || DIR_HDR.matches(it) }
    var name = ""
    var servings = ""
    val ing = mutableListOf<String>()
    val dir = mutableListOf<String>()
    val notes = mutableListOf<String>()
    val nutrition = mutableListOf<String>()
    val intro = mutableListOf<String>()
    val times = mutableMapOf<String, String>()
    val meta = mutableListOf<String>()
    var section = 0
    var stepsBegan = false // a numbered step: from here on it's all directions
    var listed = false // inside "Ingredients: salt, onion, garlic," running over several lines
    var before = 0
    val lastStep = lines.indexOfLast { STEP_NUM.containsMatchIn(it) }
    for ((i, l) in lines.withIndex()) {
        val inline = INLINE_ING.matchEntire(l)
        if (inline != null || listed) {
            val list = inline?.groupValues?.get(1) ?: l
            if (inline != null) before = section
            val (items, rest) = list.split(Regex("""\.\s+"""), limit = 2).let { it[0] to it.getOrNull(1) }
            ing += items.split(',').map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
            listed = list.trimEnd().endsWith(",")
            if (!listed) { section = before; rest?.let { if (section == 3) notes += it } }
            continue
        }
        if (ING_HDR.matches(l)) { section = 1; continue }
        if (DIR_HDR.matches(l)) { section = 2; continue }
        if (NOTE_HDR.matches(l)) { section = 3; continue }
        // "Serves 4 (serving size: about 1 cup soup and" wraps onto the next line.
        if (servings.count { it == '(' } > servings.count { it == ')' }) { servings += " $l"; continue }
        val serves = SERVES.matchEntire(l)
        if (serves != null && servings.isEmpty()) { servings = serves.groupValues[1]; continue }
        val time = TIME_LINE.matchEntire(l)
        if (time != null) { times.putIfAbsent(time.groupValues[1].lowercase(), time.groupValues[2]); continue }
        if (META_LINE.containsMatchIn(l)) { meta += l; continue }
        if (isNutrition(l)) { nutrition += l; continue }
        if (nutrition.isNotEmpty() && !headed) { notes += l; continue } // credits and ads after a magazine's nutrition facts
        if (name.isEmpty() && section == 0 && l.isNotEmpty() && l.length <= 80 && !looksLikeIngredient(l)) { name = l; continue }
        // A wrapped ingredient: "1 3/4 cups broccoli florets, coarsely" / "chopped (about 8 ounces)". Only long
        // lines wrap, so "2 eggs" / "salt" stay two ingredients.
        val wrapped = ing.lastOrNull().orEmpty().length >= 20 && dir.isEmpty() && (section == 1 || section == 0 && !headed) &&
            l.firstOrNull()?.let { it.isLowerCase() || it == '(' } == true && !looksLikeIngredient(l)
        if (!headed && STEP_NUM.containsMatchIn(l)) stepsBegan = true
        // Numbered steps with no "Directions" heading over them; past the last one, after a blank line, the rest
        // is notes: a label's warnings, a video's links.
        if (headed && section < 2 && STEP_NUM.containsMatchIn(l)) section = 2
        if (section == 2 && i > lastStep && lastStep >= 0 && dir.lastOrNull()?.isEmpty() == true && l.isNotEmpty()) section = 3
        when {
            wrapped -> ing[ing.lastIndex] += " $l"
            section == 1 -> ing += l
            section == 2 -> dir += l
            section == 3 -> notes += l
            headed -> intro += l
            l.isNotEmpty() && !stepsBegan && looksLikeIngredient(l) -> ing += l
            ing.isEmpty() && dir.isEmpty() -> intro += l // a magazine's blurb above the ingredients
            else -> dir += l
        }
    }
    if (!headed && ing.isEmpty()) { dir.addAll(0, intro); intro.clear() } // nothing but steps
    return Recipe(
        name = name.trimEnd(':'),
        description = intro.filter { it.isNotEmpty() }.joinToString(" "),
        ingredients = ing.filter { it.isNotEmpty() }.joinToString("\n") { it.replace(BULLET, "") },
        directions = paragraphs(dir),
        notes = listOf(paragraphs(notes), meta.joinToString("\n")).filter { it.isNotEmpty() }.joinToString("\n\n"),
        nutrition = nutrition.joinToString(" "),
        servings = servings,
        prepTime = times["prep"].orEmpty(), cookTime = times["cook"].orEmpty(), totalTime = times["total"].orEmpty(),
    )
}

/** "Prep Time 5 minutes", "Cook: 2 hours": a recipe card's details box. */
private val TIME_LINE = Regex("""^(Prep|Cook|Total|PREP|COOK|TOTAL)(?:\s+(?:[Tt]ime|TIME)\s*:?|\s*:)\s*(\d.*(?:min|hour|hr|MIN|HOUR|HR).*)$""")
/** "Course Beverages", "Author Brandie Skibinski": details worth keeping, not part of the method. */
private val META_LINE = Regex("""(?i)^(?:course|cuisine|author|keywords?)\b\s*:?\s*\S""")

/** "CALORIES 160; FAT 7.4g (sat 4.5g, mono 2.1g)" and its wrapped lines. */
private fun isNutrition(l: String) =
    CALORIES.containsMatchIn(l) || GRAMS.findAll(l).count() >= 2
private val CALORIES = Regex("""(?i)^calories\b\W*\d""")
private val GRAMS = Regex("""\d(?:\.\d+)?\s?m?g\b""")

// Printed fraction glyphs often come back as "V2" (½), "Va" (¼), "Ve" (⅛), "Ja" (¾); only trusted in front of a measure.
private const val MEASURE = """(?=(?:cups?|teaspoons?|tablespoons?|tsp|tbsp|pounds?|lbs?|ounces?|oz|quarts?|pints?)\b)"""
private val OCR_HALF = Regex("""^(?:[•▢◦·]\s*)?[VY]\s?2\s+$MEASURE""")
private val OCR_QUARTER = Regex("""^(?:[•▢◦·]\s*)?[VY]\s?[aA4]\s+$MEASURE""")
private val OCR_EIGHTH = Regex("""^(?:[•▢◦·]\s*)?[VY][e8]\s+$MEASURE""")
private val OCR_THREE_QUARTERS = Regex("""^(?:[•▢◦·]\s*)?Ja\s+$MEASURE""")
/** "Ve teaspoon salt": an amount the reader couldn't make out, but a measure right after it. */
private val MISREAD_AMOUNT = Regex("""^\S{1,3}\s+$MEASURE""", RegexOption.IGNORE_CASE)

/** "over soup. Yield: 4 servings (serving": a magazine runs the yield on after the last step. */
private val YIELD_MID_LINE = Regex("""(?<=[.!?])\s+(?=(?:Yield|Serves|Makes)\b)""")

/** Fixes spaces OCR tends to drop: "11/2 cups" -> "1 1/2 cups", "Bake1 hour" -> "Bake 1 hour". */
fun cleanOcr(text: String) = text.replace('⁄', '/').replace(YIELD_MID_LINE, "\n").lines().joinToString("\n") { l ->
    l.replace(Regex("""^(\s*)[lLI|]?/([2348])\s""")) { "${it.groupValues[1]}1/${it.groupValues[2]} " }
        .replace(Regex("""^(\s*)[lI|](?=\s+(?:[cCtT]\.?\s|$MEASURE))""")) { "${it.groupValues[1]}1" } // "l c milk"
        .replace(Regex("""(?<=\s)l(?=\s+$MEASURE)"""), "1") // "makes approximately l quart"
        .replace(OCR_HALF) { "1/2 " }.replace(OCR_QUARTER) { "1/4 " }.replace(OCR_EIGHTH) { "1/8 " }.replace(OCR_THREE_QUARTERS) { "3/4 " }.replace(Regex("""^(\s*\d)([1-7]/[2348])\b""")) { m ->
        val (n, d) = m.groupValues[2].split('/').map { it.toInt() }
        if (n < d) "${m.groupValues[1]} ${m.groupValues[2]}" else m.value
    }.replace(Regex("""([a-zA-Z])(\d)"""), "$1 $2")
}

/** Joins wrapped lines back into steps: a new step starts after a blank line, a numbered/bulleted line, or a full stop. */
private fun paragraphs(lines: List<String>): String {
    // Numbered steps only break at the next number: a sentence can end mid-step at the end of a line.
    val numbered = lines.any { STEP_NUM.containsMatchIn(it) }
    val out = mutableListOf<String>()
    var cur = ""
    for (l in lines) {
        val s = l.replace(STEP_PREFIX, "")
        when {
            l.isBlank() -> { if (cur.isNotEmpty()) out += cur; cur = "" }
            cur.isEmpty() -> cur = s
            STEP_PREFIX.containsMatchIn(l) || !numbered && cur.last() in ".!?:)" -> { out += cur; cur = s }
            else -> cur += " $s"
        }
    }
    if (cur.isNotEmpty()) out += cur
    return out.joinToString("\n\n")
}

// ---------- Web pages (schema.org Recipe in JSON-LD) ----------

private val LD_JSON = Regex("""<script[^>]*application/ld\+json[^>]*>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val OG_IMAGE = listOf(
    Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)""", RegexOption.IGNORE_CASE),
    Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:image["']""", RegexOption.IGNORE_CASE),
)

fun ldJsonBlocks(html: String) = LD_JSON.findAll(html).map { it.groupValues[1] }.toList()
fun ogImage(html: String) = OG_IMAGE.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1) }.orEmpty()

/** Finds a schema.org Recipe among a page's JSON-LD blocks; null when the page has none worth saving. */
fun recipeFromLd(blocks: List<String>, url: String, fallbackImage: String = ""): Recipe? {
    val r = blocks.firstNotNullOfOrNull { runCatching { findRecipe(JSONTokener(it.trim()).nextValue()) }.getOrNull() } ?: return null
    val ingredients = strings(r.opt("recipeIngredient") ?: r.opt("ingredients")).map { prettyAmount(cleanHtml(it)) }.filter { it.isNotBlank() }
    val steps = howTo(r.opt("recipeInstructions"))
    if (ingredients.isEmpty() && steps.isEmpty()) return null
    val image = image(r.opt("image")).ifBlank { fallbackImage }
    return Recipe(
        name = cleanHtml(r.str("name")),
        description = cleanHtml(r.str("description")),
        ingredients = ingredients.joinToString("\n"),
        directions = steps.joinToString("\n\n"),
        servings = cleanHtml(strings(r.opt("recipeYield")).maxByOrNull { it.length }.orEmpty()),
        prepTime = isoDuration(r.str("prepTime")),
        cookTime = isoDuration(r.str("cookTime")),
        totalTime = isoDuration(r.str("totalTime")),
        nutrition = r.optJSONObject("nutrition")?.let { n ->
            n.keys().asSequence().filter { !it.startsWith("@") && n.str(it).isNotBlank() }.joinToString("\n") { k ->
                Regex("([a-z])([A-Z])").replace(k.removeSuffix("Content"), "$1 $2").lowercase()
                    .replaceFirstChar { it.uppercase() } + ": " + n.str(k)
            }
        }.orEmpty(),
        source = host(url),
        sourceUrl = url,
        imageUrl = if (image.isBlank()) "" else runCatching { URI(url).resolve(image.trim()).toString() }.getOrDefault(image),
    )
}

private fun findRecipe(v: Any?): JSONObject? = when (v) {
    is JSONArray -> (0 until v.length()).firstNotNullOfOrNull { findRecipe(v.opt(it)) }
    is JSONObject -> v.takeIf { t -> t.opt("@type").let { it == "Recipe" || strings(it).contains("Recipe") } }
        ?: findRecipe(v.opt("@graph")) ?: findRecipe(v.opt("mainEntity"))
    else -> null
}

private fun howTo(v: Any?): List<String> = when (v) {
    is String -> cleanHtml(v).lines().filter { it.isNotBlank() }
    is JSONArray -> (0 until v.length()).flatMap { howTo(v.opt(it)) }
    is JSONObject -> if (v.has("itemListElement")) {
        listOfNotNull(cleanHtml(v.str("name")).takeIf { it.isNotBlank() }?.let { it.trimEnd(':') + ":" }) + howTo(v.opt("itemListElement"))
    } else howTo(v.opt("text") ?: v.opt("name"))
    else -> emptyList()
}

private fun image(v: Any?): String = when (v) {
    is String -> v
    is JSONArray -> if (v.length() > 0) image(v.opt(0)) else ""
    is JSONObject -> image(v.opt("url") ?: v.opt("contentUrl"))
    else -> ""
}

/** "PT1H20M" -> "1 hr 20 mins". Anything else is returned as written. */
fun isoDuration(s: String): String {
    val m = Regex("""P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:[\d.]+S)?)?""").matchEntire(s.trim()) ?: return s.trim()
    val mins = (m.groupValues[1].toIntOrNull() ?: 0) * 1440 + (m.groupValues[2].toIntOrNull() ?: 0) * 60 + (m.groupValues[3].toIntOrNull() ?: 0)
    val h = mins / 60
    val mm = mins % 60
    return listOfNotNull(
        if (h > 0) "$h hr" + if (h > 1) "s" else "" else null,
        if (mm > 0) "$mm min" + if (mm > 1) "s" else "" else null,
    ).joinToString(" ")
}

private val ENTITIES = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "deg" to "°",
    "frac12" to "½", "frac14" to "¼", "frac34" to "¾", "ndash" to "–", "mdash" to "—", "rsquo" to "’",
    "lsquo" to "‘", "ldquo" to "“", "rdquo" to "”", "hellip" to "…", "eacute" to "é", "times" to "×",
)
private val ENTITY = Regex("""&(#[xX][0-9a-fA-F]+|#\d+|[a-zA-Z]+\d*);""")

/** Tags out, entities decoded (twice, for sites that double-encode), whitespace tidied. */
fun cleanHtml(s: String): String {
    var t = s.replace(Regex("(?i)<br\\s*/?>|</p>|</li>"), "\n").replace(Regex("<[^>]+>"), "")
    repeat(2) {
        t = ENTITY.replace(t) { m ->
            val e = m.groupValues[1]
            val code = when {
                e.startsWith("#x", true) -> e.drop(2).toIntOrNull(16)
                e.startsWith("#") -> e.drop(1).toIntOrNull()
                else -> null
            }
            code?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: ENTITIES[e] ?: m.value
        }
    }
    return t.replace(Regex("[ \\t\\u00A0]+"), " ").lines().joinToString("\n") { it.trim() }.trim()
}

fun host(url: String) = runCatching { URI(url.trim()).host.removePrefix("www.") }.getOrNull().orEmpty()

/** Same page, ignoring http/https, www, trailing slash and #fragment. */
fun sameUrl(a: String, b: String): Boolean {
    fun norm(u: String) = u.trim().substringBefore('#').removeSuffix("/").replaceFirst("http://", "https://").replaceFirst("://www.", "://")
    return a.isNotBlank() && norm(a) == norm(b)
}

// ---------- Categories: short, broad ones guessed from the recipe's name ----------

/** Checked in this order; Mains only when nothing else fits ("Chicken Soup" is a soup, "Pizza Dough" a bread). */
private val CATEGORY_WORDS = listOf(
    "Breakfast" to "breakfast, pancake, waffle, french toast, granola, oatmeal, oats, muffin, scone, bagel, omelet, omelette, frittata, quiche, crepe, hash brown, cinnamon roll, porridge",
    "Breads" to "bread, bagel, naan, biscuit, focaccia, brioche, baguette, sourdough, pizza dough, tortilla, pita, flatbread, loaf, bun, challah, pretzel, dinner roll",
    "Soups" to "soup, stew, chili, chowder, bisque, broth, ramen, pho, gumbo",
    "Salads" to "salad, slaw, coleslaw",
    "Sides" to "side, mashed, fries, pilaf, gratin, stuffing, mac and cheese, potato, roasted vegetables, green bean, asparagus, brussels sprout, broccoli, corn, cornbread",
    "Snacks" to "snack, appetizer, dip, hummus, guacamole, nachos, popcorn, cracker, bite, trail mix, deviled egg, bruschetta, jerky, takoyaki, spring roll, egg roll, wing",
    "Desserts" to "dessert, cake, cupcake, cheesecake, cookie, brownie, blondie, pie, tart, frosting, icing, ice cream, gelato, sorbet, pudding, custard, mousse, tiramisu, fudge, toffee, candy, caramel, cobbler, crumble, shortbread, madeleine, macaron, truffle, whipped cream, meringue, donut, doughnut, sundae, biscotti, panna cotta, cannoli, baklava, flan, pavlova, gingerbread, snickerdoodle, springerle, cinnamon roll, bar, babka, curd, frozen yogurt, candied",
    "Drinks" to "drink, shake, milkshake, smoothie, latte, coffee, tea, lemonade, cocktail, hot chocolate, cocoa, juice, punch, margarita, sangria, chai, horchata, mocktail, mocha, frappuccino",
    "Sauces" to "sauce, dressing, gravy, mayo, aioli, pesto, salsa, marinade, glaze, rub, spice mix, seasoning, vinaigrette, ketchup, chutney, jam, syrup",
    "Mains" to "dinner, chicken, beef, pork, steak, salmon, shrimp, fish, tofu, turkey, lamb, pasta, spaghetti, lasagna, noodle, pizza, burger, taco, fajita, curry, casserole, enchilada, meatball, meatloaf, bowl, stir fry, sandwich, burrito, rib, roast, dumpling, risotto, fried rice, sushi, tilapia, cod, halibut, brisket, sausage, bacon, eggplant, paneer, grilled cheese, kabob, kebab",
).map { (c, words) -> c to words.split(", ") }

/** A few short, broad categories from the recipe's name: "Chocolate Chip Cookies" → Desserts. */
fun guessCategories(name: String): List<String> {
    // "Spicy Mayo for Sushi" is a sauce, "Tilapia with Curry Sauce" a main: the dish comes first, if it says anything.
    name.lowercase().split(" for ", " with ").takeIf { it.size > 1 }?.let { guessCategories(it[0]).ifEmpty { null } }?.let { return it }
    val plain = java.text.Normalizer.normalize(name.lowercase(), java.text.Normalizer.Form.NFD) // tiramisù → tiramisu
    val words = " " + plain.replace(Regex("[^a-z]+"), " ").trim() + " "
    fun has(w: String) = listOf("", "s", "es").any { " $w$it " in words }
    val found = CATEGORY_WORDS.filter { (_, ws) -> ws.any(::has) }.map { it.first }
    return (if (found.size > 1) found - "Mains" else found).take(2)
}

/** What other apps call the same categories ("Main Dishes", "Cookies"), so imports join the short set. */
private val SAME_AS = mapOf(
    "Mains" to "main, mains, main dish, main dishes, main course, main courses, entree, entrees, dinner, dinners",
    "Desserts" to "dessert, cookies, cakes, pies, ice cream, sweets, baking, candy",
    "Snacks" to "snack, appetizer, appetizers, starters, finger food",
    "Sides" to "side, side dish, side dishes",
    "Soups" to "soup, soups and stews, stews",
    "Salads" to "salad",
    "Breads" to "bread",
    "Drinks" to "drink, beverage, beverages, cocktails, smoothies",
    "Sauces" to "sauce, condiments, dressings, spices",
).flatMap { (c, others) -> others.split(", ").map { it to c } }.toMap()

/**
 * Fills in categories for a recipe that has none, and folds other apps' names into the short set.
 * Run on new and imported recipes (and once on update); categories you set later are left alone.
 */
fun withCategories(r: Recipe) =
    if (r.categories.isEmpty()) r.copy(categories = guessCategories(r.name))
    else r.copy(categories = r.categories.map { SAME_AS[it.trim().lowercase()] ?: it }.distinct())

// ---------- Reading a photographed page ----------

/** A line of text read off a photo, where it sat, and how sure the reader was of it (0–1). */
data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int, val confidence: Float = 1f)

/** What was read off one photo: the title (biggest print), the text in reading order, and the rest (page furniture). */
data class OcrPage(val title: String, val text: String, val aside: String)

/**
 * Joins the words of one recognised line into pieces, splitting where there's a wide gap or where the line runs on
 * across the [gutter] between two columns ("1/2 cup chopped carrot   broccoli is tender").
 */
fun splitLine(words: List<OcrLine>, gutter: Int? = null): List<OcrLine> {
    val out = mutableListOf<OcrLine>()
    for (w in words.sortedBy { it.left }) {
        val last = out.lastOrNull()
        val h = maxOf(w.bottom - w.top, 1)
        val gap = w.left - (last?.right ?: 0)
        val acrossGutter = gutter != null && last != null && last.right < gutter && w.left >= gutter - h && gap > h / 2
        if (last != null && gap < h * 3 / 2 && !acrossGutter) out[out.lastIndex] = last.copy(
            text = last.text + " " + w.text, top = minOf(last.top, w.top), right = maxOf(last.right, w.right), bottom = maxOf(last.bottom, w.bottom))
        else out += w
    }
    return out
}

/**
 * Puts the text of a photographed page in reading order; [blocks] are the reader's blocks of lines of words.
 * Magazines and cookbooks set recipes in columns: where several lines start at the same place right of the middle,
 * that's a gutter, and lines are cut there. A line that still crosses it (a title, a blurb) is read across, and
 * between those the left column is read before the right. Blocks in all capitals (running heads, "30 MAGAZINE
 * MAY 2013", bylines) are moved aside, unless the whole page is in capitals like a typed card. The tallest line is the title.
 */
fun readPage(read: List<List<List<OcrLine>>>): OcrPage {
    // The reader sometimes returns a piece of a line twice (a lone "1/4" over "1/4 teaspoon pepper"), and specks
    // at the page's edge as a letter.
    val lines = read.flatten().filter { it.isNotEmpty() }
    fun box(l: List<OcrLine>) = intArrayOf(l.minOf { it.left }, l.minOf { it.top }, l.maxOf { it.right }, l.maxOf { it.bottom })
    fun inside(a: IntArray, b: IntArray): Boolean {
        val w = minOf(a[2], b[2]) - maxOf(a[0], b[0]); val h = minOf(a[3], b[3]) - maxOf(a[1], b[1])
        return w > 0 && h > 0 && w.toLong() * h >= 0.8 * (a[2] - a[0]).toLong() * (a[3] - a[1])
    }
    val twice = lines.filter { l -> lines.any { m -> m !== l && m.size > l.size && inside(box(l), box(m)) } }
    val blocks = read.map { b -> b.filter { l -> l.isNotEmpty() && twice.none { it === l } } }
        .filter { b -> b.flatten().sumOf { w -> w.text.count(Char::isLetterOrDigit) } > 1 || b.flatten().any { w -> w.text.any(Char::isDigit) } }
    val words = blocks.flatten().flatten()
    if (words.isEmpty()) return OcrPage("", "", "")
    val left = words.minOf { it.left }
    val right = words.maxOf { it.right }
    val width = maxOf(right - left, 1)
    val gutter = blocks.flatten().flatMap { splitLine(it) }.map { it.left }
        .filter { it > left + width * 3 / 10 && it < left + width * 7 / 10 }
        .groupBy { (it - left) * 40 / width }.values.maxByOrNull { it.size }?.takeIf { it.size >= 3 }?.min()
    val bs = blocks.map { b -> b.flatMap { splitLine(it, gutter) } }.filter { it.isNotEmpty() }
    val all = labelled(bs.flatten())
    val mid = gutter ?: ((left + right) / 2)
    val slack = width / 20
    val heights = all.map { it.bottom - it.top }.sorted()
    fun caps(b: List<OcrLine>) = b.sumOf { l -> l.text.count(Char::isUpperCase) }.let { up -> up > 0 && up >= 8 * b.sumOf { l -> l.text.count(Char::isLowerCase) } } // "26 CoOKING LIGHT"
    val aside = if (bs.all(::caps)) emptySet() else bs.filter(::caps).flatten().toSet()
    // The biggest print, or else (a typed card) a short line in capitals at the top: "POUND CAKE", not "BY DAVID BONOM".
    val title = all.filter { it.confidence >= 0.6f && it.text.count(Char::isLetter) >= 4 && it.text.length <= 60 && !STEP_NUM.containsMatchIn(it.text) }
        .maxByOrNull { it.bottom - it.top }
        ?.takeIf { it.bottom - it.top >= heights[heights.size / 2] * 1.3 }
        ?: aside.filter { l -> l.text.none(Char::isDigit) && l.text.count(Char::isLetter) >= 4 && l.text.split(' ').size <= 5 && !l.text.startsWith("BY ") }
            .minByOrNull { it.top }?.takeIf { it.top < all.minOf { l -> l.top } + (all.maxOf { l -> l.bottom } - all.minOf { l -> l.top }) / 4 }

    val ordered = mutableListOf<OcrLine>()
    val l = mutableListOf<OcrLine>()
    val r = mutableListOf<OcrLine>()
    fun flush() { ordered += rows(l); ordered += rows(r); l.clear(); r.clear() }
    for (line in all.filter { it !== title && it !in aside }.sortedBy { it.top }) when {
        line.left < mid - slack && line.right > mid + slack -> { flush(); ordered += line }
        (line.left + line.right) / 2 < mid -> l += line
        else -> r += line
    }
    flush()
    // A numbered list set with a hanging indent ("1) Cut off…" / "   5% acidity…") ends at the first line that's
    // back at the numbers' margin without a number: a blank line there, so what follows isn't read as the last step.
    var margin: Int? = null
    var hung = false
    val text = mutableListOf<String>()
    for (x in ordered) {
        val h = x.bottom - x.top
        val m = margin
        when {
            STEP_NUM.containsMatchIn(x.text) -> margin = x.left
            m == null -> {}
            x.left > m + h / 2 -> hung = true
            hung -> { text += ""; margin = null; hung = false }
        }
        text += x.text
    }
    val name = title?.text.orEmpty().let { t -> if (t.any(Char::isLowerCase)) t else t.lowercase().split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) } }
    return OcrPage(name, text.joinToString("\n"),
        all.filter { it !== title && it in aside }.sortedBy { it.top }.joinToString("\n") { it.text })
}

/** One blob of ink in a crop: its box and its pixels (indexes into the crop). */
class Blob(val left: Int, val top: Int, val right: Int, val bottom: Int, val pixels: IntArray) {
    val height get() = bottom - top
}

/** A printed amount's ink in pieces: the whole number's digits, then the fraction's numerator and denominator. */
class FractionInk(val whole: List<Blob>, val num: Blob, val den: Blob)

/**
 * Printed fractions are often outside what the reader knows: a ¾ glyph (a small digit up, a slash, a small digit
 * down) comes back as one of its parts ("4", "V4", "Ja"), and a typeset 1⁄2 loses its thin slash ("12"). This finds
 * one in the ink: [ink] is a [w]×[h] crop around a line's leading amount, true where dark, and [start]..[end] is
 * where the reader put that word: the denominator is always in it, and blobs right of it are the next word.
 * Null if there's no fraction.
 */
fun findFraction(ink: BooleanArray, w: Int, h: Int, start: Int = 0, end: Int = w): FractionInk? {
    val seen = BooleanArray(ink.size)
    val blobs = mutableListOf<Blob>()
    val px = IntArray(ink.size)
    for (first in ink.indices) {
        if (!ink[first] || seen[first]) continue
        var n = 0; var i = 0
        px[n++] = first; seen[first] = true
        while (i < n) {
            val p = px[i++]; val x = p % w; val y = p / w
            for ((dx, dy) in NEIGHBOURS) { // 4-connected: a digit just touching the slash corner to corner stays apart
                val nx = x + dx; val ny = y + dy
                if (nx in 0 until w && ny in 0 until h && ink[ny * w + nx] && !seen[ny * w + nx]) { seen[ny * w + nx] = true; px[n++] = ny * w + nx }
            }
        }
        val mine = px.copyOf(n)
        blobs += Blob(mine.minOf { it % w }, mine.minOf { it / w }, mine.maxOf { it % w } + 1, mine.maxOf { it / w } + 1, mine)
    }
    // Cut-off neighbours (touching the crop's edge) and the next word aren't part of the amount.
    val inside = blobs.filter { it.left > 0 && it.top > 0 && it.right < w && it.bottom < h && it.left < end }
    val tall = inside.maxOfOrNull { it.height } ?: return null
    val parts = inside.filter { it.height >= tall * 0.3 && it.pixels.size >= tall * tall / 40 }.sortedBy { it.left }
    val top = parts.minOf { it.top }; val bottom = parts.maxOf { it.bottom }

    // Stacked: each digit well short of the full height, one up and one down; the slash and whole numbers run
    // (nearly) the full height. One digit over one: the leftmost piece up and the rightmost down (a thin slash can
    // break into bits between). A numerator (1, 3, 5, 7) stands taller than wide; a dot (an address-bar icon) doesn't.
    val small = parts.filter { it.height < (bottom - top) * 0.75 }
    val mid = (top + bottom) / 2
    val num = small.filter { (it.top + it.bottom) / 2 < mid }.minByOrNull { it.left }?.takeIf { it.height > (it.right - it.left) * 1.1 }
    val den = small.filter { (it.top + it.bottom) / 2 >= mid }.maxByOrNull { it.right }
    if (num != null && den != null && den.right > start && num.left < den.left && num.bottom <= den.top + den.height / 3)
        return FractionInk(parts.filter { it !in small && it.right <= num.left }, num, den)

    // Inline: digit, slash, digit, all full height. The slash is a thin stroke leaning right.
    fun lean(b: Blob): Double {
        val midY = (b.top + b.bottom) / 2
        val (up, down) = b.pixels.partition { it / w < midY }
        return if (up.isEmpty() || down.isEmpty()) 0.0 else (up.map { it % w }.average() - down.map { it % w }.average()) / b.height
    }
    fun thin(b: Blob) = b.pixels.size <= 0.25 * (b.right - b.left) * b.height
    val slash = parts.firstOrNull { it.height >= (bottom - top) * 0.7 && lean(it) >= 0.1 && thin(it) } ?: return null
    val centre = (slash.left + slash.right) / 2
    val n = parts.lastOrNull { it !== slash && (it.left + it.right) / 2 < centre } ?: return null
    val d = parts.firstOrNull { it !== slash && (it.left + it.right) / 2 > centre } ?: return null
    // Both digits are full height and in one piece: part of a broken one (faded type) would be misread.
    fun broken(b: Blob) = inside.any { it !== b && it !== slash && it.pixels.size >= 6 && it.left < b.right && it.right > b.left }
    if (d.right <= start || minOf(n.height, d.height) < (bottom - top) * 0.6 || broken(n) || broken(d)) return null
    return FractionInk(parts.filter { it.right <= n.left }, n, d)
}

private val NEIGHBOURS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)

/** The digits read off a redrawn [FractionInk] ("134" → "1 3/4"); null unless they fit its pieces and make a fraction. */
fun fractionText(a: FractionInk, read: String): String? {
    val d = read.filter(Char::isDigit)
    if (d.length != a.whole.size + 2) return null
    val n = d[a.whole.size].digitToInt()
    val v = d.last().digitToInt()
    if (n == 0 || n >= v) return null
    return listOf(d.take(a.whole.size), "$n/$v").filter { it.isNotEmpty() }.joinToString(" ")
}

/** A draft from what was read off each photo (blocks of lines of words): the first page's title, then every page's text. */
fun recipeFromOcr(pages: List<List<List<List<OcrLine>>>>): Recipe {
    val read = pages.map(::readPage)
    val title = read.firstOrNull { it.title.isNotEmpty() }?.title
    val r = parseText(cleanOcr(listOfNotNull(title).plus(read.map { it.text }).joinToString("\n")))
    val aside = read.map { it.aside }.filter { it.isNotBlank() }.joinToString("\n")
    return r.copy(notes = listOf(r.notes, aside).filter { it.isNotBlank() }.joinToString("\n\n"))
}

/**
 * A details box ("Course" … "Beverages", "Prep Time" … "5 minutes") sets each label and its value apart on one row,
 * often far enough to look like two columns. A short label with no digits and a short value right of it on the
 * same row become one line.
 */
private val LABEL = Regex("""[A-Z][a-z]+(?: [A-Z]?[a-z]+){0,2}""") // "Prep Time", "Cuisine"
private fun labelled(lines: List<OcrLine>): List<OcrLine> {
    fun short(l: OcrLine, n: Int) = l.text.split(' ').size <= n && l.text.length <= 30
    val used = mutableSetOf<OcrLine>()
    val out = mutableListOf<OcrLine>()
    for (a in lines.sortedBy { it.left }) {
        if (a in used) continue
        val h = a.bottom - a.top
        fun beside(it: OcrLine) = it !in used && it !== a && it.left > a.right - h / 2 && // a slanted photo overlaps them a little
            kotlin.math.abs((it.top + it.bottom) - (a.top + a.bottom)) < h
        val b = if (ING_HDR.matches(a.text) && a.text.endsWith(":")) lines.filter { beside(it) && it.text.count { c -> c == ',' } >= 2 }.minByOrNull { it.left } // "Ingredients:" beside its list
            else if (!LABEL.matches(a.text) || listOf(ING_HDR, DIR_HDR, NOTE_HDR).any { it.matches(a.text) }) null
            else lines.filter { beside(it) && short(it, 4) && it.text.first().isLowerCase().not() }.minByOrNull { it.left }
        if (b == null) { out += a; continue }
        used += b
        out += a.copy(text = a.text + " " + b.text, right = b.right, top = minOf(a.top, b.top), bottom = maxOf(a.bottom, b.bottom))
    }
    return out
}

/** Pieces of one column that sit on the same row ("1" and "cup diced onion") are put back together, left to right. */
private fun rows(lines: List<OcrLine>): List<OcrLine> {
    val out = mutableListOf<MutableList<OcrLine>>()
    for (x in lines.sortedBy { it.top }) {
        val row = out.lastOrNull()
        if (row != null && (x.top + x.bottom) / 2 in row.first().top..row.first().bottom) row += x else out += mutableListOf(x)
    }
    return out.map { row -> row.sortedBy { it.left }.reduce { a, b -> a.copy(text = a.text + " " + b.text, right = b.right, bottom = maxOf(a.bottom, b.bottom)) } }
}
