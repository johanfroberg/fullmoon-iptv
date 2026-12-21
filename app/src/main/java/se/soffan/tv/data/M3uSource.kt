package se.soffan.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader

/**
 * Vanlig M3U-spellista. Gruppnamn (group-title) blir kategorier,
 * filer som "Serie S01E02" grupperas automatiskt till serier med avsnitt.
 */
class M3uSource(private val url: String, private val filter: CategoryFilter) : Source {

    private val episodes = HashMap<String, MutableList<Episode>>()

    override suspend fun loadCatalog(progress: (String) -> Unit): Catalog = withContext(Dispatchers.IO) {
        progress("Hämtar spellistan…")
        episodes.clear()
        val live = ArrayList<Item>()
        val movies = ArrayList<Item>()
        val series = LinkedHashMap<String, Item>()
        val liveCats = LinkedHashSet<String>()
        val movieCats = LinkedHashSet<String>()
        val seriesCats = LinkedHashSet<String>()

        Http.get(url.trim()) { r ->
            val br = BufferedReader(r)
            var info: String? = null
            var count = 0
            while (true) {
                val line = br.readLine() ?: break
                val t = line.trim()
                when {
                    t.startsWith("#EXTINF", ignoreCase = true) -> info = t
                    t.isEmpty() || t.startsWith("#") -> Unit
                    else -> {
                        val extinf = info
                        info = null
                        val attrs = extinf?.let { parseAttrs(it) } ?: emptyMap()
                        val name = extinf?.let { extinfName(it) }?.ifBlank { null }
                            ?: attrs["tvg-name"]
                            ?: t.substringAfterLast('/').substringBefore('?')
                        val group = attrs["group-title"]?.trim()?.ifEmpty { null } ?: "Övrigt"
                        if (!filter.accepts(group) || !filter.acceptsTitle(name)) continue
                        val logo = attrs["tvg-logo"].asImage()

                        val lower = t.lowercase().substringBefore('?')
                        val seriesPath = "/series/" in lower
                        val moviePath = "/movie/" in lower
                        val isFile = FILE_EXT.any { lower.endsWith(it) }
                        val ep = EPISODE.find(name)

                        when {
                            ep != null && (seriesPath || isFile) -> {
                                val showTitle = ep.groupValues[1].trim(' ', '-', '.', '_', '|', ':').ifEmpty { group }
                                val seriesId = stableId(group + "|" + showTitle.lowercase())
                                if (seriesId !in series) {
                                    series[seriesId] = Item(Kind.SERIES, seriesId, showTitle, poster = logo, categoryId = group)
                                    seriesCats += group
                                }
                                episodes.getOrPut(seriesId) { ArrayList() } += Episode(
                                    id = stableId(t),
                                    season = ep.groupValues[2].toIntOrNull() ?: 1,
                                    number = ep.groupValues[3].toIntOrNull() ?: 1,
                                    title = name,
                                    image = logo,
                                    url = t,
                                )
                            }
                            moviePath || seriesPath || isFile -> {
                                movies += Item(Kind.MOVIE, stableId(t), name, poster = logo, categoryId = group, year = yearFromTitle(name), url = t)
                                movieCats += group
                            }
                            else -> {
                                live += Item(Kind.LIVE, stableId(t), name, poster = logo, categoryId = group, url = t)
                                liveCats += group
                            }
                        }
                        count++
                        if (count % 5000 == 0) progress("Läser spellistan… $count poster")
                    }
                }
            }
        }

        fun cats(names: Set<String>) = names.map { Category(it, it) }
        Catalog(
            live = Section(Kind.LIVE, cats(liveCats), live),
            movies = Section(Kind.MOVIE, cats(movieCats), movies),
            series = Section(Kind.SERIES, cats(seriesCats), series.values.toList()),
        )
    }

    override suspend fun refreshLive(): Section = loadCatalog { }.live

    override suspend fun seriesInfo(item: Item): SeriesInfo {
        val eps = episodes[item.id].orEmpty()
            .distinctBy { it.id }
            .sortedWith(compareBy({ it.season }, { it.number }))
        return SeriesInfo(null, eps)
    }

    private companion object {
        val ATTR = Regex("""([\w-]+)="([^"]*)"""")
        val EPISODE = Regex("""^(.*?)[\s._\-|]*[Ss](\d{1,2})[\s._\-]*[Ee](\d{1,3})""")
        val FILE_EXT = listOf(".mp4", ".mkv", ".avi", ".mov", ".m4v", ".wmv", ".webm")

        fun parseAttrs(line: String): Map<String, String> =
            ATTR.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

        /** Namnet står efter första kommatecknet som kommer efter attributen. */
        fun extinfName(line: String): String {
            val lastQuote = line.lastIndexOf('"')
            val comma = line.indexOf(',', if (lastQuote >= 0) lastQuote else 0)
            return if (comma >= 0) line.substring(comma + 1).trim() else ""
        }

        fun stableId(s: String): String = Integer.toHexString(s.hashCode()) + s.length.toString(36)
    }
}
