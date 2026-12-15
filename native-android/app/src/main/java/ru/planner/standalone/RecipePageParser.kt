package ru.planner.standalone

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.time.Duration

data class ImportedRecipe(val title: String, val ingredients: String, val steps: String, val servings: String, val duration: String, val image: String, val source: String)

internal object RecipePageParser {
    private fun result(title: String, ingredients: List<String>, steps: List<String>, portions: String, time: String, picture: String, source: String): ImportedRecipe? {
        val t = clean(title)
        val i = ingredients.map(::clean).filter { it.isNotBlank() }.distinct()
        val s = steps.map(::clean).filter { it.isNotBlank() && !it.contains("Описание к этому шагу не добавлено", ignoreCase = true) }.distinct()
        if (t.isBlank() || i.isEmpty() || s.isEmpty()) return null
        val duration = runCatching {
            val d = Duration.parse(time)
            val h = d.toHours(); val m = d.toMinutes() % 60
            listOf(if (h > 0) "$h ч" else "", if (m > 0) "$m мин" else "").filter { it.isNotBlank() }.joinToString(" ").ifBlank { time }
        }.getOrDefault(time)
        return ImportedRecipe(t, i.joinToString("\n"), s.joinToString("\n\n"), clean(portions), clean(duration), absolute(source, picture), source)
    }

