package ru.planner.standalone
import org.junit.Assert.*
import org.junit.Test
class MovieImporterTest {
    @Test fun wikipediaMovieInfobox() {
        val movie=MovieImporter.parse("""<h1>Тестовый фильм</h1><table class="infobox"><tr><th>Directed by</th><td>Режиссёр</td></tr><tr><th>Release date</th><td>2 June 2024</td></tr><tr><td><img src="//upload.wikimedia.org/poster.jpg"></td></tr></table>""","https://en.wikipedia.org/wiki/Test")
        assertEquals("Тестовый фильм",movie.title)
        assertEquals("2024",movie.year)
        assertEquals("https://upload.wikimedia.org/poster.jpg",movie.poster)
    }
    @Test fun nestedMovieSchema() {
        val movie=MovieImporter.parse("""<script type="application/ld+json">{"@graph":[{"mainEntity":{"@type":"https://schema.org/Movie","name":"Фильм","datePublished":"2020-01-02"}}]}</script>""","https://example.com/movie")
        assertEquals("Фильм",movie.title)
        assertEquals("2020",movie.year)
    }
    @Test fun microdataInFilmPage() {
        val movie = MovieImporter.parse("""<body itemtype="https://schema.org/Movie"><h1 itemprop="name">Фильм (2025)</h1><div class="info_table_param">Год</div><div class="info_table_data">2025</div><span itemprop="genre">Драма</span><img itemprop="image" src="/poster.jpg"></body>""","https://www.kino-teatr.ru/kino/movie/example")
        assertEquals("2025",movie.year)
        assertEquals("Драма",movie.genre)
        assertEquals("https://www.kino-teatr.ru/poster.jpg",movie.poster)
    }
    @Test fun ordinaryArticleRejected() {
        assertTrue(runCatching { MovieImporter.parse("<h1>Статья</h1><table class='infobox'><tr><th>Year</th><td>1999</td></tr></table>","https://en.wikipedia.org/wiki/Test") }.isFailure)
    }
}
