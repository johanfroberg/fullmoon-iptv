package se.soffan.tv.data

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Sparar kanal-, film- och serielistan på TV:n (komprimerad), så att appen kan
 * visa startsidan direkt vid nästa start och uppdatera i bakgrunden.
 */
object CatalogCache {
    private const val VERSION = 2

    private fun file(context: Context) = File(context.filesDir, "catalog.json.gz")

    /** Cachen gäller bara för samma källa och samma filter. */
    private fun keyFor(cfg: Config): String = listOf(
        VERSION, cfg.type, cfg.server.trim(), cfg.user.trim(), cfg.m3uUrl.trim(),
        cfg.categoryFilter, cfg.hideAdult, cfg.languages,
    ).joinToString("|")

    suspend fun read(context: Context, cfg: Config): Catalog? = withContext(Dispatchers.IO) {
        val f = file(context)
        if (!f.exists()) return@withContext null
        try {
            JsonReader(InputStreamReader(GZIPInputStream(f.inputStream().buffered()), Charsets.UTF_8)).use { r ->
                var key: String? = null
                var live: Section? = null
                var movies: Section? = null
                var series: Section? = null
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "key" -> key = r.nextString()
                        "live" -> live = readSection(r, Kind.LIVE)
                        "movies" -> movies = readSection(r, Kind.MOVIE)
                        "series" -> series = readSection(r, Kind.SERIES)
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                if (key != keyFor(cfg) || live == null || movies == null || series == null) null
                else Catalog(live, movies, series)
            }
        } catch (e: Exception) {
            f.delete()
            null
        } catch (e: OutOfMemoryError) {
            f.delete()
            null
        }
    }

    suspend fun write(context: Context, cfg: Config, catalog: Catalog) = withContext(Dispatchers.IO) {
        val f = file(context)
        val tmp = File(f.parentFile, f.name + ".tmp")
        try {
            JsonWriter(OutputStreamWriter(GZIPOutputStream(tmp.outputStream().buffered()), Charsets.UTF_8)).use { w ->
                w.beginObject()
                w.name("key").value(keyFor(cfg))
                w.name("live"); writeSection(w, catalog.live)
                w.name("movies"); writeSection(w, catalog.movies)
                w.name("series"); writeSection(w, catalog.series)
                w.endObject()
            }
            tmp.renameTo(f)
        } catch (e: Exception) {
            tmp.delete()
        }
    }

    fun clear(context: Context) {
        file(context).delete()
    }

    // ---------- format ----------

    private fun writeSection(w: JsonWriter, s: Section) {
        w.beginObject()
        w.name("categories").beginArray()
        for (c in s.categories) w.beginArray().value(c.id).value(c.name).endArray()
        w.endArray()
        w.name("items").beginArray()
        for (i in s.items) {
            // Kompakt: fasta positioner i en array.
            w.beginArray()
            w.value(i.id).value(i.title).value(i.poster).value(i.backdrop).value(i.categoryId)
            w.value(i.rating).value(i.added).value(i.year).value(i.plot).value(i.url).value(i.tmdbId)
            w.value(i.archiveDays.toLong())
            w.endArray()
        }
        w.endArray()
        w.endObject()
    }

    private fun readSection(r: JsonReader, kind: Kind): Section {
        val cats = ArrayList<Category>()
        val items = ArrayList<Item>()
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "categories" -> {
                    r.beginArray()
                    while (r.hasNext()) {
                        r.beginArray()
                        val id = r.nextString()
                        val name = r.nextString()
                        r.endArray()
                        cats += Category(id, name)
                    }
                    r.endArray()
                }
                "items" -> {
                    r.beginArray()
                    while (r.hasNext()) {
                        r.beginArray()
                        items += Item(
                            kind = kind,
                            id = r.str()!!,
                            title = r.str().orEmpty(),
                            poster = r.str(),
                            backdrop = r.str(),
                            categoryId = r.str().orEmpty(),
                            rating = r.nextDouble(),
                            added = r.nextLong(),
                            year = r.str(),
                            plot = r.str(),
                            url = r.str(),
                            tmdbId = r.str(),
                            archiveDays = r.nextInt(),
                        )
                        r.endArray()
                    }
                    r.endArray()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return Section(kind, cats, items)
    }

    private fun JsonReader.str(): String? =
        if (peek() == JsonToken.NULL) { nextNull(); null } else nextString()
}
