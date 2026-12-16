package ru.planner.standalone

import org.json.JSONObject
import org.json.JSONArray
import org.json.JSONTokener
import org.jsoup.Jsoup
import java.net.URI

data class ImportedMovie(val title: String, val year: String, val genre: String, val description: String, val poster: String)
object MovieImporter {
    private fun find(v: Any?, depth: Int = 0): JSONObject? {
        if (depth > 15) return null
        if (v is JSONObject) {
            val t = v.opt("@type")
            fun isMovie(value:String) = value.substringAfterLast('/').equals("Movie", true)
            if (t is String && isMovie(t) || t is JSONArray && (0 until t.length()).any { isMovie(t.optString(it)) }) return v
            for (key in v.keys()) find(v.opt(key),depth+1)?.let { return it }
        }
        if (v is JSONArray) for (i in 0 until v.length()) find(v.opt(i),depth+1)?.let { return it }
        return null
    }
    private fun text(v: Any?): String = when(v) {
        is String -> RecipePageParser.clean(v)
        is JSONArray -> (0 until v.length()).map { text(v.opt(it)) }.filter { it.isNotBlank() }.joinToString(", ")
        else -> ""
    }
    private fun picture(v: Any?): String = when(v) {
        is String -> v
        is JSONObject -> v.optString("url").ifBlank { v.optString("contentUrl") }
        is JSONArray -> (0 until v.length()).map { picture(v.opt(it)) }.firstOrNull { it.isNotBlank() }.orEmpty()
        else -> ""
    }
    private fun year(v: String) = Regex("""\b(?:18|19|20)\d{2}\b""").find(v)?.value.orEmpty()
    private fun absolute(source: String, image: String): String {
        if(image.isBlank())return ""
        return runCatching { URI(source).resolve(image.trim().replace(" ","%20")).toASCIIString().replaceFirst(Regex("^http://",RegexOption.IGNORE_CASE),"https://") }.getOrDefault("").takeIf{it.startsWith("https://")}.orEmpty()
    }
    fun parse(html: String, source: String): ImportedMovie {
        val doc = Jsoup.parse(html,source)
        val ogImage=doc.selectFirst("meta[property=og:image]")?.attr("content").orEmpty()
        val movie = doc.select("script[type=application/ld+json]").firstNotNullOfOrNull {
            runCatching { find(JSONTokener(it.data()).nextValue()) }.getOrNull()
        }
        if(movie!=null){
            val title=text(movie.opt("name"))
            require(title.isNotBlank())
            return ImportedMovie(title,year(movie.optString("datePublished")),text(movie.opt("genre")),text(movie.opt("description")),absolute(source,picture(movie.opt("image")).ifBlank{ogImage}))
        }
        val micro = doc.selectFirst("[itemtype$=/Movie]")
        if(micro!=null){
            fun value(name:String):String = micro.selectFirst("[itemprop=$name]")?.let { e -> e.attr("content").ifBlank{e.attr("datetime")}.ifBlank{e.text()} }.orEmpty()
            val title=micro.selectFirst("h1[itemprop=name], h1")?.text().orEmpty().ifBlank{value("name")}
            if(title.isNotBlank()){
                val image=micro.selectFirst("[itemprop=image]")?.let{it.attr("content").ifBlank{it.attr("src")}.ifBlank{it.attr("href")}}.orEmpty().ifBlank{ogImage}
                val date=value("datePublished").ifBlank{micro.select(".info_table_param").firstOrNull{it.text()=="Год"}?.nextElementSibling()?.text().orEmpty()}.ifBlank{title}
                return ImportedMovie(title,year(date),value("genre"),value("description"),absolute(source,image))
            }
        }
        val host=URI(source).host.orEmpty().lowercase()
        if(host=="wikipedia.org" || host.endsWith(".wikipedia.org")){
            val box=doc.select("table.infobox").firstOrNull { table ->
                val labels=table.select("th").map{it.text().lowercase()}
                labels.any{it.contains("directed by")||it.contains("режисс")} &&
                labels.any{it.contains("release date")||it=="год"||it.contains("премьера")||it.contains("дата выхода")}
            }
            if(box!=null){
                fun row(vararg labels:String)=box.select("tr").firstOrNull{r -> r.selectFirst("th")?.text()?.lowercase()?.let { name -> labels.any{it in name} }==true }?.selectFirst("td")?.text().orEmpty()
                val title=doc.selectFirst("h1")?.text().orEmpty().ifBlank{box.selectFirst("th.infobox-above, th.summary")?.text().orEmpty()}.ifBlank{doc.selectFirst("meta[property=og:title]")?.attr("content")?.substringBefore(" - Wikipedia").orEmpty()}
                require(title.isNotBlank())
                val description=doc.select(".mw-parser-output > p, section > p").map{it.text()}.firstOrNull{it.length>=80}.orEmpty()
                val poster=box.select("img").firstOrNull { image ->
                    val src=image.attr("data-src").ifBlank{image.attr("src")}
                    (src.contains("upload.wikimedia.org") || src.contains("/wikipedia/")) &&
                        !src.contains(".svg",true) && !image.attr("class").contains("icon",true)
                }?.let { image -> image.attr("data-src").ifBlank{image.attr("src")} }.orEmpty().ifBlank{ogImage}
                return ImportedMovie(title,year(row("release date","год","премьера","дата выхода")),row("genre","жанр"),description,absolute(source,poster))
            }
        }
        error("На странице нет достоверных данных фильма. Возможно, сайт требует входа или блокирует автоматический доступ.")
    }
    internal fun originalWikiImage(url:String):String? = runCatching {
        val uri=URI(url)
        if(uri.host!="upload.wikimedia.org" || !uri.rawPath.contains("/thumb/")) null
        else URI(uri.scheme+"://"+uri.rawAuthority+uri.rawPath.replaceFirst("/thumb/","/").substringBeforeLast('/')).toASCIIString()
    }.getOrNull()
    fun fetch(url: String): ImportedMovie {
        val source=SharedRecipeLink.extract(url) ?: error("Вставьте действительную ссылку")
        val page = RecipeImporter.load(source, 8 * 1024 * 1024)
        return parse(RecipeImporter.html(page), page.finalUrl)
    }
}
