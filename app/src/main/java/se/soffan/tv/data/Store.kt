package se.soffan.tv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Sparar inställningar, Min lista, Fortsätt titta och senast sedda kanaler på TV:n. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("soffan", Context.MODE_PRIVATE)

    var config: Config?
        get() = prefs.getString("config", null)?.let { runCatching { Config.fromJson(JSONObject(it)) }.getOrNull() }
        set(value) = prefs.edit().putString("config", value?.toJson()?.toString()).apply()

    fun favorites(): List<String> = stringList("favorites")
    fun saveFavorites(keys: List<String>) = saveStringList("favorites", keys)

    /** Vald streamingtjänst ("netflix", "max" …) eller null = alla. */
    var service: String?
        get() = prefs.getString("service", null)
        set(value) = prefs.edit().putString("service", value).apply()

    fun recentLive(): List<String> = stringList("recentLive")
    fun saveRecentLive(keys: List<String>) = saveStringList("recentLive", keys)

    fun history(): List<HistoryEntry> = runCatching {
        val arr = JSONArray(prefs.getString("history", "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val item = itemFromJson(o.getJSONObject("item")) ?: return@mapNotNull null
            HistoryEntry(
                item = item,
                episode = o.optJSONObject("episode")?.let { episodeFromJson(it) },
                position = o.optLong("position"),
                duration = o.optLong("duration"),
                time = o.optLong("time"),
            )
        }
    }.getOrDefault(emptyList())

    fun saveHistory(entries: List<HistoryEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            val o = JSONObject()
                .put("item", itemToJson(e.item))
                .put("position", e.position)
                .put("duration", e.duration)
                .put("time", e.time)
            e.episode?.let { o.put("episode", episodeToJson(it)) }
            arr.put(o)
        }
        prefs.edit().putString("history", arr.toString()).apply()
    }

    private fun stringList(key: String): List<String> = runCatching {
        val arr = JSONArray(prefs.getString(key, "[]"))
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())

    private fun saveStringList(key: String, list: List<String>) {
        prefs.edit().putString(key, JSONArray(list).toString()).apply()
    }

    private fun JSONObject.optStr(k: String): String? = if (has(k) && !isNull(k)) optString(k) else null

    private fun itemToJson(i: Item) = JSONObject()
        .put("kind", i.kind.name).put("id", i.id).put("title", i.title)
        .put("poster", i.poster).put("backdrop", i.backdrop).put("categoryId", i.categoryId)
        .put("rating", i.rating).put("added", i.added).put("year", i.year).put("plot", i.plot).put("url", i.url)

    private fun itemFromJson(o: JSONObject): Item? = runCatching {
        Item(
            kind = Kind.valueOf(o.getString("kind")),
            id = o.getString("id"),
            title = o.optString("title"),
            poster = o.optStr("poster"),
            backdrop = o.optStr("backdrop"),
            categoryId = o.optString("categoryId"),
            rating = o.optDouble("rating", 0.0),
            added = o.optLong("added"),
            year = o.optStr("year"),
            plot = o.optStr("plot"),
            url = o.optStr("url"),
        )
    }.getOrNull()

    private fun episodeToJson(e: Episode) = JSONObject()
        .put("id", e.id).put("season", e.season).put("number", e.number).put("title", e.title)
        .put("plot", e.plot).put("image", e.image).put("url", e.url).put("durationSecs", e.durationSecs)

    private fun episodeFromJson(o: JSONObject) = Episode(
        id = o.optString("id"),
        season = o.optInt("season", 1),
        number = o.optInt("number", 1),
        title = o.optString("title"),
        plot = o.optStr("plot"),
        image = o.optStr("image"),
        url = o.optString("url"),
        durationSecs = o.optInt("durationSecs"),
    )
}
