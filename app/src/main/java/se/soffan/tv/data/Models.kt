package se.soffan.tv.data

enum class Kind { LIVE, MOVIE, SERIES }

/** En kanal, film eller serie. */
data class Item(
    val kind: Kind,
    val id: String,
    val title: String,
    val poster: String? = null,
    val backdrop: String? = null,
    val categoryId: String = "",
    val rating: Double = 0.0,
    /** Unix-tid (sekunder) när titeln lades till hos leverantören, 0 om okänt. */
    val added: Long = 0L,
    val year: String? = null,
    val plot: String? = null,
    /** Direkt ström-URL för kanaler och filmer. Null för serier (de har avsnitt). */
    val url: String? = null,
    /** TMDB-id om leverantören skickar det – används för att matcha TMDB:s topplistor. */
    val tmdbId: String? = null,
    /** Antal dagar bakåt som leverantören sparar sändningar (catch-up). 0 = inget arkiv. */
    val archiveDays: Int = 0,
) {
    val key: String get() = "${kind.name}:$id"
}

data class Category(val id: String, val name: String)

class Section(val kind: Kind, val categories: List<Category>, items: List<Item>) {
    val items: List<Item> = items.distinctBy { it.key }

    val byCategory: Map<String, List<Item>> by lazy { this.items.groupBy { it.categoryId } }

    val categoryNames: Map<String, String> by lazy { categories.associate { it.id to it.name } }

    // ---- "Kompletta" titlar: bara dessa visas i raderna på startsidan ----
    // Ett fält krävs bara om minst 30 % av leverantörens titlar har det. Annars skulle t.ex.
    // en M3U-lista utan betyg ge en helt tom startsida.

    private fun share(p: (Item) -> Boolean): Double =
        if (this.items.isEmpty()) 0.0 else this.items.count(p).toDouble() / this.items.size

    private val needRating by lazy { share { it.rating > 0 } >= 0.3 }
    private val needYear by lazy { share { !it.year.isNullOrBlank() } >= 0.3 }
    private val needPlot by lazy { kind == Kind.SERIES && share { !it.plot.isNullOrBlank() } >= 0.3 }

    fun isComplete(i: Item): Boolean {
        if (kind == Kind.LIVE) return true
        return !i.poster.isNullOrBlank() &&
            i.title.isNotBlank() &&
            (!needRating || i.rating > 0) &&
            (!needYear || !i.year.isNullOrBlank()) &&
            (!needPlot || !i.plot.isNullOrBlank())
    }

    val complete: List<Item> by lazy { this.items.filter(::isComplete) }

    val completeByCategory: Map<String, List<Item>> by lazy { complete.groupBy { it.categoryId } }

    private val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    private val hasYears by lazy { complete.any { it.year?.toIntOrNull() != null } }
    private fun recent(i: Item, years: Int) = (i.year?.toIntOrNull() ?: 0) >= thisYear - years

    /** Betyg som går att lita på: okända titlar med 1–2 röster får ofta 10,0. */
    private fun plausible(i: Item) = i.rating in 5.0..9.5

    /**
     * "Nya": senast tillagda hos leverantören, men bara titlar från de senaste åren
     * (annars hamnar gamla klassiker som just lagts upp här). Dubbletter tas bort.
     */
    val newest: List<Item> by lazy {
        if (complete.none { it.added > 0 }) return@lazy emptyList()
        val sorted = complete.sortedByDescending { it.added }
        val fresh = if (hasYears) sorted.filter { recent(it, 2) } else sorted
        dedupe(if (fresh.size >= 15) fresh else sorted)
    }

    /**
     * "Populärt just nu": leverantörer skickar inga tittarsiffror, så vi tar titlar från
     * i år och förra året med trovärdigt betyg, sorterade efter betyg. Dubbletter tas bort.
     */
    val popular: List<Item> by lazy {
        val pool = complete.filter { plausible(it) && (!hasYears || recent(it, 1)) }
        val base = if (pool.size >= 15) pool else {
            (if (newest.isNotEmpty()) newest.take(400) else complete).filter(::plausible)
        }
        dedupe(base.sortedWith(compareByDescending<Item> { it.rating }.thenByDescending { it.added }))
    }

    val topRated: List<Item> by lazy {
        dedupe(complete.filter(::plausible).sortedByDescending { it.rating })
    }

    // ---- 4K ----
    // Leverantörer märker 4K i titeln ("Dune 4K", "[UHD]") eller i kategorin ("4K UHD MOVIES").

    fun is4k(i: Item): Boolean =
        UHD.containsMatchIn(i.title) || UHD.containsMatchIn(categoryNames[i.categoryId].orEmpty())

    fun is4kCategory(c: Category): Boolean = UHD.containsMatchIn(c.name)

    /** Alla kompletta titlar i 4K. */
    val uhd: List<Item> by lazy { complete.filter(::is4k) }

    val uhdNewest: List<Item> by lazy {
        if (uhd.none { it.added > 0 }) emptyList() else dedupe(uhd.sortedByDescending { it.added })
    }

