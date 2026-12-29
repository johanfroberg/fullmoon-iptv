package se.soffan.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import se.soffan.tv.AppViewModel
import se.soffan.tv.Nav
import se.soffan.tv.data.MatchHit
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Letar upp lagets match och startar den direkt om den pågår på exakt en kanal. */
@Composable
fun MatchScreen(vm: AppViewModel, team: String, nav: Nav) {
    var status by remember { mutableStateOf("Letar efter $team-matchen…") }
    var hits by remember { mutableStateOf<List<MatchHit>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    var updatedAt by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(team, attempt) {
        // Första gången idag: sök. Annars visa dagens sparade resultat direkt (ladda om med knappen).
        val cached = if (attempt == 0) vm.cachedMatches(team) else null
        val result = if (cached != null) {
            updatedAt = cached.first
            cached.second
        } else {
            hits = null
            vm.findMatches(team) { status = it }.also { updatedAt = System.currentTimeMillis() }
        }
        hits = result
        val liveNow = result.filter { it.liveNow }
        if (liveNow.size == 1) {
            // Bara en match pågår – starta den direkt.
            val ch = liveNow.first().channel
            vm.addRecentLive(ch.key)
            nav.replacePlayer(vm.liveRequest(ch, result.map { it.channel }))
        }
    }

    val list = hits
    if (list == null) {
        LoadingScreen(status)
        return
    }

    val firstFr = remember { FocusRequester() }
    LaunchedEffect(list) {
        delay(60)
        runCatching { firstFr.requestFocus() }
    }

    Column(Modifier.fillMaxSize().background(Color.Black).padding(48.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🏒  $team", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            updatedAt?.let {
                Text(
                    "   Uppdaterad ${clock(it)} · ↻ Ladda om längst ner",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDim,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val upcoming = list.filter { !it.replay }
        val replays = list.filter { it.replay }
        val archiveNote = if (!vm.archiveSupported) {
            "Din leverantör har inget TV-arkiv, så tidigare matcher kan inte ses i efterhand."
        } else null
        if (list.isEmpty()) {
            Text(
                "Hittade ingen $team-match just nu, de kommande 24 timmarna eller i arkivet.\n" +
                    "Leverantörens TV-tablå kan sakna matchen – prova igen närmare matchstart.",
                style = MaterialTheme.typography.bodyLarge,
                color = TextSoft,
            )
            archiveNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = TextDim, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(24.dp))
            PrimaryButton("↻  Ladda om", onClick = { attempt++ }, modifier = Modifier.focusRequester(firstFr))
        } else {
            Text(
                when {
                    upcoming.any { it.liveNow } -> "Välj kanal"
                    upcoming.isNotEmpty() -> "Ingen match pågår just nu – kommande sändningar:"
                    else -> "Ingen match just nu – men de här kan du se i efterhand:"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = TextDim,
            )
            LazyColumn(
                contentPadding = PaddingValues(vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(upcoming + replays, key = { i, h -> "$i|${h.channel.key}|${h.start}|${h.replay}" }) { i, hit ->
                  Column {
                    if (hit.replay && i == upcoming.size) {
                        Text(
                            "⏪  Se i efterhand",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = if (i > 0) 16.dp else 0.dp, bottom = 10.dp),
                        )
                    }
                    HitRow(
                        hit = hit,
                        modifier = if (i == 0) Modifier.focusRequester(firstFr) else Modifier,
                        onClick = {
                            if (hit.replay) {
                                val start = hit.start
                                val end = hit.end
                                if (start != null && end != null) {
                                    vm.catchupRequest(hit.channel, se.soffan.tv.data.Programme(hit.title, "", start, end))
                                        ?.let { nav.replacePlayer(it) }
                                }
                            } else {
                                vm.addRecentLive(hit.channel.key)
                                nav.replacePlayer(vm.liveRequest(hit.channel, upcoming.map { it.channel }))
                            }
                        },
                    )
                  }
                }
                if (replays.isEmpty() && archiveNote != null) {
                    item(key = "note") {
                        Text(archiveNote, style = MaterialTheme.typography.bodySmall, color = TextDim)
                    }
                }
                item(key = "again") {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton("↻  Ladda om", onClick = { attempt++ })
                    }
                }
            }
        }
    }
}

@Composable
private fun HitRow(hit: MatchHit, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(0.8f).height(84.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF1E1E24),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            RemoteImage(hit.channel.poster, hit.channel.title, Modifier.size(96.dp, 54.dp), fit = true)
            Column(Modifier.padding(start = 18.dp).weight(1f)) {
                Text(
                    when {
                        hit.liveNow -> "🔴  PÅGÅR NU  ·  ${hit.channel.title}"
                        hit.replay -> "⏪  ${when_(hit.start)}  ·  ${hit.channel.title}  ·  spela från början"
                        else -> "${when_(hit.start)}  ·  ${hit.channel.title}"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!hit.viaName) {
                    Text(
                        hit.title + (hit.start?.let { "   (${clock(it)}–${hit.end?.let(::clock).orEmpty()})" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun clock(ms: Long): String = SimpleDateFormat("HH:mm", Locale("sv")).format(Date(ms))

/** "Idag 19:00", "Imorgon 15:15" eller "lör 19:00". */
private fun when_(ms: Long?): String {
    if (ms == null) return ""
    val then = Calendar.getInstance().apply { timeInMillis = ms }
    val today = Calendar.getInstance()
    val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    val day = when {
        same(then, today) -> if (then.get(Calendar.HOUR_OF_DAY) >= 17) "Ikväll" else "Idag"
        same(then, tomorrow) -> "Imorgon"
        same(then, yesterday) -> "Igår"
        else -> SimpleDateFormat("EEE", Locale("sv")).format(Date(ms))
    }
    return "$day ${clock(ms)}"
}

/** Lagloggor som finns inbyggda i appen (lägg fler bilder i res/drawable-nodpi och här). */
private fun teamLogo(team: String): Int? {
    val t = se.soffan.tv.data.MatchFinder.fold(team)
    return when {
        "timra" in t -> se.soffan.tv.R.drawable.team_timra
        "sundsvall" in t || t.trim() == "gif" -> se.soffan.tv.R.drawable.team_sundsvall
        else -> null
    }
}

/** Knapp för ett lag på startsidan. */
@Composable
fun TeamCard(team: String, width: Dp, height: Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    val logo = teamLogo(team)
    Surface(
        onClick = onClick,
        modifier = modifier.size(width, height),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), shape = shape),
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color.Transparent,
            focusedContentColor = Color.White,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    if (logo != null) {
                        Brush.linearGradient(listOf(Color(0xFF1F4E9C), Color(0xFF0B1E42)))
                    } else {
                        Brush.linearGradient(listOf(Accent, Color(0xFF7A1F0B)))
                    },
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (logo != null) {
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(logo),
                        contentDescription = team,
                        modifier = Modifier.size(height - 24.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column {
                    Text(
                        (if (logo == null) "🏒  " else "") + team,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("Titta på matchen", style = MaterialTheme.typography.bodySmall, color = Color(0xFFDDE6FF))
                }
            }
        }
    }
}
