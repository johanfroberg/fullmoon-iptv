package se.soffan.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.viewmodel.compose.viewModel
import se.soffan.tv.data.Config
import se.soffan.tv.data.HistoryEntry
import se.soffan.tv.data.Item
import se.soffan.tv.data.Kind
import se.soffan.tv.data.PlayRequest
import se.soffan.tv.ui.DetailScreen
import se.soffan.tv.ui.ErrorScreen
import se.soffan.tv.ui.GridScreen
import se.soffan.tv.ui.HomeScreen
import se.soffan.tv.ui.LoadingScreen
import se.soffan.tv.ui.MatchScreen
import se.soffan.tv.ui.PlayerScreen
import se.soffan.tv.ui.SetupScreen
import se.soffan.tv.ui.SoffanTheme
import se.soffan.tv.ui.TrailerScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SoffanTheme { SoffanApp() }
        }
    }
}

sealed interface Screen {
    data object Home : Screen
    data class Detail(val item: Item) : Screen
    data class Player(val request: PlayRequest) : Screen
    data class Grid(val title: String, val items: List<Item>) : Screen
    data object Settings : Screen
    data class Match(val team: String) : Screen
    data class Trailer(val youtubeId: String, val title: String) : Screen
}

/** Enkel navigering med en stack av skärmar. */
class Nav(private val stack: SnapshotStateList<Screen>, private val vm: AppViewModel) {
    fun push(screen: Screen) {
        if (stack.lastOrNull() == Screen.Home) vm.pendingFocus = vm.lastHomeFocus
        stack.add(screen)
    }

    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun reset() {
        stack.clear()
        stack.add(Screen.Home)
    }

    /** Kanal → spela direkt. Film/serie → detaljsida. */
    fun open(item: Item, siblings: List<Item> = emptyList()) {
        if (item.kind == Kind.LIVE) {
            vm.addRecentLive(item.key)
            push(Screen.Player(vm.liveRequest(item, siblings.filter { it.kind == Kind.LIVE })))
        } else {
            push(Screen.Detail(item))
        }
    }

    fun play(request: PlayRequest) = push(Screen.Player(request))
    fun grid(title: String, items: List<Item>) = push(Screen.Grid(title, items))
    fun settings() = push(Screen.Settings)
    fun match(team: String) = push(Screen.Match(team))
    fun trailer(youtubeId: String, title: String) = push(Screen.Trailer(youtubeId, title))

    /** Byter ut nuvarande skärm (t.ex. matchsökningen) mot spelaren, så Tillbaka går hem. */
    fun replacePlayer(request: PlayRequest) {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
        stack.add(Screen.Player(request))
    }
    fun resume(entry: HistoryEntry) = vm.resume(entry) { play(it) }
}

@Composable
fun SoffanApp(vm: AppViewModel = viewModel()) {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    val nav = remember { Nav(stack, vm) }
    val holder = rememberSaveableStateHolder()

    val onSave: (Config) -> Unit = { cfg ->
        nav.reset()
        vm.saveConfig(cfg)
    }

    // Fullmoon IPTV: startanimationen visas först (en gång per start)
    var splash by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(BuildConfig.FULLMOON) }
    if (splash) {
        se.soffan.tv.ui.FullmoonSplash(onDone = { splash = false })
        return
    }

    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
        when (val s = vm.state) {
            LoadState.Setup -> SetupScreen(initial = vm.config, onSave = onSave, onCancel = null)
            is LoadState.Loading -> LoadingScreen(s.message)
            is LoadState.Error -> ErrorScreen(s.message, onRetry = vm::load, onSettings = vm::showSetup)
            is LoadState.Ready -> {
                BackHandler(enabled = stack.size > 1) { nav.pop() }
                when (val top = stack.last()) {
                    Screen.Home -> holder.SaveableStateProvider("home") { HomeScreen(vm, s.catalog, nav) }
                    is Screen.Detail -> key(top) { DetailScreen(vm, top.item, s.catalog, nav) }
                    is Screen.Player -> key(top) { PlayerScreen(vm, top.request, onExit = nav::pop, onPlay = nav::play) }
                    is Screen.Grid -> key(top) { GridScreen(vm, top.title, top.items, nav) }
                    Screen.Settings -> SetupScreen(
                        initial = vm.config,
                        onSave = onSave,
                        onCancel = nav::pop,
                        onReloadAll = {
                            nav.reset()
                            vm.reloadAll()
                        },
                        vm = vm,
                    )
                    is Screen.Match -> key(top) { MatchScreen(vm, top.team, nav) }
                    is Screen.Trailer -> key(top) { TrailerScreen(top.youtubeId, top.title, onExit = nav::pop) }
                }
            }
        }
        // "Ny version" visas oavsett skärm – även på inställningssidan
        val upd = vm.update
        if (upd != null && !vm.updateDismissed) se.soffan.tv.ui.UpdateDialog(vm, upd)
        // Kraschade appen förra gången? Visa orsaken som QR-kod.
        val ctx = androidx.compose.ui.platform.LocalContext.current
        var crash by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(se.soffan.tv.data.CrashReport.take(ctx)) }
        crash?.let { se.soffan.tv.ui.CrashDialog(it) { crash = null } }
    }
}
