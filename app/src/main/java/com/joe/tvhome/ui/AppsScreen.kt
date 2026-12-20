package com.joe.tvhome.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.joe.tvhome.AppInfo
import com.joe.tvhome.Apps
import com.joe.tvhome.Builtin
import com.joe.tvhome.Config
import com.joe.tvhome.Launcher
import com.joe.tvhome.Layout
import com.joe.tvhome.Tile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** "Extra" (every normal app) or "System apps". */
@Composable
fun AppsScreen(config: Config, system: Boolean, tick: Int, openPage: (String) -> Unit) {
    val ctx = LocalContext.current
    val accent = config.accentColor
    val firstFocus = remember { FocusRequester() }
    var menu by remember { mutableStateOf<AppInfo?>(null) }

    val apps by produceState<List<AppInfo>?>(null, tick, system, config.extraSort, config.hiddenApps) {
        value = withContext(Dispatchers.IO) {
            val all = Apps.installed(ctx).filter { it.system == system }
                .filter { system || it.pkg !in config.hiddenApps }
            if (config.extraSort == "used") {
                val scores = Apps.usageScores(ctx)
                all.sortedWith(compareByDescending<AppInfo> {
                    (scores[it.pkg] ?: 0L) + 5L * com.joe.tvhome.Store.launchCount(it.pkg)
                }.thenBy { it.label.lowercase() })
            } else all
        }
    }

    val (w, h) = tileDims(config.extraTileSize)
    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (system) "System apps" else "Extra", color = config.textCol, fontSize = 34.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (!system) {
                Pill("System Apps", accent) { openPage(Builtin.SYSTEM) }
                Spacer(Modifier.width(14.dp))
            }
            Pill("Home", accent) { openPage(Builtin.HOME) }
        }
        Text(
            "Hold OK or press ☰ on an app to add it to your home screen" + if (!system) " or hide it." else ".",
            color = config.textCol.copy(alpha = 0.6f), fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(12.dp))

        val list = apps
        if (list == null) {
            Text("Loading…", color = config.textCol, fontSize = 18.sp)
        } else if (list.isEmpty()) {
            Text("No apps here.", color = config.textCol, fontSize = 18.sp)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(w + 22.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(list, key = { _, a -> a.pkg }) { i, app ->
                    var focused by remember { mutableStateOf(false) }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FocusBox(
                            Modifier.size(w, h), accent = accent, corner = config.corner.dp,
                            focusRequester = if (i == 0) firstFocus else null,
                            onFocus = { focused = it },
                            onClick = { Launcher.launchApp(ctx, app.pkg) },
                            onMenu = { menu = app },
                        ) { AppFace(app.pkg, app.label) }
                        Text(
                            app.label, color = config.textCol, fontSize = 15.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp)
                                .alpha(if (config.labels == "always" || focused) 1f else 0f),
                        )
                    }
                }
            }
            LaunchedEffect(Unit) { delay(150); runCatching { firstFocus.requestFocus() } }
        }
    }

    menu?.let { app ->
        val options = mutableListOf<Pair<String, () -> Unit>>()
        val rows = config.rows
        if (rows.isEmpty()) {
            options += "Add to home screen" to { Layout.addTile(null, Tile(label = app.label, pkgs = listOf(app.pkg))) }
        } else rows.forEach { r ->
            options += "Add to \"${r.name.ifBlank { "Untitled row" }}\"" to {
                Layout.addTile(r.id, Tile(label = app.label, pkgs = listOf(app.pkg)))
                Launcher.toast(ctx, "Added ${app.label}")
            }
        }
        if (!system) options += "Hide from Extra" to { Layout.hideApp(app.pkg) }
        options += "App info (update, clear data, uninstall)" to {
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.pkg}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        options += "Cancel" to {}
        ChoiceDialog(app.label, accent, options) { menu = null }
    }
}
