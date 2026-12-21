package se.soffan.tv.data

import android.util.JsonReader
import android.util.JsonToken
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.Reader
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** En innehållskälla: Xtream Codes-konto, M3U-spellista eller demo. */
interface Source {
    suspend fun loadCatalog(progress: (String) -> Unit): Catalog
    suspend fun movieDetails(item: Item): Details? = null
    suspend fun seriesInfo(item: Item): SeriesInfo

    /** Hämtar en färsk kanallista (eventkanaler byter namn inför varje match). */
    suspend fun refreshLive(): Section? = null

    /** Kommande program på en kanal enligt leverantörens TV-tablå. */
    suspend fun shortEpg(item: Item, limit: Int): List<Programme> = emptyList()

    /** Tidigare program på en kanal som finns i leverantörens arkiv (catch-up). */
    suspend fun archiveEpg(item: Item): List<Programme> = emptyList()

    /** Adress för att spela en sändning i efterhand, eller null om det inte stöds. */
    fun catchupUrl(item: Item, start: Long, end: Long): String? = null
}

enum class SourceType { XTREAM, M3U, DEMO }

data class Config(
    val type: SourceType,
    val server: String = "",
    val user: String = "",
    val pass: String = "",
    val m3uUrl: String = "",
    /** T.ex. "SE, EN" – visa bara kategorier som börjar med dessa prefix. Tomt = allt. */
    val categoryFilter: String = "",
    val hideAdult: Boolean = true,
    /** Språk att visa, t.ex. "SV, EN". Titlar/kategorier märkta med andra språk ([CZ], DE - …) döljs. Tomt = alla. */
    val languages: String = DEFAULT_LANGUAGES,
    /** TMDB API-nyckel (v3) eller "API Read Access Token" (v4). Tomt = ingen TMDB. */
    val tmdbKey: String = "",
    /** Lag att följa, t.ex. "Timrå, Brynäs". Varje lag får en knapp på startsidan. */
    val teams: String = "",
    /** Spela trailers i appens egen spelare i stället för i YouTube-appen. */
    val trailerInApp: Boolean = false,
) {
    val teamList: List<String> get() = teams.split(',', ';').map { it.trim() }.filter { it.length >= 2 }

    fun createSource(): Source {
        val filter = CategoryFilter(categoryFilter, hideAdult, languages)
        return when (type) {
            SourceType.XTREAM -> XtreamSource(server, user, pass, filter)
            SourceType.M3U -> M3uSource(m3uUrl, filter)
            SourceType.DEMO -> DemoSource()
        }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("type", type.name)
        .put("server", server)
        .put("user", user)
        .put("pass", pass)
        .put("m3uUrl", m3uUrl)
        .put("categoryFilter", categoryFilter)
        .put("hideAdult", hideAdult)
        .put("languages", languages)
        .put("tmdbKey", tmdbKey)
        .put("teams", teams)
        .put("trailerInApp", trailerInApp)

    companion object {
        const val DEFAULT_LANGUAGES = "SV, EN"

        fun fromJson(o: JSONObject) = Config(
            type = SourceType.valueOf(o.optString("type", SourceType.XTREAM.name)),
            server = o.optString("server"),
            user = o.optString("user"),
            pass = o.optString("pass"),
            m3uUrl = o.optString("m3uUrl"),
            categoryFilter = o.optString("categoryFilter"),
            hideAdult = o.optBoolean("hideAdult", true),
            languages = if (o.has("languages")) o.optString("languages") else DEFAULT_LANGUAGES,
            tmdbKey = o.optString("tmdbKey"),
            teams = o.optString("teams"),
            trailerInApp = o.optBoolean("trailerInApp", false),
        )
    }
}

class CategoryFilter(spec: String, private val hideAdult: Boolean, languages: String = "") {
    // "SE" räknas även som SWE, SV, NORDIC, SWEDEN … och "EN" som ENG, UK, US …
    private val tokens = spec.split(',', ';', ' ')
        .map { it.trim().uppercase() }
        .filter { it.isNotEmpty() }
        .flatMap { (LANG_ALIASES[it] ?: emptySet()) + it }
        .distinct()

    /** null = alla språk tillåtna. */
    private val allowedLangs: Set<String>? = languages.split(',', ';', ' ')
        .map { it.trim().uppercase() }
        .filter { it.isNotEmpty() }
        .flatMap { LANG_ALIASES[it] ?: setOf(it) }
        .toSet()
        .ifEmpty { null }

    fun accepts(name: String): Boolean {
        if (!acceptsIgnoringPrefix(name)) return false
        if (tokens.isEmpty()) return true
        val up = name.uppercase()
        // "SE| Action", "|SE| Drama", "[SE] Komedi", "SE - Barn" …
        val n = up.trimStart { !it.isLetterOrDigit() }
        return tokens.any { t -> n.startsWith(t) && (n.length == t.length || !n[t.length].isLetterOrDigit()) }
    }

    /** Vuxen- och språkfiltret, men inte "börjar med"-filtret. */
    fun acceptsIgnoringPrefix(name: String): Boolean {
        if (hideAdult && ADULT.any { it in name.uppercase() }) return false
        return languageOk(name)
    }

    /**
     * För enskilda titlar, t.ex. "[CZ] Duna" eller "DE - Dune".
     * Även titlar utan märkning men med tydligt utländska bokstäver, som
     * "Mizerové: Na život a na smrt" (tjeckiska ž) eller "Szybcy i wściekli" (polska ś).
     */
    fun acceptsTitle(title: String): Boolean {
        if (!languageOk(title)) return false
        val allowed = allowedLangs ?: return true
        val langs = scriptLanguages(title)
        return langs.isEmpty() || langs.any { it in allowed }
    }

    private fun languageOk(text: String): Boolean {
        val allowed = allowedLangs ?: return true
        // Bara riktiga språkkoder räknas. Märkningar som "NF -" (Netflix), "AMZ |", "TOP", "HBO"
        // är inga språk och ska inte göra att en film sorteras bort.
        val tags = languageTags(text).filter { it in allowed || it in FOREIGN }
        return tags.isEmpty() || tags.any { it in allowed }
    }

    companion object {
        private val ADULT = listOf("XXX", "ADULT", "18+", "PORN", "VUXEN")

        private val SWEDISH = setOf("SE", "SV", "SW", "SWE", "SVE", "NORDIC", "SCANDI", "SCAN", "SVENSKA", "SWEDISH", "SWEDEN", "SVERIGE", "SVENSK")
        private val ENGLISH = setOf("EN", "ENG", "UK", "US", "GB", "USA", "ENGLISH", "ENGLAND")
        private val LANG_ALIASES: Map<String, Set<String>> = buildMap {
            for (k in SWEDISH) put(k, SWEDISH)
            for (k in ENGLISH) put(k, ENGLISH)
        }

        /** Språk- och landskoder som IPTV-leverantörer märker titlar och kategorier med (utom svenska/engelska). */
        private val FOREIGN = setOf(
            "DE", "GER", "AT", "CH", "FR", "FRA", "BE", "IT", "ITA", "ES", "ESP", "SPA", "PT", "POR", "BR", "LAT", "MX",
            "NL", "NLD", "DUT", "PL", "POL", "CZ", "CZE", "SK", "SVK", "HU", "HUN", "RO", "ROM", "BG", "BUL",
            "GR", "GRE", "TR", "TUR", "AR", "ARA", "RU", "RUS", "UA", "UKR", "AL", "ALB", "HR", "RS", "SRB", "BA", "SI", "MK",
            "YU", "EXYU", "DK", "DAN", "NO", "NOR", "FI", "FIN", "IS", "IN", "IND", "HIN", "PK", "BD", "CN", "CHN", "JP", "JAP",
            "KR", "KOR", "TH", "VN", "ID", "PH", "IR", "PER", "IL", "HEB", "KU", "KUR", "AF", "SO", "ARM", "GEO", "AZ", "LT", "LV", "EE",
        )

        /** Märkningar som inte är språk. */
        private val NOT_LANGUAGE = setOf(
            "HD", "SD", "FHD", "UHD", "HDR", "VIP", "NEW", "TV", "VOD", "PPV", "XXX", "THE", "AND", "OF",
            "SUB", "SUBS", "DUB", "MULTI", "CAM", "TS", "RAW", "LQ", "HQ",
        )

        // [CZ] … | |DE| … | (FR) … | CZ - … | DE: … | PL| … och [CZ] i slutet
        private val BRACKET_TAG = Regex("""[\[|(]\s*([A-Z]{2,3})\s*[\]|)]""")
        private val PREFIX_TAG = Regex("""^\s*([A-Z]{2,3})\s*[-:|]\s""")
        private val PREFIX_TAG_TIGHT = Regex("""^\s*([A-Z]{2,3})[:|]""")

        /**
         * Bokstäver som inte finns i svenska eller engelska, och vilka språk de hör till.
         * (å, ä, ö, é och ü räknas inte – de förekommer i svenska och engelska titlar.)
         */
        private val SCRIPT_HINTS = listOf(
            Regex("[ěščřžůňťďĚŠČŘŽŮŇŤĎľĺŕĽĹŔ]") to setOf("CZ", "CS", "SK"),
            Regex("[ąęłńśźżćĄĘŁŃŚŹŻĆ]") to setOf("PL"),
            Regex("[őűŐŰ]") to setOf("HU"),
            Regex("[ğşıİĞŞ]") to setOf("TR"),
            Regex("[șțăȘȚĂ]") to setOf("RO"),
            Regex("[ß]") to setOf("DE"),
            Regex("[đĐ]") to setOf("HR", "RS", "BA", "YU"),
            Regex("[\\u0400-\\u04FF]") to setOf("RU", "UA", "BG", "RS", "MK"),
            Regex("[\\u0370-\\u03FF]") to setOf("GR"),
            Regex("[\\u0600-\\u06FF]") to setOf("AR", "IR", "KU"),
        )

        /** Språk som titelns bokstäver avslöjar (tom = inget särskilt). */
        fun scriptLanguages(text: String): Set<String> =
            SCRIPT_HINTS.filter { it.first.containsMatchIn(text) }.flatMap { it.second }.toSet()

        fun languageTags(text: String): Set<String> {
            val tags = HashSet<String>()
            BRACKET_TAG.findAll(text).forEach { tags += it.groupValues[1] }
            PREFIX_TAG.find(text)?.let { tags += it.groupValues[1] }
            PREFIX_TAG_TIGHT.find(text)?.let { tags += it.groupValues[1] }
            tags.removeAll(NOT_LANGUAGE)
            return tags
        }
    }
}

object Http {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 12; Google TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36 SkrideliMate/1.0"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }
        .build()

    /** Blockerande – anropa från Dispatchers.IO. Faller tillbaka på http om servern inte kan https. */
    fun <T> get(url: String, headers: Map<String, String> = emptyMap(), block: (Reader) -> T): T = try {
        getOnce(url, headers, block)
    } catch (e: SSLException) {
        if (!url.startsWith("https://", ignoreCase = true)) throw e
        getOnce("http://" + url.substring("https://".length), headers, block)
    }

    private fun <T> getOnce(url: String, headers: Map<String, String>, block: (Reader) -> T): T {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        val request = builder.build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Servern svarade med felkod ${resp.code}")
            val body = resp.body ?: throw IOException("Tomt svar från servern")
            return block(body.charStream())
        }
    }

    fun getString(url: String, headers: Map<String, String> = emptyMap()): String = get(url, headers) { it.readText() }
}

