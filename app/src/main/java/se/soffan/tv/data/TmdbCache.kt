package se.soffan.tv.data

import java.io.File
import java.security.MessageDigest

/**
 * Sparar svar från TMDB på disk i 12 timmar. Topplistor, kategorier och tjänster
 * visas då direkt nästa gång appen startas, i stället för att hämtas på nytt.
 */
object TmdbCache {
    private const val TTL = 12 * 3600_000L
    @Volatile var dir: File? = null

    private fun file(url: String): File? {
        val d = dir ?: return null
        val hash = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(d, hash)
    }

    fun get(url: String): String? {
        val f = file(url) ?: return null
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > TTL) return null
        return runCatching { f.readText() }.getOrNull()
    }

    fun put(url: String, body: String) {
        val f = file(url) ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(body)
            tmp.renameTo(f)
        }
    }

    /** Tar bort svar äldre än 12 timmar (annars växer mappen lite varje dag). */
    fun prune() {
        val now = System.currentTimeMillis()
        dir?.listFiles()?.forEach { if (now - it.lastModified() > TTL) it.delete() }
    }

    fun clear() {
        dir?.listFiles()?.forEach { it.delete() }
    }
}
