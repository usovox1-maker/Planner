package ru.planner.standalone

import org.json.JSONObject
import org.json.JSONArray
import org.json.JSONTokener
import java.net.URL

data class ImportedMovie(val title: String, val year: String, val genre: String, val description: String, val poster: String)
object MovieImporter {
    private fun find(v: Any?): JSONObject? {
        if (v is JSONObject) {
            val t = v.opt("@type")
            if (t == "Movie" || t is JSONArray && (0 until t.length()).any { t.optString(it) == "Movie" }) return v
            return find(v.opt("@graph")) ?: find(v.opt("mainEntity"))
        }
        if (v is JSONArray) for (i in 0 until v.length()) find(v.opt(i))?.let { return it }
        return null
    }
    private fun text(v: Any?): String = when(v) {
        is String -> v
        is JSONArray -> (0 until v.length()).map { text(v.opt(it)) }.filter { it.isNotBlank() }.joinToString(", ")
        else -> ""
    }
    private fun picture(v: Any?): String = when(v) {
        is String -> v
        is JSONObject -> v.optString("url").ifBlank { v.optString("contentUrl") }
        is JSONArray -> (0 until v.length()).map { picture(v.opt(it)) }.firstOrNull { it.isNotBlank() }.orEmpty()
        else -> ""
    }
    fun parse(html: String, source: String): ImportedMovie {
        val scripts = Regex("""<script\b[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val movie = scripts.findAll(html).mapNotNull { runCatching { find(JSONTokener(it.groupValues[1]).nextValue()) }.getOrNull() }.firstOrNull() ?: error("Movie metadata unavailable")
        val title = movie.optString("name")
        require(title.isNotBlank())
        val image = picture(movie.opt("image"))
        return ImportedMovie(title, Regex("""\b\d{4}\b""").find(movie.optString("datePublished"))?.value.orEmpty(), text(movie.opt("genre")), movie.optString("description"), if (image.isBlank()) "" else URL(URL(source), image).toString())
    }
    fun fetch(url: String): ImportedMovie { val page = RecipeImporter.load(url, 8 * 1024 * 1024); return parse(RecipeImporter.html(page), page.finalUrl) }
}
