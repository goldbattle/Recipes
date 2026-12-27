package com.aria.recipes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeTest {
    @Test fun scaling() {
        assertEquals("3 tablespoons (45ml) Chinese dark soy sauce", scaleLine("2 tablespoons (30ml) Chinese dark soy sauce", 1.5))
        assertEquals("3 cups bread flour", scaleLine("1 1/2 cups bread flour", 2.0))
        assertEquals("1 1/8 teaspoon yeast", scaleLine("3/4 teaspoon yeast", 1.5))
        assertEquals("4 (14-ounce) cans tomatoes", scaleLine("2 (14-ounce) cans tomatoes", 2.0))
        assertEquals("1 cup sugar", scaleLine("½ cup sugar", 2.0))
        assertEquals("6 to 9 servings", scaleLine("4 to 6 servings", 1.5))
        assertEquals("1/8 teaspoon (0.5g) baking soda", scaleLine("1/4 teaspoon (1g) baking soda", 0.5))
        assertEquals("1 2-inch piece ginger", scaleLine("1 2-inch piece ginger", 1.0))
        assertEquals("2-inch piece ginger", scaleLine("2-inch piece ginger", 2.0))
        assertEquals("salt to taste", scaleLine("salt to taste", 3.0))
        assertEquals("For the Marinade:", scaleLine("For the Marinade:", 2.0))
        assertEquals("750 g flour", scaleLine("500 g flour", 1.5))
        assertEquals("2.25 g salt", scaleLine("1.5 g salt", 1.5))
        assertEquals("up to 1 1/3 cup warm water (120-130° F for instant yeast or 110-120°F)",
            scaleLine("up to 2/3 cup warm water (120-130° F for instant yeast or 110-120°F)", 2.0))
        assertEquals("1 cup milk (warmed to 110 degrees)", scaleLine("1/2 cup milk (warmed to 110 degrees)", 2.0))
        // Real lines from recipe sites
        assertEquals("2 to 2 1/2 cups (454g to 566g) lukewarm water", scaleLine("1 to 1 1/4 cups (227g to 283g) lukewarm water", 2.0))
        assertEquals("3 cups (376g) all-purpose flour", scaleLine("1 and 1/2 cups (188g) all-purpose flour", 2.0))
        assertEquals("1 ounces sugar (30g; about 3 tablespoons)", scaleLine(".5 ounces sugar (15g; about 1 1/2 tablespoons)", 2.0))
        assertEquals("2 cup (10 ounces/284 grams) all-purpose flour", scaleLine("1 cup (5 ounces/142 grams) all-purpose flour", 2.0))
        assertEquals("8 pounds (3.62 kilograms) apples, cut into ¾-inch pieces", scaleLine("4 pounds (1.81 kilograms) apples, cut into ¾-inch pieces", 2.0))
        assertEquals("2 (14 ounce) cans tomatoes", scaleLine("1 (14 ounce) cans tomatoes", 2.0))
        assertEquals("1 cup cream (at least 30% fat) (240 grams)", scaleLine("½ cup cream (at least 30% fat) (120 grams)", 2.0))
        val flour = "1 pound(s) cake flour ( or pastry flour)about 3 1/2 cups, sifted"
        assertEquals("2 pound(s) cake flour ( or pastry flour)about 7 cups, sifted", scaleLine(flour, 2.0))
        assertEquals(listOf("1", "3 1/2"), amountRanges(flour).map { flour.substring(it) })
        assertEquals("2 cup flour plus 4 tablespoons", scaleLine("1 cup flour plus 2 tablespoons", 2.0))
        assertEquals("1/2 teaspoon salt", prettyAmount("0.5 teaspoon salt"))
        assertEquals("1 1/3 cups milk", prettyAmount("1.333 cups milk"))
        assertEquals("1.5 kg flour", prettyAmount("1.5 kg flour"))
        assertEquals(1, qtyEnd("2 eggs"))
        assertTrue(isHeader("For the Marinade:"))
    }

    @Test fun timersAndDurations() {
        assertEquals(listOf(240, 3600, 3600), timers("cook about 4 minutes, then 1 to 2 hours, or an hour").map { it.second })
        assertEquals(listOf(5700, 6000), timers("bake for 1 hour 35 minutes - 1 hour 40 minutes").map { it.second })
        assertEquals(listOf(5400), timers("1 hr and 30 min").map { it.second })
        assertEquals("1 hr 20 mins", isoDuration("PT1H20M"))
        assertEquals("1 hr 30 mins", isoDuration("PT90M"))
        assertEquals("45 mins", isoDuration("PT45M"))
        assertEquals("20 minutes", isoDuration("20 minutes"))
    }

    @Test fun textMessage() {
        val r = parseText(
            """
            Grandma's Snickerdoodles
            Makes 3 dozen
            1 cup butter
            1 1/2 cups sugar
            2 eggs
            2 3/4 cups flour
            - pinch of salt
            Cream butter and sugar, then beat in
            the eggs.
            Mix in the flour and salt. Roll into balls.
            Bake at 400 for 8 to 10 minutes.
            """.trimIndent(),
        )
        assertEquals("Grandma's Snickerdoodles", r.name)
        assertEquals("3 dozen", r.servings)
        assertEquals(5, r.ingredients.lines().size)
        assertEquals("pinch of salt", r.ingredients.lines().last())
        assertEquals(3, steps(r.directions).size)
        assertEquals("Cream butter and sugar, then beat in the eggs.", steps(r.directions)[0])
    }

    @Test fun ocrCleanup() {
        assertEquals("1 1/2 cups flour\nBake 1 hour.\n350F oven\n12 eggs", cleanOcr("11/2 cups flour\nBake1 hour.\n350F oven\n12 eggs"))
        assertEquals(3600, timers(cleanOcr("Bake1 hour.")).single().second)
    }

    @Test fun headedText() {
        val r = parseText("Pancakes\nIngredients:\n2 cups flour\n2 eggs\nDirections\n1. Mix.\n2. Fry until golden.\nNotes\nUse buttermilk.")
        assertEquals("Pancakes", r.name)
        assertEquals("2 cups flour\n2 eggs", r.ingredients)
        assertEquals(listOf("Mix.", "Fry until golden."), steps(r.directions))
        assertEquals("Use buttermilk.", r.notes)
    }

    @Test fun jsonLd() {
        val html = """
            <meta property="og:image" content="https://x.com/og.jpg">
            <script type="application/ld+json">{"@context":"https://schema.org","@graph":[{"@type":"WebPage"},
            {"@type":["Recipe"],"name":"Mom&#8217;s Stew &amp; Rice","image":{"@type":"ImageObject","url":"/img/stew.jpg"},
             "recipeYield":["4","4 servings"],"prepTime":"PT15M","totalTime":"PT1H",
             "recipeIngredient":["2 carrots","1 &frac12; cups broth"],
             "recipeInstructions":[{"@type":"HowToSection","name":"Stew","itemListElement":[{"@type":"HowToStep","text":"Chop.<br>Simmer 30 minutes."}]}],
             "nutrition":{"@type":"NutritionInformation","calories":"286 kcal","saturatedFatContent":"1 g"}}]}</script>
        """
        val r = recipeFromLd(ldJsonBlocks(html), "https://www.site.com/stew/", ogImage(html))!!
        assertEquals("Mom’s Stew & Rice", r.name)
        assertEquals("2 carrots\n1 ½ cups broth", r.ingredients)
        assertEquals("Stew:\n\nChop.\n\nSimmer 30 minutes.", r.directions)
        assertEquals("4 servings", r.servings)
        assertEquals("15 mins", r.prepTime)
        assertEquals("https://www.site.com/img/stew.jpg", r.imageUrl)
        assertEquals("site.com", r.source)
        assertEquals("Calories: 286 kcal\nSaturated fat: 1 g", r.nutrition)
        assertTrue(sameUrl("http://site.com/stew", r.sourceUrl))
    }

    @Test fun backSkipsBotChecks() {
        assertEquals(pageKey("https://x.com/a"), pageKey("https://x.com/a?__cf_chl_rt_tk=abc#top"))
        assertEquals("https://x.com/s?q=1", pageKey("https://x.com/s?__cf_chl_f_tk=z&q=1"))
        assertTrue(pageKey("https://x.com/s?q=a") != pageKey("https://x.com/s?q=b"))
    }

    @Test fun recentSitesOrder() {
        val old = Recipe(name = "a", source = "old.com", created = "2020-01-01 10:00:00")
        val cookedLately = Recipe(name = "b", source = "cook.com", created = "2020-01-01 10:00:00", history = listOf(Cooking(System.currentTimeMillis(), false)))
        val added = Recipe(name = "c", source = "new.com", created = "2025-06-01 10:00:00")
        val sites = recentSites(listOf(old, added, cookedLately, old.copy(name = "d", source = "Old.com"), Recipe(name = "e", source = "")))
        assertEquals(listOf("cook.com" to 1, "new.com" to 1, "old.com" to 2), sites)
    }

    @Test fun migrate() {
        val mela = foreignRecipe("""{"id":"x","title":"Soup","text":"Warm.","ingredients":"# Base\n2 carrots\n1 onion","instructions":"Chop.\nSimmer.",
            "yield":"4","categories":["Dinner"],"link":"https://www.site.com/soup","images":[]}""")!!
        assertEquals("Soup", mela.name)
        assertEquals("Base:\n2 carrots\n1 onion", mela.ingredients)
        assertEquals(listOf("Dinner"), mela.categories)
        assertEquals("site.com", mela.source)
        val ld = foreignRecipe("""{"@context":"http://schema.org","@type":"Recipe","name":"Bread","recipeIngredient":["3 cups flour"],
            "recipeInstructions":"Knead.","url":"https://bake.org/bread"}""")!!
        assertEquals("Bread", ld.name)
        assertEquals("bake.org", ld.source)
        assertEquals(null, foreignRecipe("""{"hello":1}"""))
    }

    /** A .paprikarecipes export: a zip of gzipped JSON recipes. */
    @Test fun paprikaImport() {
        val zip = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { z ->
                for (n in listOf("Lentil Soup", "Oat Cookies")) {
                    z.putNextEntry(java.util.zip.ZipEntry("$n.paprikarecipe"))
                    val json = """{"uid":"$n","name":"$n","ingredients":"1 cup lentils\n2 cups water","directions":"Simmer.",
                        "categories":["Main Dishes"],"rating":4,"photo_data":""}"""
                    z.write(java.io.ByteArrayOutputStream().also { g -> java.util.zip.GZIPOutputStream(g).use { it.write(json.toByteArray()) } }.toByteArray())
                }
            }
        }.toByteArray()
        val all = mutableListOf<Recipe>()
        readPaprika(zip.inputStream()) { all += Recipe.fromJson(it) }
        assertEquals(listOf("Lentil Soup", "Oat Cookies"), all.map { it.name })
        val soup = all[0]
        assertEquals(4, soup.rating)
        assertEquals(listOf("Mains"), withCategories(soup).categories)
        // Round trip through our own format
        assertEquals(soup, Recipe.fromJson(soup.toJson()))
        val cooked = soup.copy(history = listOf(Cooking(2_000, false, "Birthday", listOf("a.jpg")), Cooking(1_000, true)))
        assertEquals(cooked, Recipe.fromJson(cooked.toJson()))
        assertEquals(2_000L, cooked.cooked)
        val cropped = soup.copy(photo = "c.jpg", photoSource = "page.jpg", photoBox = listOf(0.25f, 0.5f, 0.75f, 1f))
        assertEquals(cropped, Recipe.fromJson(cropped.toJson()))
    }

    /** A two-column magazine page: title across the top, ingredients then steps on the left, steps on the right. */
    @Test fun magazinePageOrder() {
        var y = 0
        // A block of lines, each line one "word" here.
        fun col(x: Int, vararg lines: String, h: Int = 30) = lines.map { listOf(OcrLine(it, x, y, x + 400, y + h)).also { y += h + 8 } }
        val head = col(300, "MONTH IN FOOD")
        val title = col(100, "Summer Squash Soup", h = 60)
        y = 200
        // The reader ran this line on across the gutter into the right column.
        val ing = listOf(listOf(OcrLine("2 cups vegetable broth", 50, 200, 530, 230), OcrLine("tender. Blend until smooth.", 560, 200, 960, 230))).also { y = 238 } +
            col(50, "1 1/2 cups yellow squash, coarsely", "chopped (about 6 ounces)", "1/4 teaspoon salt")
        val step1 = col(50, "1. Combine broth and squash in a", "saucepan; simmer 10 minutes or until")
        y = 238
        val right = col(560, "2. Stir in salt. Serve warm.", "SERVES 4 (serving size: about 1", "cup)", "CALORIES 90; FAT 2g (sat 0.5g)", "More soups at home.example")
        y = 900
        val foot = col(50, "12 HOME KITCHEN JULY 2020")
        // ML Kit hands blocks over in no particular order.
        val page = readPage(listOf(right, foot, ing, title, step1, head))
        assertEquals("Summer Squash Soup", page.title)
        assertEquals("MONTH IN FOOD\n12 HOME KITCHEN JULY 2020", page.aside)
        val r = parseText(cleanOcr(page.title + "\n" + page.text))
        assertEquals("Summer Squash Soup", r.name)
        assertEquals("2 cups vegetable broth\n1 1/2 cups yellow squash, coarsely chopped (about 6 ounces)\n1/4 teaspoon salt", r.ingredients)
        assertEquals(listOf("Combine broth and squash in a saucepan; simmer 10 minutes or until tender. Blend until smooth.",
            "Stir in salt. Serve warm."), steps(r.directions))
        assertEquals("4 (serving size: about 1 cup)", r.servings)
        assertEquals("CALORIES 90; FAT 2g (sat 0.5g)", r.nutrition)
        assertEquals("More soups at home.example", r.notes)
        // A typed card in capitals keeps everything, top to bottom.
        y = 0
        val card = readPage(listOf(col(40, "OAT BARS", "2 CUPS OATS", "BAKE 20 MINUTES.")))
        assertEquals("OAT BARS\n2 CUPS OATS\nBAKE 20 MINUTES.", card.text)
        // Printed fractions misread
        assertEquals("1/2 cup oil\n1/4 teaspoon salt\n1/8 teaspoon salt\nVa lley", cleanOcr("V2 cup oil\nVa teaspoon salt\nVe teaspoon salt\nVa lley"))
        assertEquals("1/4 cup cocoa", cleanOcr("V 4 cup cocoa"))
        assertTrue(looksLikeIngredient("s cup half-and-half")) // an amount too smudged to read is still an ingredient
    }

    @Test fun magazineText() {
        val r = parseText("Garden Pasta\nA quick dinner for busy nights.\n2 cups penne\n1 cup peas\nBoil the penne.\nAdd peas.")
        assertEquals("A quick dinner for busy nights.", r.description)
        assertEquals("2 cups penne\n1 cup peas", r.ingredients)
        assertEquals(listOf("Boil the penne.", "Add peas."), steps(r.directions))
        assertEquals("1/2 cup sugar\n3/4 cup oil", cleanOcr("/2 cup sugar\n3⁄4 cup oil"))
    }

    private fun ink(vararg rows: String) = BooleanArray(rows.size * rows[0].length) { rows[it / rows[0].length][it % rows[0].length] == '#' }

    /** Fraction glyphs the reader can't spell, found in the ink and read back in pieces. */
    @Test fun printedFractions() {
        val stacked = arrayOf(
            "..................",
            "..###.........##..",
            "..###........##...",
            "..###.......##....",
            "..###......##.....",
            "..###.....##......",
            ".........##.......",
            "........##........",
            ".......##.........",
            "......##....###...",
            ".....##.....###...",
            "....##......###...",
            "...##.......###...",
            "............###...",
            "..................")
        val a = findFraction(ink(*stacked), 18, stacked.size)!!
        assertEquals(listOf(2, 12), listOf(a.num.left, a.den.left))
        assertEquals("3/4", fractionText(a, "3/4"))
        assertEquals(null, fractionText(a, "44")) // not a fraction
        assertEquals(null, fractionText(a, "1")) // doesn't fit the pieces
        // 1/2 set inline, its thin slash lost by the reader ("12").
        val inline = arrayOf(
            "......................",
            ".###.........##..###..",
            ".###........##...###..",
            ".###.......##....###..",
            ".###......##.....###..",
            ".###.....##......###..",
            ".###....##.......###..",
            ".###...##........###..",
            ".###..##.........###..",
            ".###.##..........###..",
            "......................")
        val b = findFraction(ink(*inline), 22, inline.size)!!
        assertEquals("1/2", fractionText(b, "1 / 2"))
        // A plain digit, and a fraction that's all in the next word, aren't fractions.
        assertEquals(null, findFraction(ink(".....", ".###.", ".###.", ".###.", ".###.", "....."), 5, 6))
        assertEquals(null, findFraction(ink(*stacked), 18, stacked.size, end = 2))
        assertEquals("1 3/4", fractionText(FractionInk(listOf(a.num), a.num, a.den), "134"))
    }

    /** A typed card's title is in capitals like its running heads, at the top. */
    @Test fun typedCardTitle() {
        var y = 0
        fun line(t: String) = listOf(listOf(OcrLine(t, 40, y, 440, y + 30))).also { y += 38 }
        val page = readPage(listOf(line("LEMON CAKE"), line("1 c sugar"), line("L/4 c flour"), line("l c milk"), line("Cream butter and sugar. Bake. Serves 6.")))
        assertEquals("Lemon Cake", page.title)
        val r = parseText(cleanOcr(page.title + "\n" + page.text))
        assertEquals("1 c sugar\n1/4 c flour\n1 c milk", r.ingredients)
        assertEquals("6.", r.servings)
    }

    /** A printout's details box: labels and values far apart on each row, beside a second pair of columns. */
    /** A packet's label: an inline ingredient list over two lines, numbered steps, then small print. */
    @Test fun labelText() {
        val r = parseText("""
            Spice Kit
            1) Add 1 cup vinegar to the bag.
            2) Fill with cucumbers. Makes about l quart.
            3) Chill for 3 days.

            Keep refrigerated.
            Ingredients: Sea Salt, Dill Seed,
            Garlic Bits, Cane Sugar. Allergen Alert Low
        """.trimIndent().let(::cleanOcr))
        assertEquals("Sea Salt\nDill Seed\nGarlic Bits\nCane Sugar", r.ingredients)
        assertEquals(3, steps(r.directions).size)
        assertEquals("about 1 quart.", r.servings)
        assertEquals("Keep refrigerated.\n\nAllergen Alert Low", r.notes)
    }

    @Test fun detailsBox() {
        fun w(t: String, x: Int, y: Int, h: Int = 30) = listOf(OcrLine(t, x, y, x + t.length * 14, y + h))
        val page = listOf(
            listOf(w("Cocoa Mugs", 600, 0, 60)),
            listOf(w("Prep Time", 40, 100)), listOf(w("5 minutes", 300, 100)), listOf(w("Course", 600, 100)), listOf(w("Drinks", 900, 100)),
            listOf(w("Cook Time", 40, 140)), listOf(w("2 hours", 300, 140)), listOf(w("Author", 600, 140)), listOf(w("Sam Cook", 900, 140)),
            listOf(w("Ingredients", 40, 200)), listOf(w("• V4 cup cocoa", 40, 240)), listOf(w("2 cups milk", 40, 280)),
            listOf(w("Instructions", 40, 340)),
            listOf(w("1. Warm the milk and cook 2 minutes, stirring now and then until it steams.", 40, 380)),
            listOf(w("2. Whisk in the cocoa and pour into mugs and top with marshmallows.", 40, 420, 45)), // slanted: a tall box
        )
        val r = recipeFromOcr(listOf(page))
        assertEquals("Cocoa Mugs", r.name)
        assertEquals("1/4 cup cocoa\n2 cups milk", r.ingredients)
        assertEquals("5 minutes" to "2 hours", r.prepTime to r.cookTime)
        assertEquals("Course Drinks\nAuthor Sam Cook", r.notes)
        assertEquals(2, r.directions.split("\n\n").size)
    }

    @Test fun categoriesFromName() {
        assertEquals(listOf("Desserts"), guessCategories("The Chocolate Chip Cookie"))
        assertEquals(listOf("Soups"), guessCategories("Vegetarian French Onion Soup"))
        assertEquals(listOf("Breads"), guessCategories("20-Minute Pizza Dough"))
        assertEquals(listOf("Sauces"), guessCategories("Spicy Mayo for Sushi"))
        assertEquals(listOf("Mains"), guessCategories("Broiled Tilapia with Thai Coconut-Curry Sauce"))
        assertEquals(listOf("Desserts"), guessCategories("Classic Tiramisù"))
        assertEquals(listOf("Breakfast", "Desserts"), guessCategories("Caramel Pecan Cinnamon Rolls"))
        assertEquals(emptyList<String>(), guessCategories("DIY Dishwasher Detergent"))
        assertEquals(listOf("Mine"), withCategories(Recipe(name = "Apple Pie", categories = listOf("Mine"))).categories)
        assertEquals(listOf("Mains", "Desserts"), withCategories(Recipe(name = "x", categories = listOf("Main Dishes", "Cookies", "Ice Cream"))).categories)
    }
}
