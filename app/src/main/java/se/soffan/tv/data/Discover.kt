package se.soffan.tv.data

/**
 * Kategorier (genrer) och streamingtjänster för "Upptäck":
 * listorna hämtas från TMDB och matchas mot det som finns hos din IPTV-leverantör.
 */
data class Genre(
    val key: String,
    val name: String,
    /** TMDB-genre för filmer (null = finns inte för filmer). */
    val movieId: Int?,
    /** TMDB-genre för serier (null = finns inte för serier). */
    val tvId: Int?,
    /** Originalspråk i stället för genre, t.ex. "sv" för Svenskt. */
    val language: String? = null,
    /** Ord att leta efter i leverantörens kategorinamn när TMDB inte finns. */
    val keywords: List<String> = emptyList(),
) {
    fun supports(kind: Kind) = language != null || (if (kind == Kind.SERIES) tvId else movieId) != null

    /** TMDB-parametrar för discover, eller null om genren inte finns för typen. */
    fun params(kind: Kind): String? {
        if (language != null) return "&with_original_language=$language"
        val id = (if (kind == Kind.SERIES) tvId else movieId) ?: return null
        return "&with_genres=$id"
    }

    /** Matchar leverantörens kategorinamn, t.ex. "SE| Komedi" eller "EN - Comedy". */
    fun matchesCategory(categoryName: String): Boolean {
        val n = MatchFinder.fold(categoryName)
        return (keywords + MatchFinder.fold(name)).any { it in n }
    }
}

val GENRES = listOf(
    Genre("action", "Action", 28, 10759, keywords = listOf("action", "aventyr", "adventure")),
    Genre("komedi", "Komedi", 35, 35, keywords = listOf("komedi", "comedy")),
    Genre("drama", "Drama", 18, 18, keywords = listOf("drama")),
    Genre("thriller", "Thriller", 53, null, keywords = listOf("thriller")),
    Genre("krim", "Kriminal", 80, 80, keywords = listOf("krim", "crime", "deckare")),
    Genre("skrack", "Skräck", 27, null, keywords = listOf("skrack", "horror", "rysare")),
    Genre("scifi", "Sci-fi & fantasy", 878, 10765, keywords = listOf("sci-fi", "scifi", "science", "fantasy")),
    Genre("animerat", "Animerat", 16, 16, keywords = listOf("anim", "tecknat", "cartoon")),
    Genre("familj", "Familj & barn", 10751, 10751, keywords = listOf("familj", "family", "barn", "kids")),
    Genre("dokumentar", "Dokumentär", 99, 99, keywords = listOf("dokument", "documentary")),
    Genre("romantik", "Romantik", 10749, null, keywords = listOf("romantik", "romance")),
    Genre("mysterium", "Mysterium", 9648, 9648, keywords = listOf("mystery", "mysterium")),
    Genre("reality", "Reality", null, 10764, keywords = listOf("reality")),
    Genre("svenskt", "Svenskt", null, null, language = "sv", keywords = listOf("svensk", "swedish", "nordic")),
)

data class StreamingService(val key: String, val name: String) {
    /** Känner igen tjänstens namn i TMDB:s lista över leverantörer i Sverige. */
    fun matchesProvider(providerName: String): Boolean {
        val p = providerName.lowercase().trim()
        return when (key) {
            "netflix" -> p.startsWith("netflix")
            "max" -> p == "max" || p.startsWith("max ") || p.contains("hbo max")
            "disney" -> p.startsWith("disney")
            "viaplay" -> p.startsWith("viaplay")
            "prime" -> p.contains("prime video") && !p.contains("channel")
            "svt" -> p.startsWith("svt")
            else -> false
        }
    }
}

val SERVICES = listOf(
    StreamingService("netflix", "Netflix"),
    StreamingService("max", "Max"),
    StreamingService("disney", "Disney+"),
    StreamingService("viaplay", "Viaplay"),
    StreamingService("prime", "Prime Video"),
    StreamingService("svt", "SVT Play"),
)

/** Sortering för raderna Populärt / Bäst betyg / Nytt. */
object DiscoverSort {
    fun popular() = "&sort_by=popularity.desc"

    fun topRated(kind: Kind) =
        "&sort_by=vote_average.desc&vote_count.gte=" + (if (kind == Kind.SERIES) 150 else 300)

    /** Det populäraste som kommit det senaste året (helt färska titlar har leverantören sällan). */
    fun newest(kind: Kind): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val today = fmt.format(java.util.Date())
        val from = fmt.format(java.util.Date(System.currentTimeMillis() - 400L * 24 * 3600 * 1000))
        val field = if (kind == Kind.SERIES) "first_air_date" else "primary_release_date"
        return "&sort_by=popularity.desc&$field.gte=$from&$field.lte=$today"
    }

    /** Allt som går att se i Sverige (streaming, hyra eller köpa) – när ingen tjänst är vald. */
    const val SWEDEN = "&watch_region=SE&with_watch_monetization_types=flatrate%7Cfree%7Cads%7Crent%7Cbuy"
}