// ---------- JSON-hjälpare ----------

/** Läser en stor JSON-array med objekt strömmande, så att även 50 000 filmer ryms i TV:ns minne. */
internal fun readObjectArray(reader: Reader, onObject: (Map<String, String>) -> Unit) {
    JsonReader(reader).use { jr ->
        jr.isLenient = true
        if (jr.peek() != JsonToken.BEGIN_ARRAY) {
            jr.skipValue()
            return
        }
        jr.beginArray()
        while (jr.hasNext()) {
            if (jr.peek() == JsonToken.BEGIN_OBJECT) onObject(readFlatObject(jr)) else jr.skipValue()
        }
        jr.endArray()
    }
}

/** Platt objekt: strängar/tal sparas, för arrayer sparas första strängen, nästlade objekt hoppas över. */
private fun readFlatObject(jr: JsonReader): Map<String, String> {
    val map = HashMap<String, String>()
    jr.beginObject()
    while (jr.hasNext()) {
        val name = jr.nextName()
        when (jr.peek()) {
            JsonToken.STRING, JsonToken.NUMBER -> map[name] = jr.nextString()
            JsonToken.BOOLEAN -> map[name] = jr.nextBoolean().toString()
            JsonToken.NULL -> jr.nextNull()
            JsonToken.BEGIN_ARRAY -> {
                jr.beginArray()
                var first: String? = null
                while (jr.hasNext()) {
                    if (first == null && jr.peek() == JsonToken.STRING) first = jr.nextString() else jr.skipValue()
                }
                jr.endArray()
                if (first != null) map[name] = first
            }
            else -> jr.skipValue()
        }
    }
    jr.endObject()
    return map
}

internal fun JSONObject.str(vararg keys: String): String? {
    for (k in keys) {
        when (val v = opt(k)) {
            is String -> if (v.isNotBlank() && v != "null") return v.trim()
            is Number -> return v.toString()
        }
    }
    return null
}

internal fun JSONObject.firstImage(key: String): String? {
    val raw = when (val v = opt(key)) {
        is JSONArray -> if (v.length() > 0) v.optString(0) else null
        is String -> v
        else -> null
    }
    return raw?.trim()?.takeIf { it.startsWith("http") }
}

internal fun String?.asImage(): String? = this?.trim()?.takeIf { it.startsWith("http") }

internal fun String?.toLongSafe(): Long = this?.trim()?.toLongOrNull() ?: 0L

private val YEAR_IN_TITLE = Regex("""\((19|20)\d{2}\)""")

internal fun yearFromTitle(title: String): String? =
    YEAR_IN_TITLE.find(title)?.value?.trim('(', ')')
