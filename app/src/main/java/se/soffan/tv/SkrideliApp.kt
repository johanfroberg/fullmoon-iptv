package se.soffan.tv

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import se.soffan.tv.data.Http

/**
 * Gemensam bildladdare för hela appen:
 * - affischer sparas på disk (högst 2 % av lagringen, 30–120 MB) så de inte laddas ner igen,
 * - serverns "spara inte"-rubriker ignoreras (IPTV-servrar skickar ofta sådana),
 * - bilder lagras i 16-bitarsformat när det går, vilket halverar minnet på TV:n.
 */
class SkrideliApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        se.soffan.tv.data.CrashReport.install(this)
        se.soffan.tv.data.TmdbCache.dir = cacheDir.resolve("tmdb")
        // Städa bort gamla TMDB-svar i bakgrunden
        Thread { se.soffan.tv.data.TmdbCache.prune() }.start()
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { Http.client }
        .memoryCache {
            MemoryCache.Builder(this).maxSizePercent(0.25).build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("images"))
                // TV-apparater har ofta lite lagring – håll bildcachen liten
                .maxSizePercent(0.02)
                .minimumMaxSizeBytes(30L * 1024 * 1024)
                .maximumMaxSizeBytes(120L * 1024 * 1024)
                .build()
        }
        .respectCacheHeaders(false)
        .allowRgb565(true)
        .crossfade(false)
        .build()
}
