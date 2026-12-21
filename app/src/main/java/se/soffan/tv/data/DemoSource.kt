package se.soffan.tv.data

/**
 * Fritt tillgängliga testvideor (Blender Foundation m.fl.) så att du kan prova
 * menyerna och spelaren utan något IPTV-konto.
 */
class DemoSource : Source {
    private val b = "https://storage.googleapis.com/gtv-videos-bucket/sample/"
    private val day = 86_400L
    private val now = System.currentTimeMillis() / 1000

    private fun movie(file: String, title: String, cat: String, rating: Double, daysAgo: Int, year: String, plot: String) =
        Item(
            Kind.MOVIE, file, title,
            poster = "${b}images/$file.jpg",
            backdrop = "${b}images/$file.jpg",
            categoryId = cat, rating = rating, added = now - daysAgo * day, year = year, plot = plot,
            url = "$b$file.mp4",
        )

    private val movies = listOf(
        movie("BigBuckBunny", "Big Buck Bunny", "anim", 7.8, 1, "2008",
            "En stor, snäll kanin får nog av tre busiga gnagare och bestämmer sig för att slå tillbaka."),
        movie("Sintel", "Sintel", "anim", 8.1, 3, "2010",
            "En ung kvinna letar efter sin försvunna drakunge genom ett farligt och ensamt landskap."),
        movie("ElephantsDream", "Elephants Dream", "anim", 6.9, 9, "2006",
            "Två män utforskar en surrealistisk, mekanisk värld där ingenting är som det verkar."),
        movie("TearsOfSteel", "Tears of Steel", "scifi", 7.2, 2, "2012",
            "En grupp krigare och forskare samlas i Amsterdam för att rädda världen från robotar."),
        movie("ForBiggerBlazes", "For Bigger Blazes", "short", 5.9, 20, "2014", "Kort reklamfilm."),
        movie("ForBiggerEscapes", "For Bigger Escapes", "short", 6.1, 21, "2014", "Kort reklamfilm."),
        movie("ForBiggerFun", "For Bigger Fun", "short", 6.4, 22, "2014", "Kort reklamfilm."),
        movie("ForBiggerJoyrides", "For Bigger Joyrides", "short", 6.0, 23, "2014", "Kort reklamfilm."),
        movie("ForBiggerMeltdowns", "For Bigger Meltdowns", "short", 5.7, 24, "2014", "Kort reklamfilm."),
        movie("SubaruOutbackOnStreetAndDirt", "Subaru Outback On Street And Dirt", "motor", 6.6, 5, "2015",
            "Provkörning på asfalt och grus."),
        movie("VolkswagenGTIReview", "Volkswagen GTI Review", "motor", 6.8, 6, "2015", "Test av en klassisk hot hatch."),
        movie("WeAreGoingOnBullrun", "We Are Going On Bullrun", "motor", 6.3, 7, "2015", "Roadtrip med snabba bilar."),
        movie("WhatCarCanYouGetForAGrand", "What Car Can You Get For A Grand?", "motor", 7.0, 8, "2015",
            "Vilken bil får man för en tusenlapp?"),
    )

    private val series = listOf(
        Item(Kind.SERIES, "blender", "Blender Open Movies", poster = "${b}images/Sintel.jpg",
            backdrop = "${b}images/ElephantsDream.jpg", categoryId = "anim", rating = 8.0, added = now - 2 * day,
            year = "2006", plot = "Samlingen av Blender Foundations öppna kortfilmer som en serie."),
        Item(Kind.SERIES, "chromecast", "For Bigger…", poster = "${b}images/ForBiggerFun.jpg",
            backdrop = "${b}images/ForBiggerEscapes.jpg", categoryId = "short", rating = 6.2, added = now - 12 * day,
            year = "2014", plot = "Korta reklamfilmer, ett avsnitt i taget."),
    )

    private val live = listOf(
        Item(Kind.LIVE, "mux", "Testkanal 1", categoryId = "test",
            url = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"),
        Item(Kind.LIVE, "apple", "Testkanal 2", categoryId = "test",
            url = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"),
        Item(Kind.LIVE, "bunny", "Testkanal 3", categoryId = "test", url = "${b}BigBuckBunny.mp4"),
    )

    override suspend fun loadCatalog(progress: (String) -> Unit): Catalog = Catalog(
        live = Section(Kind.LIVE, listOf(Category("test", "Testkanaler")), live),
        movies = Section(
            Kind.MOVIE,
            listOf(Category("anim", "Animerat"), Category("scifi", "Sci-fi"), Category("motor", "Motor"), Category("short", "Kortfilmer")),
            movies,
        ),
        series = Section(Kind.SERIES, listOf(Category("anim", "Animerat"), Category("short", "Kortfilmer")), series),
    )

    override suspend fun seriesInfo(item: Item): SeriesInfo {
        val files = if (item.id == "blender") {
            listOf("BigBuckBunny", "ElephantsDream", "Sintel", "TearsOfSteel")
        } else {
            listOf("ForBiggerBlazes", "ForBiggerEscapes", "ForBiggerFun", "ForBiggerJoyrides", "ForBiggerMeltdowns")
        }
        val eps = files.mapIndexed { i, f ->
            val m = movies.first { it.id == f }
            Episode(id = "${item.id}-$f", season = 1, number = i + 1, title = m.title, plot = m.plot, image = m.poster, url = m.url!!)
        }
        return SeriesInfo(Details(plot = item.plot, backdrop = item.backdrop), eps)
    }
}