    internal fun clean(value: String): String = Jsoup.parseBodyFragment(value).text().replace('\u00a0', ' ').trim()
    private fun absolute(source: String, path: String): String {
        if (path.isBlank()) return ""
        return runCatching {
            val url = URI(source).resolve(path.trim()).toString().replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
            url.takeIf { URI(it).scheme == "https" && URI(it).host != null }.orEmpty()
        }.getOrDefault("")
    }
    private fun strings(v: Any?, depth: Int = 0): List<String> {
        if (depth > 15) return emptyList()
        return when(v) {
            is String -> v.split(Regex("[\\r\\n]+")).filter { it.isNotBlank() }
            is Number -> listOf(v.toString())
            is JSONArray -> (0 until v.length()).flatMap { strings(v.opt(it), depth+1) }
            is JSONObject -> strings(v.opt("text"), depth+1).ifEmpty { strings(v.opt("itemListElement"), depth+1) }.ifEmpty { strings(v.opt("name"), depth+1) }
            else -> emptyList()
        }
    }
    private fun image(v: Any?, depth: Int = 0): String {
        if (depth > 15) return ""
        return when(v) {
            is String -> v
            is JSONArray -> (0 until v.length()).firstNotNullOfOrNull { image(v.opt(it), depth+1).takeIf(String::isNotBlank) }.orEmpty()
            is JSONObject -> image(v.opt("url"), depth+1).ifBlank { image(v.opt("contentUrl"), depth+1) }
            else -> ""
        }
    }
    private fun typed(v: Any?, type: String): Boolean = when(v) {
        is String -> v.substringAfterLast('/').substringAfterLast('#').substringAfterLast(':').equals(type,true)
        is JSONArray -> (0 until v.length()).any { typed(v.opt(it),type) }
        else -> false
    }
    private fun recipes(v: Any?, depth: Int = 0): Sequence<JSONObject> = sequence {
        if (depth > 15) return@sequence
        when(v) {
            is JSONObject -> {
                if (typed(v.opt("@type"),"Recipe")) yield(v)
                for (key in v.keys()) yieldAll(recipes(v.opt(key),depth+1))
            }
            is JSONArray -> for (i in 0 until v.length()) yieldAll(recipes(v.opt(i),depth+1))
        }
    }
    private fun value(e: Element): String = e.attr("content").ifBlank { e.attr("datetime") }.ifBlank { e.text() }
    private fun prop(e: Element, name: String): String = e.selectFirst("[itemprop=$name]")?.let(::value).orEmpty()
    private fun picture(e: Element): String = e.selectFirst("[itemprop=image]")?.let { it.attr("content").ifBlank { it.attr("src") }.ifBlank { it.attr("href") } }.orEmpty()
    private fun og(doc: Document, name: String) = doc.selectFirst("meta[property=$name]")?.attr("content").orEmpty()
    fun parse(html: String, source: String): ImportedRecipe {
        val doc = Jsoup.parse(html, source)
        val ogImage = og(doc,"og:image")
        for (script in doc.select("script[type=application/ld+json]")) {
            val value = runCatching { JSONTokener(script.data().trim()).nextValue() }.getOrNull() ?: continue
            for (data in recipes(value)) {
                val found = result(data.optString("name"),strings(data.opt("recipeIngredient")).ifEmpty { strings(data.opt("ingredients")) },
                    strings(data.opt("recipeInstructions")),strings(data.opt("recipeYield")).joinToString(", "),
                    data.optString("totalTime").ifBlank { data.optString("cookTime") },
                    image(data.opt("image")).ifBlank { ogImage }, source)
                if (found != null) return found
            }
        }
        val host = URI(source).host.orEmpty().lowercase().removePrefix("www.")
        val containers = doc.select("[itemtype*=Recipe]").toList().ifEmpty { listOf(doc) }
        for (e in containers) {
            val ingredients = if (host == "cooklikemary.ru") doc.select(".ingredients-table tr:has([itemprop=recipeIngredient])").map { it.text() } else e.select("[itemprop=recipeIngredient], [itemprop=ingredients]").map(::value)
            val dedicated = when (host) {
                "1000.menu" -> doc.select("ol.instructions > li:not(.as-ad-step)").map { it.selectFirst("p")?.text() ?: it.text() }
                    .filter { it.isNotBlank() && !it.contains("Описание к этому шагу не добавлено", true) }
                    .ifEmpty { doc.selectFirst("#prep_info_text [itemprop=recipeInstructions]")?.wholeText()?.lines()?.filter { it.isNotBlank() }.orEmpty() }
                "cooklikemary.ru" -> doc.select(".recipe-steps .step-text").map { it.text() }
                else -> emptyList()
            }
            val steps = dedicated.ifEmpty { e.select("[itemprop=recipeInstructions]").flatMap { instruction ->
                val lines = instruction.select("li, p").map { it.text() }
                if (lines.isEmpty()) listOf(value(instruction)) else lines
            } }
            val found = result(doc.selectFirst("h1, .page-title [itemprop=name]")?.text().orEmpty().ifBlank { doc.selectFirst(".node-recipe h2")?.text().orEmpty() }.ifBlank { og(doc,"og:title") }.ifBlank { prop(e,"name") },ingredients,steps,prop(e,"recipeYield"), prop(e,"totalTime").ifBlank { prop(e,"cookTime") },picture(e).ifBlank { ogImage },source)
            if (found != null) return found
        }
        if (host == "russianfood.com" || host.endsWith(".russianfood.com")) {
            val ingredients = doc.select("table.ingr tr[class^=ingr_tr]").map { it.text() }
            val steps = doc.select(".step_images_n .step_n > p").map { it.text() }.ifEmpty {
                doc.select(".recipe_text > p, .recipe_text > div > p").map { it.text() }
            }
            val found = result(doc.selectFirst("h1")?.text().orEmpty(),ingredients,steps,
                doc.selectFirst("table.ingr .portion")?.text().orEmpty(),"",ogImage,source)
            if (found != null) return found
        }
        if (host == "yourmeal.ru") {
            val body = doc.selectFirst(".entry-content, article.hentry .ym_postcontent") ?: doc.selectFirst("article.hentry")
            val heading = body?.select("h2,h3,h4,h5")?.firstOrNull { it.text().contains("понадобится",true) }
            val cooking = body?.select("h2,h3,h4,h5")?.firstOrNull { it.text().startsWith("Готовим",true) || it.text().contains("приготовление",true) }
            val ingr = generateSequence(heading?.nextElementSibling()) { it.nextElementSibling() }.takeWhile { !(it.tagName().matches(Regex("h[2-5]")) && it.text().isNotBlank()) }.flatMap { it.select("li").asSequence() }.map { it.text() }.toList()
            val steps = generateSequence(cooking?.nextElementSibling()) { it.nextElementSibling() }.takeWhile { !(it.tagName().matches(Regex("h[2-5]")) && it.text().isNotBlank()) }.filter { it.tagName() == "p" }.map { it.text() }.filter { it.isNotBlank() }.toList()
            val found = result(doc.selectFirst("h1")?.text().orEmpty(),ingr,steps,"","",ogImage.ifBlank { body?.selectFirst("img")?.attr("src").orEmpty() },source)
            if(found!=null)return found
        }
        error("На странице не найдены достоверные название, ингредиенты и приготовление.")
    }
}