    val uhdPopular: List<Item> by lazy {
        val pool = uhd.filter { plausible(it) && (!hasYears || recent(it, 2)) }
        dedupe((if (pool.size >= 10) pool else uhd.filter(::plausible)).sortedByDescending { it.rating })
    }

    val uhdTopRated: List<Item> by lazy { dedupe(uhd.filter(::plausible).sortedByDescending { it.rating }) }
}

private val UHD = Regex("""(?i)(^|[^a-z0-9])(4k|uhd|2160p?)([^a-z0-9]|$)""")

private val TITLE_PREFIX = Regex("""^\s*[\[(|]?[A-Z]{2,3}[\])|]?\s*[-|:]\s*""")
private val TITLE_NOISE = Regex(
    """\((19|20)\d{2}\)|\[[^\]]*]|\b(4k|uhd|fhd|hd|sd|1080p|720p|2160p|multi[- ]?sub|hevc|x265|dubbed|subbed)\b""",
    RegexOption.IGNORE_CASE,
)
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
// Årtal på slutet utan parentes: "Dune Part Two 2024", "Dune - 2024"
private val TRAILING_YEAR = Regex("""[\s\-|.]+(19|20)\d{2}\s*$""")
// Ord som leverantörer klistrar på titlar men som inte hör till filmen
private val EXTRA_WORDS = Regex(
    """\b(swe|sve|svensk text|svensktext|sv sub|eng|extended|remastered|uncut|imax|directors cut|director s cut|theatrical|web dl|webrip|bluray|hdr|dv|atmos)\b""",
    RegexOption.IGNORE_CASE,
)

/** "SE - Dune (2021) [4K]" och "EN | Dune" räknas som samma film. */
fun normalizeTitle(title: String): String =
    title.replace(TITLE_PREFIX, "")
        .replace(TITLE_NOISE, " ")
        .replace(TRAILING_YEAR, "")
        .lowercase()
        .replace("&", " and ")
        .replace(NON_WORD, " ")
        .replace(EXTRA_WORDS, " ")
        .replace(Regex("\\s+"), " ")
        .trim()

/** Behåller första förekomsten av varje titel. */
fun dedupe(items: List<Item>): List<Item> {
    val seen = HashSet<String>()
    // Årtalet ingår så att t.ex. "Blade Runner" (1982) och "Blade Runner 2049" (2017) inte slås ihop.
    return items.filter { seen.add(normalizeTitle(it.title).ifEmpty { it.key } + "|" + it.year.orEmpty()) }
}

class Catalog(val live: Section, val movies: Section, val series: Section) {
    private val index: Map<String, Item> by lazy {
        HashMap<String, Item>().apply {
            for (s in listOf(live, movies, series)) for (i in s.items) put(i.key, i)
        }
    }

    fun find(key: String): Item? = index[key]

    fun section(kind: Kind): Section = when (kind) {
        Kind.LIVE -> live
        Kind.MOVIE -> movies
        Kind.SERIES -> series
    }
}

data class Episode(
    val id: String,
    val season: Int,
    val number: Int,
    val title: String,
    val plot: String? = null,
    val image: String? = null,
    val url: String,
    val durationSecs: Int = 0,
) {
    val label: String get() = "S$season:E$number"
}

data class Details(
    val plot: String? = null,
    val genre: String? = null,
    val cast: String? = null,
    val director: String? = null,
    val year: String? = null,
    val duration: String? = null,
    val backdrop: String? = null,
    /** YouTube-id för trailern. */
    val trailer: String? = null,
)

/** Plockar ut YouTube-id ur "dQw4w9WgXcQ", "https://youtu.be/…" eller "…watch?v=…". */
fun youtubeId(raw: String?): String? {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty()) return null
    val id = when {
        "v=" in s -> s.substringAfter("v=").substringBefore('&')
        "youtu.be/" in s -> s.substringAfter("youtu.be/").substringBefore('?')
        "/embed/" in s -> s.substringAfter("/embed/").substringBefore('?')
        else -> s
    }
    return id.takeIf { it.length in 6..20 && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } }
}

data class SeriesInfo(val details: Details?, val episodes: List<Episode>)

/** Ett program i TV-tablån. Tider i millisekunder (Unix). */
data class Programme(
    val title: String,
    val description: String,
    val start: Long,
    val end: Long,
    /** Finns i leverantörens arkiv (kan ses i efterhand). */
    val hasArchive: Boolean = false,
)

/** Allt spelaren behöver veta. */
data class PlayRequest(
    val item: Item,
    val url: String,
    val title: String,
    val subtitle: String? = null,
    val episode: Episode? = null,
    val startMs: Long = 0,
    /** Kanaler att zappa mellan (live). */
    val channels: List<Item> = emptyList(),
    /** Kommande avsnitt (serier). */
    val nextEpisodes: List<Episode> = emptyList(),
    /** Inspelad sändning från leverantörens arkiv – spelas som en film (går att spola). */
    val catchup: Boolean = false,
)

/** En rad i "Fortsätt titta". */
data class HistoryEntry(
    val item: Item,
    val episode: Episode?,
    val position: Long,
    val duration: Long,
    val time: Long,
) {
    val key: String get() = item.key
    val progress: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
}
