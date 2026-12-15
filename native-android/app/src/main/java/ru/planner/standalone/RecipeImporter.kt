package ru.planner.standalone

import android.content.Context
import android.graphics.BitmapFactory
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.UUID
import org.jsoup.Jsoup
import java.io.ByteArrayInputStream

object RecipeImporter {
    internal data class Page(val bytes: ByteArray, val finalUrl: String, val contentType: String?)
    internal fun load(address: String, limit: Int, image: Boolean = false, referer: String = ""): Page {
        var url = URL(address)
        val original = url
        repeat(6) {
            require(url.protocol == "https" && url.userInfo == null)
            val connection = url.openConnection() as HttpsURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36")
            connection.setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.5")
            connection.setRequestProperty("Accept", if (image) "image/avif,image/webp,image/apng,image/*,*/*;q=0.8" else "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
            if (image) connection.setRequestProperty("Referer", referer.ifBlank { original.protocol + "://" + original.host + "/" })
            try {
                val status = connection.responseCode
                if (status in 300..399) {
                    url = URL(url, connection.getHeaderField("Location") ?: error("Сайт перенаправил без указания адреса"))
                } else {
                    check(status in 200..299) { "Сайт вернул HTTP $status" }
                    val bytes = connection.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            require(out.size() + n <= limit) { "Размер страницы или изображения превышает допустимый" }
                            out.write(buffer, 0, n)
                        }
                        out.toByteArray()
                    }
                    return Page(bytes, url.toString(), connection.contentType)
                }
            } finally { connection.disconnect() }
        }
        error("Слишком много перенаправлений")
    }
    internal fun download(address: String, limit: Int): ByteArray = load(address, limit).bytes
    internal fun html(page: Page): String {
        val charset = Regex("charset\\s*=\\s*['\"]?([a-zA-Z0-9_-]+)",RegexOption.IGNORE_CASE).find(page.contentType.orEmpty())?.groupValues?.get(1)
        return Jsoup.parse(ByteArrayInputStream(page.bytes), charset, page.finalUrl).outerHtml()
    }
    fun parse(html: String, source: String) = RecipePageParser.parse(html, source)
    fun fetch(source: String): ImportedRecipe {
        val url = SharedRecipeLink.extract(source) ?: error("Вставьте действительную HTTPS-ссылку")
        val page = load(url, 8 * 1024 * 1024)
        return parse(html(page), page.finalUrl)
    }
    fun savePhoto(context: Context, address: String, folder: String = "recipe_photos", referer: String = ""): String {
        if (address.isBlank()) return ""
        val bytes = load(address, 20 * 1024 * 1024, true, referer).bytes
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        require(options.outWidth > 0 && options.outHeight > 0)
        val file = File(File(context.filesDir, folder).apply { mkdirs() }, UUID.randomUUID().toString())
        try { file.writeBytes(bytes); return file.name } catch (e: Exception) { file.delete(); throw e }
    }
}
