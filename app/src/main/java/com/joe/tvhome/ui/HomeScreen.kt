package com.joe.tvhome.ui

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joe.tvhome.Apps
import com.joe.tvhome.Builtin
import com.joe.tvhome.Config
import com.joe.tvhome.EditorServer
import com.joe.tvhome.Launcher
import com.joe.tvhome.Layout
import com.joe.tvhome.Row as LayoutRow
import com.joe.tvhome.Store
import com.joe.tvhome.Tile
import com.joe.tvhome.TileType
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(config: Config, tick: Int, openPage: (String) -> Unit) {
    val ctx = LocalContext.current
    val firstFocus = remember { FocusRequester() }
    var menu by remember { mutableStateOf<Pair<LayoutRow, Tile>?>(null) }
    val accent = config.accentColor

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp)) {
        val allGames by com.joe.tvhome.Scores.games.collectAsState()
        val games = if (config.showScores) com.joe.tvhome.Scores.visible(config, allGames) else emptyList()
        TopBar(config, if (config.scoresPosition == "corner") games else emptyList(), openPage)
        if (config.scoresPosition != "corner" && games.isNotEmpty()) ScoresStrip(config, games, openPage)
        Spacer(Modifier.height(24.dp))

        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (config.rows.all { it.tiles.isEmpty() }) {
                Text(
                    "Nothing here yet. Open Extra and hold OK on an app to add it, or use the editor on your computer.",
                    color = config.textCol, fontSize = 20.sp, modifier = Modifier.padding(vertical = 24.dp),
                )
            }
            var focusAssigned = false
            config.rows.forEach { row ->
                if (row.tiles.isEmpty()) return@forEach
                val (w, h) = tileDims(row.tileSize.ifBlank { config.tileSize })
                if (row.showName && row.name.isNotBlank()) {
                    Text(row.name, color = config.textCol, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
                }
                val takeFocus = !focusAssigned
                focusAssigned = true
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    itemsIndexed(row.tiles, key = { _, t -> t.id }) { i, tile ->
                        val pkg = remember(tile.pkgs, tick) {
                            if (tile.type == TileType.APP) Apps.firstInstalled(ctx, tile.pkgs) else null
                        }
                        val missing = tile.type == TileType.APP && pkg == null
                        var focused by remember { mutableStateOf(false) }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(w)) {
                            FocusBox(
                                Modifier.size(w, h).alpha(if (missing) 0.4f else 1f),
                                accent = accent, corner = config.corner.dp,
                                focusRequester = if (takeFocus && i == 0) firstFocus else null,
                                onFocus = { focused = it },
                                onClick = { Launcher.launchTile(ctx, tile) },
                                onMenu = { menu = row to tile },
                            ) { TileFace(tile, pkg, config.corner.dp) }
                            if (config.labels != "never") {
                                val show = config.labels == "always" || focused
                                Text(
                                    tile.label.ifBlank { pkg?.let { Apps.label(ctx, it) } ?: "" },
                                    color = config.textCol, fontSize = 16.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 10.dp).alpha(if (show) 1f else 0f),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            if (config.showShortcuts) {
                Row(Modifier.padding(start = 12.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val pillFocus = if (config.rows.all { it.tiles.isEmpty() }) firstFocus else null
                    Pill("Extra", accent, focusRequester = pillFocus) { openPage(Builtin.EXTRA) }
                    Pill("Settings", accent) { openPage(Builtin.SETTINGS) }
                }
            }
        }

        if (config.showEditorHint) EditorHint(config, tick)
    }

    LaunchedEffect(Unit) { delay(150); runCatching { firstFocus.requestFocus() } }

    menu?.let { (row, tile) ->
        val options = mutableListOf<Pair<String, () -> Unit>>(
            "Move left" to { Layout.moveTile(row.id, tile.id, -1) },
            "Move right" to { Layout.moveTile(row.id, tile.id, 1) },
        )
        config.rows.filter { it.id != row.id }.forEach { other ->
            options += "Move to \"${other.name.ifBlank { "Untitled row" }}\"" to { Layout.moveTileToRow(row.id, tile.id, other.id) }
        }
        options += "Remove from home screen" to { Layout.removeTile(row.id, tile.id) }
        options += "TV App settings" to { openPage(Builtin.SETTINGS) }
        options += "Cancel" to {}
        ChoiceDialog(tile.label.ifBlank { "Tile" }, accent, options) { menu = null }
    }
}

@Composable
private fun TopBar(config: Config, cornerGames: List<com.joe.tvhome.Game>, openPage: (String) -> Unit) {
    val weather by com.joe.tvhome.Weather.now.collectAsState()
    val now by produceState(System.currentTimeMillis()) {
        while (true) { value = System.currentTimeMillis(); delay(1000) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val title = if (config.greeting) greeting(now) else config.title
        Text(title, color = config.textCol, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (cornerGames.isNotEmpty()) ScoresCorner(config, cornerGames, openPage)
        val w = weather
        if (config.showWeather && w != null) {
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 28.dp)) {
                Text("${w.icon}  ${w.temp}°", color = config.textCol, fontSize = 30.sp, fontWeight = FontWeight.Medium)
                Text("${w.text} · H ${w.high}° L ${w.low}°", color = config.textCol.copy(alpha = 0.7f), fontSize = 16.sp)
            }
        }
        if (config.showClock) {
            Column(horizontalAlignment = Alignment.End) {
                val time = SimpleDateFormat(if (config.clock24) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date(now))
                Text(time, color = config.textCol, fontSize = 30.sp, fontWeight = FontWeight.Medium)
                if (config.showDate) {
                    Text(SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(Date(now)),
                        color = config.textCol.copy(alpha = 0.7f), fontSize = 16.sp)
                }
            }
        }
    }
}

private fun greeting(now: Long): String {
    val h = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
    return when { h < 12 -> "Good morning"; h < 17 -> "Good afternoon"; else -> "Good evening" }
}

@Composable
private fun EditorHint(config: Config, tick: Int) {
    val address = remember(tick) { EditorServer.address() }
    val pin by Store.pinState.collectAsState()
    Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            if (address != null) "Customize from your computer or phone: $address   ·   PIN $pin"
            else "Connect the TV to Wi-Fi to customize it from your computer.",
            color = config.textCol.copy(alpha = 0.55f), fontSize = 15.sp,
        )
    }
}
