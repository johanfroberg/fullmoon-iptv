package se.soffan.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import javax.net.ssl.SSLException

/**
 * Xtream Codes-API:t som de flesta IPTV-leverantörer har.
 * Ger kategorier, betyg och datum – det som behövs för Netflix-liknande rader.
 */
class XtreamSource(
    server: String,
    private val user: String,
    private val pass: String,
    private val filter: CategoryFilter,
) : Source {

    private var base: String = server.trim().trimEnd('/')
        .let { if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it" }
        .removeSuffix("/player_api.php")
        .removeSuffix("/get.php")
        .trimEnd('/')

    private var liveExt = "ts"
    private var serverTimeZone: java.util.TimeZone = java.util.TimeZone.getDefault()

    private fun api(action: String? = null, extra: String = ""): String {
        val sb = StringBuilder("$base/player_api.php?username=${enc(user)}&password=${enc(pass)}")
        if (action != null) sb.append("&action=").append(action)
        sb.append(extra)
        return sb.toString()
    }

    private fun enc(s: String) = URLEncoder.encode(s.trim(), "UTF-8")

    override suspend fun loadCatalog(progress: (String) -> Unit): Catalog = withContext(Dispatchers.IO) {
        progress("Loggar in…")
        authenticate()
        progress("Hämtar kanaler, filmer och serier…")
        coroutineScope {
            val live = async { section(Kind.LIVE, "get_live_categories", "get_live_streams") }
            val movies = async { section(Kind.MOVIE, "get_vod_categories", "get_vod_streams") }
            val series = async { section(Kind.SERIES, "get_series_categories", "get_series") }
            Catalog(live.await(), movies.await(), series.await())
        }
    }

    private fun authenticate() {
        val json = try {
            JSONObject(fetchLogin())
        } catch (e: JSONException) {
            throw IOException("Servern svarade inte som en Xtream-server. Kontrollera adressen (t.ex. http://server.com:8080).")
        }
        val info = json.optJSONObject("user_info") ?: throw IOException("Oväntat svar från servern.")
        if (info.optString("auth") != "1") throw IOException("Fel användarnamn eller lösenord.")
        val status = info.optString("status")
        if (status.isNotEmpty() && !status.equals("Active", ignoreCase = true)) {
            throw IOException("Kontot är inte aktivt (status: $status).")
        }
        // HLS (m3u8) klarar avbrott bättre i ExoPlayer. Spelaren faller tillbaka på .ts vid fel.
        // Arkivadresser anges i serverns lokala tid.
        json.optJSONObject("server_info")?.optString("timezone")?.takeIf { it.isNotBlank() }?.let {
            serverTimeZone = java.util.TimeZone.getTimeZone(it)
        }
        val formats = info.optJSONArray("allowed_output_formats")
        if (formats != null) {
            val list = (0 until formats.length()).map { formats.optString(it) }
            liveExt = if ("m3u8" in list) "m3u8" else "ts"
        }
    }

    /** Många servrar kör bara http. Om https misslyckas med TLS-fel provar vi http automatiskt. */
    private fun fetchLogin(): String = try {
        Http.getString(api())
    } catch (e: SSLException) {
        if (!base.startsWith("https://")) throw e
        base = "http://" + base.removePrefix("https://")
        Http.getString(api())
    }

    private fun section(kind: Kind, catAction: String, listAction: String): Section {
        val cats = ArrayList<Category>()
        Http.get(api(catAction)) { r ->
            readObjectArray(r) { o ->
                val id = o["category_id"] ?: return@readObjectArray
                cats += Category(id, o["category_name"]?.trim().orEmpty().ifEmpty { "Övrigt" })
            }
        }
        // Om "börjar med"-filtret inte matchar en enda kategori (fel prefix för just den här
        // leverantören) visas allt i stället för en tom app – språkfiltret gäller fortfarande.
        val allowed = cats.filter { filter.accepts(it.name) }
            .ifEmpty { cats.filter { filter.acceptsIgnoringPrefix(it.name) } }
        val allowedIds = allowed.mapTo(HashSet()) { it.id }
        val filtering = allowed.size != cats.size

        val items = ArrayList<Item>()
        Http.get(api(listAction)) { r ->
            readObjectArray(r) { o ->
                val item = toItem(kind, o) ?: return@readObjectArray
                if ((!filtering || item.categoryId in allowedIds) && filter.acceptsTitle(item.title)) items += item
            }
        }
        return Section(kind, allowed, items)
    }

    private fun rating(o: Map<String, String>): Double {
        val r = o["rating"]?.toDoubleOrNull()?.takeIf { it > 0 }
            ?: o["rating_5based"]?.toDoubleOrNull()?.times(2)
            ?: 0.0
        return r.coerceIn(0.0, 10.0)
    }

    private fun tmdbId(o: Map<String, String>): String? =
        (o["tmdb"] ?: o["tmdb_id"])?.trim()?.takeIf { it.isNotEmpty() && it != "0" && it.all(Char::isDigit) }

    private fun toItem(kind: Kind, o: Map<String, String>): Item? {
        val name = o["name"]?.trim().orEmpty()
        return when (kind) {
            Kind.LIVE -> {
                val id = o["stream_id"] ?: return null
                Item(
                    kind, id, name,
                    poster = o["stream_icon"].asImage(),
                    categoryId = o["category_id"].orEmpty(),
                    added = o["added"].toLongSafe(),
                    url = "$base/live/$user/$pass/$id.$liveExt",
                    archiveDays = if (o["tv_archive"] == "1") (o["tv_archive_duration"]?.toIntOrNull() ?: 1).coerceAtLeast(1) else 0,
                )
            }
            Kind.MOVIE -> {
                val id = o["stream_id"] ?: return null
                val ext = o["container_extension"]?.trim()?.ifEmpty { null } ?: "mp4"
                Item(
                    kind, id, name,
                    poster = o["stream_icon"].asImage(),
                    categoryId = o["category_id"].orEmpty(),
                    rating = rating(o),
                    added = o["added"].toLongSafe(),
                    year = o["year"]?.take(4)?.ifBlank { null } ?: yearFromTitle(name),
                    url = "$base/movie/$user/$pass/$id.$ext",
                    tmdbId = tmdbId(o),
                )
            }
            Kind.SERIES -> {
                val id = o["series_id"] ?: return null
                Item(
                    kind, id, name,
                    poster = o["cover"].asImage(),
                    backdrop = o["backdrop_path"].asImage(),
                    categoryId = o["category_id"].orEmpty(),
                    rating = rating(o),
                    added = o["last_modified"].toLongSafe(),
                    year = (o["releaseDate"] ?: o["release_date"] ?: o["year"])?.take(4)?.ifBlank { null }
                        ?: yearFromTitle(name),
                    plot = o["plot"]?.trim()?.ifBlank { null },
                    tmdbId = tmdbId(o),
                )
            }
        }
    }

    override suspend fun movieDetails(item: Item): Details? = withContext(Dispatchers.IO) {
        val json = JSONObject(Http.getString(api("get_vod_info", "&vod_id=${item.id}")))
        val info = json.optJSONObject("info") ?: return@withContext null
        Details(
            plot = info.str("plot", "description"),
            genre = info.str("genre"),
            cast = info.str("cast", "actors"),
            director = info.str("director"),
            year = info.str("releasedate", "release_date", "year")?.take(4),
            duration = info.str("duration"),
            backdrop = info.firstImage("backdrop_path"),
            trailer = youtubeId(info.str("youtube_trailer", "trailer")),
        )
    }

    override suspend fun refreshLive(): Section = withContext(Dispatchers.IO) {
        section(Kind.LIVE, "get_live_categories", "get_live_streams")
    }

    override suspend fun shortEpg(item: Item, limit: Int): List<Programme> = withContext(Dispatchers.IO) {
        if (item.kind != Kind.LIVE) return@withContext emptyList()
        val json = JSONObject(Http.getString(api("get_short_epg", "&stream_id=${item.id}&limit=$limit")))
        parseListings(json.optJSONArray("epg_listings"))
    }

    override suspend fun archiveEpg(item: Item): List<Programme> = withContext(Dispatchers.IO) {
        if (item.kind != Kind.LIVE || item.archiveDays <= 0) return@withContext emptyList()
        // Hela tablån inklusive arkivet (flera dagar bakåt).
        val json = JSONObject(Http.getString(api("get_simple_data_table", "&stream_id=${item.id}")))
        val now = System.currentTimeMillis()
        val oldest = now - item.archiveDays * 24L * 3_600_000
        parseListings(json.optJSONArray("epg_listings"))
            .filter { it.end <= now && it.start >= oldest && it.hasArchive }
            .sortedByDescending { it.start }
    }

    override fun catchupUrl(item: Item, start: Long, end: Long): String? {
        if (item.archiveDays <= 0) return null
        // Starta 2 min före och lägg till 10 min efter, så att inget missas om tablån inte är exakt.
        val from = start - 2 * 60_000
        val minutes = ((minOf(end, System.currentTimeMillis()) - from) / 60_000 + 10).coerceAtLeast(5)
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.US).apply { timeZone = serverTimeZone }
        return "$base/timeshift/$user/$pass/$minutes/${fmt.format(java.util.Date(from))}/${item.id}.ts"
    }

    private fun parseListings(arr: org.json.JSONArray?): List<Programme> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val start = o.str("start_timestamp")?.toLongOrNull()?.times(1000) ?: return@mapNotNull null
            val end = o.str("stop_timestamp", "end_timestamp")?.toLongOrNull()?.times(1000) ?: (start + 2 * 3_600_000)
            Programme(
                title = decodeEpg(o.str("title").orEmpty()),
                description = decodeEpg(o.str("description").orEmpty()),
                start = start,
                end = end,
                // Saknas fältet antar vi att arkivet täcker programmet.
                hasArchive = o.str("has_archive")?.let { it == "1" } ?: true,
            )
        }
    }

    /** Xtream skickar titlar base64-kodade (men inte alla servrar). */
    private fun decodeEpg(s: String): String {
        if (s.isEmpty()) return s
        return try {
            val decoded = String(android.util.Base64.decode(s, android.util.Base64.DEFAULT), Charsets.UTF_8)
            if (decoded.any { it == '\uFFFD' || (it.isISOControl() && it != '\n' && it != '\r' && it != '\t') }) s else decoded
        } catch (e: IllegalArgumentException) {
            s
        }
    }

    override suspend fun seriesInfo(item: Item): SeriesInfo = withContext(Dispatchers.IO) {
        val json = JSONObject(Http.getString(api("get_series_info", "&series_id=${item.id}")))
        val info = json.optJSONObject("info")
        val details = info?.let {
            Details(
                plot = it.str("plot"),
                genre = it.str("genre"),
                cast = it.str("cast"),
                director = it.str("director"),
                year = it.str("releaseDate", "release_date")?.take(4),
                backdrop = it.firstImage("backdrop_path"),
                trailer = youtubeId(it.str("youtube_trailer", "trailer")),
            )
        }
        val episodes = ArrayList<Episode>()

        fun addSeason(arr: JSONArray, seasonKey: Int) {
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val id = e.str("id") ?: continue
                val ext = e.str("container_extension") ?: "mp4"
                val ei = e.optJSONObject("info")
                episodes += Episode(
                    id = id,
                    season = e.str("season")?.toIntOrNull() ?: seasonKey,
                    number = e.str("episode_num")?.toIntOrNull() ?: (i + 1),
                    title = e.str("title") ?: "Avsnitt ${i + 1}",
                    plot = ei?.str("plot"),
                    image = ei?.str("movie_image", "cover_big").asImage(),
                    url = "$base/series/$user/$pass/$id.$ext",
                    durationSecs = ei?.str("duration_secs")?.toIntOrNull() ?: 0,
                )
            }
        }

        when (val raw = json.opt("episodes")) {
            is JSONObject -> raw.keys().forEach { k -> raw.optJSONArray(k)?.let { addSeason(it, k.toIntOrNull() ?: 1) } }
            is JSONArray -> for (i in 0 until raw.length()) raw.optJSONArray(i)?.let { addSeason(it, i + 1) }
        }
        SeriesInfo(details, episodes.sortedWith(compareBy({ it.season }, { it.number })))
    }
}
