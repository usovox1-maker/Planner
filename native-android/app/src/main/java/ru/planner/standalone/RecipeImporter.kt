package ru.planner.standalone

import android.content.Context
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.io.File
import java.util.UUID

data class ImportedRecipe(val title: String, val ingredients: String, val steps: String, val servings: String, val duration: String, val image: String, val source: String)

object RecipeImporter {
    internal fun download(address: String, limit: Int): ByteArray {
        var url = URL(address)
        repeat(5) {
            require(url.protocol == "https" && url.userInfo == null)
            val connection = url.openConnection() as HttpsURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12000
            connection.readTimeout = 15000
            connection.setRequestProperty("User-Agent", "PlannerAndroid/1.0")
            try {
                val status = connection.responseCode
                if (status in 300..399) {
                    url = URL(url, connection.getHeaderField("Location") ?: error("Redirect without location"))
                } else {
                    require(status in 200..299)
                    return connection.inputStream.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            require(out.size() + n <= limit)
                            out.write(buffer, 0, n)
                        }
                        out.toByteArray()
                    }
                }
            } finally { connection.disconnect() }
        }
        error("Too many redirects")
    }
    private fun findRecipe(value: Any?): JSONObject? {
        if (value is JSONObject) {
            val type = value.opt("@type")
            if (type == "Recipe" || type is JSONArray && (0 until type.length()).any { type.optString(it) == "Recipe" }) return value
            return findRecipe(value.opt("@graph")) ?: findRecipe(value.opt("mainEntity"))
        }
        if (value is JSONArray) for (i in 0 until value.length()) findRecipe(value.opt(i))?.let { return it }
        return null
    }
    private fun strings(value: Any?): List<String> = when (value) {
        is String -> listOf(value)
        is JSONArray -> (0 until value.length()).flatMap { strings(value.opt(it)) }
        is JSONObject -> strings(value.opt("text")).ifEmpty { strings(value.opt("itemListElement")) }.ifEmpty { strings(value.opt("name")) }
        else -> emptyList()
    }
    private fun image(value: Any?): String = when (value) {
        is String -> value
        is JSONArray -> (0 until value.length()).map { image(value.opt(it)) }.firstOrNull { it.isNotBlank() }.orEmpty()
        is JSONObject -> value.optString("url").ifBlank { value.optString("contentUrl") }
        else -> ""
    }
    fun parse(html: String, source: String): ImportedRecipe {
        val scripts = Regex("""<script\b[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val data = scripts.findAll(html).mapNotNull { match ->
            runCatching { findRecipe(org.json.JSONTokener(match.groupValues[1].trim()).nextValue()) }.getOrNull()
        }.firstOrNull() ?: error("Recipe metadata unavailable")
        val title = data.optString("name").trim()
        val ingredients = strings(data.opt("recipeIngredient")).filter { it.isNotBlank() }
        val steps = strings(data.opt("recipeInstructions")).filter { it.isNotBlank() }
        require(title.isNotBlank() && ingredients.isNotEmpty() && steps.isNotEmpty())
        val picture = image(data.opt("image"))
        return ImportedRecipe(title, ingredients.joinToString("\n"),
            steps.joinToString("\n\n"), strings(data.opt("recipeYield")).joinToString(", "),
            data.optString("totalTime").ifBlank { data.optString("cookTime") },
            if (picture.isBlank()) "" else URL(URL(source), picture).toString(), source)
    }
    fun fetch(source: String): ImportedRecipe = parse(download(source, 4 * 1024 * 1024).toString(Charsets.UTF_8), source)
    fun savePhoto(context: Context, address: String, folder: String = "recipe_photos"): String {
        if (address.isBlank()) return ""
        val bytes = download(address, 20 * 1024 * 1024)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        require(options.outWidth > 0 && options.outHeight > 0)
        val file = File(File(context.filesDir, folder).apply { mkdirs() }, UUID.randomUUID().toString())
        try { file.writeBytes(bytes); return file.name } catch (e: Exception) { file.delete(); throw e }
    }
}
