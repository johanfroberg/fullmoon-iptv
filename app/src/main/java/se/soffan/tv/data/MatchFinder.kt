package se.soffan.tv.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.text.Normalizer

/** En kanal där laget spelar (eller kommer att spela). */
data class MatchHit(
    val channel: Item,
    val title: String,
    val start: Long?,
    val end: Long?,
    val liveNow: Boolean,
    /** Hittad på kanalnamnet (eventkanal) i stället för i tablån. */
    val viaName: Boolean,
    /** Redan sänd – spelas från leverantörens arkiv. */
    val replay: Boolean = false,
)

/**
 * Letar upp lagets match:
 * 1. Färsk kanallista – eventkanaler heter ofta "SHL: Timrå – Luleå 19:00".
 * 2. TV-tablån (EPG) för sportkanalerna – program som nämner laget.
 */
object MatchFinder {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE

    /** Kanaler vars namn eller kategori innehåller något av detta letas igenom i tablån. */
    private val SPORT_WORDS = listOf(
        "sport", "hockey", "shl", "allsvensk", "tv4", "c more", "cmore", "viaplay", "v sport", "vsport",
        "svt", "tv6", "tv12", "tv10", "max", "eurosport", "event", "ppv", "live",
    )

    private val STRONG_WORDS = listOf("hockey", "shl", "allsvensk", "sport", "tv4", "c more", "cmore")

    fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    fun mentions(text: String, team: String): Boolean {
        val t = fold(team).trim()
        if (t.isEmpty()) return false
        val f = fold(text)
        // Korta namn (t.ex. "TIK", "HV71") måste stå som eget ord.
        return if (t.length <= 4) Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(t) + "($|[^\\p{L}\\p{N}])").containsMatchIn(f) else t in f
    }

    suspend fun find(
        source: Source,
        fallbackLive: Section,
        team: String,
        progress: (String) -> Unit,
    ): List<MatchHit> = withContext(Dispatchers.IO) {
        progress("Uppdaterar kanallistan…")
        val live: Section = try {
            source.refreshLive() ?: fallbackLive
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fallbackLive
        }
        val now = System.currentTimeMillis()

        fun text(ch: Item) = fold(ch.title + " " + live.categoryNames[ch.categoryId].orEmpty())
        val candidates = live.items
            .filter { ch -> text(ch).let { t -> SPORT_WORDS.any { it in t } } }
            // Hockey-/sportkanaler först om listan blir lång.
            .sortedByDescending { ch -> text(ch).let { t -> STRONG_WORDS.count { it in t } } }
            .take(300)
        val gate = Semaphore(8)

        // 1) Eventkanaler med lagets namn
        val nameHits = live.items
            .filter { mentions(it.title, team) }
            .map { MatchHit(it, it.title, null, null, liveNow = true, viaName = true) }

        // 2) TV-tablån för sportkanaler (pågående och kommande)
        val epgHits: List<MatchHit> = if (nameHits.isNotEmpty()) emptyList() else {
            progress("Letar i TV-tablån…")
            coroutineScope {
                candidates.map { ch ->
                    async {
                        val programmes = gate.withPermit {
                            try {
                                source.shortEpg(ch, 8)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                emptyList()
                            }
                        }
                        programmes
                            .filter { p ->
                                p.end > now && p.start < now + 24 * HOUR && mentions(p.title + " " + p.description, team)
                            }
                            .map { p ->
                                MatchHit(ch, p.title, p.start, p.end, liveNow = p.start - 20 * MINUTE <= now, viaName = false)
                            }
                    }
                }.awaitAll().flatten()
            }
        }

        // 3) Arkivet – matcher som redan sänts och kan ses i efterhand
        val archiveChannels = candidates.filter { it.archiveDays > 0 }.take(80)
        val replayHits: List<MatchHit> = if (archiveChannels.isEmpty()) emptyList() else {
            progress("Letar efter tidigare matcher…")
            coroutineScope {
                archiveChannels.map { ch ->
                    async {
                        val programmes = gate.withPermit {
                            try {
                                source.archiveEpg(ch)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                emptyList()
                            }
                        }
                        programmes
                            .filter { p -> mentions(p.title + " " + p.description, team) }
                            .map { p -> MatchHit(ch, p.title, p.start, p.end, liveNow = false, viaName = false, replay = true) }
                    }
                }.awaitAll().flatten()
            }
                // Samma match kan sändas på flera kanaler – visa den en gång.
                .sortedByDescending { it.start ?: 0L }
                .distinctBy { fold(it.title) + "|" + ((it.start ?: 0L) / HOUR) }
                .take(10)
        }

        val upcoming = (nameHits + epgHits)
            .sortedWith(compareByDescending<MatchHit> { it.liveNow }.thenBy { it.start ?: 0L })
            .distinctBy { it.channel.key }
        upcoming + replayHits
    }
}
