package com.joe.tvhome

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.lifecycle.lifecycleScope
import com.joe.tvhome.ui.AppsScreen
import com.joe.tvhome.ui.HomeScreen
import com.joe.tvhome.ui.SettingsScreen
import com.joe.tvhome.ui.fontFor
import com.joe.tvhome.ui.parseColor
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val page = mutableStateOf(Builtin.HOME)
    private val tick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        lifecycleScope.launch {
            Store.navigate.collect { p -> if (p != null) { setPage(p); Store.navigate.value = null } }
        }
        setContent {
            val config by Store.config.collectAsState()
            val current = page.value
            val t = tick.intValue
            BackHandler(enabled = true) { if (page.value != Builtin.HOME) page.value = if (page.value == Builtin.SYSTEM) Builtin.EXTRA else Builtin.HOME }
            Root(config) {
                val open = { p: String -> setPage(p) }
                when (current) {
                    Builtin.EXTRA -> AppsScreen(config, system = false, tick = t, openPage = open)
                    Builtin.SYSTEM -> AppsScreen(config, system = true, tick = t, openPage = open)
                    Builtin.SETTINGS, Builtin.EDITOR -> SettingsScreen(config, t, open)
                    Builtin.SCORES -> com.joe.tvhome.ui.ScoresScreen(config, open)
                    else -> HomeScreen(config, t, open)
                }
            }
        }
    }

    private fun setPage(p: String) {
        page.value = when (p) {
            Builtin.EXTRA, Builtin.SYSTEM, Builtin.SETTINGS, Builtin.EDITOR, Builtin.HOME, Builtin.SCORES -> p
            else -> { Launcher.openBuiltin(this, p); page.value }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val p = intent?.getStringExtra(Launcher.EXTRA_PAGE)
        // Pressing Home (or opening TV App from anywhere) lands on the main page.
        page.value = p ?: Builtin.HOME
    }

    override fun onResume() {
        super.onResume()
        EditorServer.ensureRunning(this)
        HomeButtonService.tryEnable(this)
        Apps.clearCaches()
        tick.intValue++
    }
}

@Composable
private fun Root(config: Config, content: @Composable () -> Unit) {
    val bg = parseColor(config.background, Color(0xFF0B0F14))
    val image = remember(config.backgroundImage) { Store.bitmap(config.backgroundImage) }
    Box(Modifier.fillMaxSize().background(bg)) {
        if (image != null) {
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = config.dim / 100f)))
        }
        CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = fontFor(config.font))) {
            content()
        }
    }
}
