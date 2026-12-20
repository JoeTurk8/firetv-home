package com.joe.tvhome.ui

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.joe.tvhome.AdbSetup
import com.joe.tvhome.Apps
import com.joe.tvhome.BROWSER_AUTO
import com.joe.tvhome.BuildConfig
import com.joe.tvhome.Builtin
import com.joe.tvhome.Config
import com.joe.tvhome.EditorServer
import com.joe.tvhome.HomeButtonService
import com.joe.tvhome.Launcher
import com.joe.tvhome.Layout
import com.joe.tvhome.Store
import com.joe.tvhome.Tile
import com.joe.tvhome.TileType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface Pending {
    data class Text(val title: String, val initial: String, val onDone: (String) -> Unit) : Pending
    data class Choice(val title: String, val options: List<Pair<String, () -> Unit>>) : Pending
}

@Composable
fun SettingsScreen(config: Config, tick: Int, openPage: (String) -> Unit) {
    val ctx = LocalContext.current
    val accent = config.accentColor
    val scope = rememberCoroutineScope()
    val firstFocus = remember { FocusRequester() }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var setupStatus by remember { mutableStateOf<String?>(null) }
    var learningShown by remember { mutableStateOf(false) }
    val serviceOn = remember(tick, setupStatus) { HomeButtonService.isEnabled(ctx) }
    val usageOn = remember(tick, setupStatus) { Apps.hasUsageAccess(ctx) }
    val pin by Store.pinState.collectAsState()
    val address = remember(tick) { EditorServer.address() }

    fun set(t: (Config) -> Config) = Store.update(t)
    fun onOff(b: Boolean) = if (b) "On" else "Off"

    val entries = mutableListOf<Triple<String, String, () -> Unit>>()
    fun section(title: String) = entries.add(Triple("#$title", "", {}))
    fun add(title: String, value: String = "", action: () -> Unit) = entries.add(Triple(title, value, action))

    section("Edit from your computer or phone")
    add("Editor address", address ?: "Not connected to Wi-Fi") {}
    add("Editor PIN", pin) {
        pending = Pending.Choice("Editor PIN", listOf(
            "Make a new random PIN" to { Store.newPin() },
            "Choose my own PIN" to {
                pending = Pending.Text("New PIN (4 to 8 digits)", "") { p ->
                    if (Regex("\\d{4,8}").matches(p)) Store.setPin(p) else Launcher.toast(ctx, "Use 4 to 8 digits")
                }
            },
            "Cancel" to {},
        ))
    }
    add("Show the editor address on the home screen", onOff(config.showEditorHint)) { set { it.copy(showEditorHint = !it.showEditorHint) } }

    section("Top bar")
    add("Title", if (config.greeting) "Greeting" else config.title) {
        pending = Pending.Choice("Title", listOf(
            "Type a title" to { pending = Pending.Text("Title", config.title) { t -> set { it.copy(title = t, greeting = false) } } },
            "Use a greeting (Good evening…)" to { set { it.copy(greeting = true) } },
            "Cancel" to {},
        ))
    }
    add("Clock", if (!config.showClock) "Off" else if (config.clock24) "24 hour" else "12 hour") {
        set {
            when {
                !it.showClock -> it.copy(showClock = true, clock24 = false)
                !it.clock24 -> it.copy(clock24 = true)
                else -> it.copy(showClock = false)
            }
        }
    }
    add("Date under the clock", onOff(config.showDate)) { set { it.copy(showDate = !it.showDate) } }

    section("Scores and weather")
    add("Live scores", onOff(config.showScores)) { set { it.copy(showScores = !it.showScores) } }
    add("Leagues", config.scoreLeagues.joinToString(" + ") { com.joe.tvhome.Leagues.label(it) }.ifBlank { "None" }) {
        set { it.copy(scoreLeagues = cycle(listOf(listOf("nfl", "nhl"), listOf("nfl"), listOf("nhl")), it.scoreLeagues)) }
    }
    add("Show scores", when (config.scoresWhen) { "today" -> "All of today's games"; "always" -> "Always"; else -> "Only while games are on" }) {
        set { it.copy(scoresWhen = cycle(listOf("live", "today", "always"), it.scoresWhen)) }
    }
    add("Scores look", if (config.scoresPosition == "corner") "Small card by the clock" else "Scrolling strip") {
        set { it.copy(scoresPosition = if (it.scoresPosition == "corner") "top" else "corner") }
    }
    add("Favourite teams", config.favTeams.joinToString(", ") { it.substringAfter(':') }.ifBlank { "Pick them in the editor" }) {}
    add("Open the scores page") { openPage(Builtin.SCORES) }
    add("Weather", onOff(config.showWeather)) { set { it.copy(showWeather = !it.showWeather) } }
    add("Weather place", config.weatherPlace.ifBlank { "Not set" }) {
        pending = Pending.Text("City or ZIP code", config.weatherPlace) { p -> set { it.copy(weatherPlace = p.trim(), showWeather = true) } }
    }
    add("Temperature", "°${config.weatherUnits}") { set { it.copy(weatherUnits = if (it.weatherUnits == "C") "F" else "C") } }

    section("Look")
    add("Accent colour", ACCENTS.firstOrNull { it.second.equals(config.accent, true) }?.first ?: config.accent) {
        val next = cycle(ACCENTS.map { it.second }, ACCENTS.firstOrNull { it.second.equals(config.accent, true) }?.second ?: "")
        set { it.copy(accent = next) }
    }
    add("Background colour", BACKGROUNDS.firstOrNull { it.second.equals(config.background, true) }?.first ?: config.background) {
        val next = cycle(BACKGROUNDS.map { it.second }, BACKGROUNDS.firstOrNull { it.second.equals(config.background, true) }?.second ?: "")
        set { it.copy(background = next) }
    }
    if (config.backgroundImage.isNotBlank()) {
        add("Background picture", "Remove") { set { it.copy(backgroundImage = "") } }
        add("Darken the picture", "${config.dim}%") { set { it.copy(dim = cycle(listOf(0, 25, 50, 75), it.dim)) } }
    }
    add("Tile size", sizeName(config.tileSize)) { set { it.copy(tileSize = cycle(listOf("S", "M", "L", "XL"), it.tileSize)) } }
    add("Extra tile size", sizeName(config.extraTileSize)) { set { it.copy(extraTileSize = cycle(listOf("S", "M", "L", "XL"), it.extraTileSize)) } }
    add("Tile corners", when (config.corner) { 0 -> "Square"; in 1..9 -> "Slightly rounded"; in 10..15 -> "Rounded"; else -> "Very rounded" }) {
        set { it.copy(corner = cycle(listOf(0, 6, 12, 22), it.corner)) }
    }
    add("App names", when (config.labels) { "always" -> "Always"; "never" -> "Never"; else -> "Only on the selected tile" }) {
        set { it.copy(labels = cycle(listOf("focused", "always", "never"), it.labels)) }
    }
    add("Font", when (config.font) { "serif" -> "Serif"; "mono" -> "Monospace"; "cursive" -> "Handwriting"; else -> "Standard" }) {
        set { it.copy(font = cycle(listOf("sans", "serif", "mono", "cursive"), it.font)) }
    }
    add("Extra and Settings buttons on home", onOff(config.showShortcuts)) { set { it.copy(showShortcuts = !it.showShortcuts) } }

    section("Home screen")
    add("Add a web link", "Opens in the Internet app") {
        pending = Pending.Text("Web address", "https://") { url ->
            pending = Pending.Text("Name for the tile", "") { name ->
                Layout.addTile(null, Tile(label = name.ifBlank { "Link" }, type = TileType.URL, url = url,
                    browserPkg = BROWSER_AUTO, color = config.accent))
            }
        }
    }
    add("Add an app", "Open Extra, then hold OK on the app") { openPage(Builtin.EXTRA) }
    add("Add a row") { pending = Pending.Text("Row name", "") { n -> Layout.addRow(n.ifBlank { "New row" }) } }
    if (config.rows.size > 1) {
        add("Delete a row") {
            pending = Pending.Choice("Delete which row? Its tiles go too.", config.rows.map { r ->
                "${r.name.ifBlank { "Untitled" }} (${r.tiles.size} tiles)" to { set { c -> c.copy(rows = c.rows.filter { it.id != r.id }) } }
            } + ("Cancel" to {}))
        }
    }
    add("Extra sort order", if (config.extraSort == "used") "Most used first" else "A to Z") {
        set { it.copy(extraSort = if (it.extraSort == "used") "az" else "used") }
    }
    if (config.hiddenApps.isNotEmpty()) {
        add("Hidden apps", "${config.hiddenApps.size} hidden. Show them again") { set { it.copy(hiddenApps = emptyList()) } }
    }

    section("Home button")
    add("Home button opens TV App", onOff(config.homeRedirect)) { set { it.copy(homeRedirect = !it.homeRedirect) } }
    add("Home button service", if (serviceOn) "Running" else "Not set up yet") {}
    add("Set up the Home button on this TV", setupStatus ?: if (serviceOn) "Done" else "No computer needed") {
        setupStatus = "Starting…"
        scope.launch {
            val r = AdbSetup.run(ctx) { s -> setupStatus = s }
            setupStatus = r.fold({ it }, { e -> e.message ?: "Setup failed" })
        }
    }
    add("Open Fire TV accessibility settings") {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    add("Most-used sorting", if (usageOn) "Uses the TV's usage data" else "Counts what you open from TV App") {}

    section("Remote buttons")
    add("Learn a button", if (serviceOn) "Press, then choose what it does" else "Set up the Home button first") {
        if (!serviceOn) { Launcher.toast(ctx, "Set up the Home button service first"); return@add }
        Store.learned.value = null
        Store.learning.value = true
        learningShown = true
    }
    config.buttons.forEach { (code, action) ->
        add(HomeButtonService.keyName(code.toIntOrNull() ?: 0), describeAction(config, action)) {
            pending = Pending.Choice("Button ${HomeButtonService.keyName(code.toIntOrNull() ?: 0)}", listOf(
                "Remove this shortcut" to { set { it.copy(buttons = it.buttons - code) } },
                "Cancel" to {},
            ))
        }
    }

    section("Other")
    add("Amazon home screen", "Open it once") { Launcher.openBuiltin(ctx, Builtin.AMAZON_HOME) }
    add("Fire TV settings") { Launcher.openBuiltin(ctx, Builtin.FIRE_SETTINGS) }
    add("Reset the layout", "Back to the starter screen") {
        pending = Pending.Choice("Reset the whole layout?", listOf(
            "Yes, reset it" to { Store.resetLayout() },
            "Cancel" to {},
        ))
    }
    add("Version", BuildConfig.VERSION_NAME) {}

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Settings", color = config.textCol, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Pill("Home", accent) { openPage(Builtin.HOME) }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(contentPadding = PaddingValues(vertical = 8.dp), modifier = Modifier.fillMaxWidth()) {
            var firstAssigned = false
            entries.forEach { (title, value, action) ->
                if (title.startsWith("#")) {
                    item {
                        Text(title.removePrefix("#"), color = accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
                    }
                } else {
                    val fr = if (!firstAssigned) firstFocus else null
                    firstAssigned = true
                    item {
                        FocusBox(
                            Modifier.fillMaxWidth(0.75f).padding(vertical = 3.dp),
                            accent = accent, grow = 1.01f, corner = 10.dp, focusRequester = fr, onClick = action,
                        ) { f ->
                            Row(
                                Modifier.fillMaxWidth().background(if (f) Color(0x33FFFFFF) else Color(0x14FFFFFF))
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(title, color = Color.White, fontSize = 18.sp, modifier = Modifier.weight(1f))
                                if (value.isNotBlank()) Text(value, color = Color(0xFFB6BDC8), fontSize = 16.sp)
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(150); runCatching { firstFocus.requestFocus() } }

    when (val p = pending) {
        is Pending.Text -> TextDialog(p.title, p.initial, accent, onDone = p.onDone) { if (pending === p) pending = null }
        is Pending.Choice -> ChoiceDialog(p.title, accent, p.options) { if (pending === p) pending = null }
        null -> {}
    }

    if (learningShown) LearnDialog(config, accent) { learningShown = false }
}

/** Waits for a remote button, then asks what it should do. */
@Composable
private fun LearnDialog(config: Config, accent: Color, onClose: () -> Unit) {
    val learned by Store.learned.collectAsState()
    val code = learned
    if (code == null) {
        Dialog(onDismissRequest = { Store.learning.value = false; onClose() }) {
            Box(Modifier.width(460.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF111827)).padding(28.dp)) {
                Column {
                    Text("Press a button on your remote", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("☰ Menu and the playback buttons usually work. Arrows, OK, Back and Home can't be used. Press Back to cancel.",
                        color = Color(0xFFB6BDC8), fontSize = 16.sp)
                    Spacer(Modifier.size(4.dp))
                }
            }
        }
    } else {
        val options = actionChoices(config).map { (label, action) ->
            label to { Store.update { it.copy(buttons = it.buttons + (code.first.toString() to action)) } }
        } + ("Cancel" to {})
        ChoiceDialog("${code.second}: what should it open?", accent, options) {
            Store.learned.value = null
            onClose()
        }
    }
}

fun actionChoices(config: Config): List<Pair<String, String>> =
    Builtin.all.map { (id, label) -> label to "builtin:$id" } +
        config.allTiles().map { t -> "Tile: ${t.label.ifBlank { "Untitled" }}" to "tile:${t.id}" }

fun describeAction(config: Config, action: String): String {
    val (kind, value) = action.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
    return when (kind) {
        "builtin" -> Builtin.label(value)
        "tile" -> config.allTiles().firstOrNull { it.id == value }?.label?.let { "Tile: $it" } ?: "A deleted tile"
        "app" -> value
        else -> action
    }
}

private fun sizeName(s: String) = when (s) { "S" -> "Small"; "L" -> "Large"; "XL" -> "Extra large"; else -> "Medium" }
