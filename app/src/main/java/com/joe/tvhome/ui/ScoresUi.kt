package com.joe.tvhome.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joe.tvhome.Builtin
import com.joe.tvhome.Config
import com.joe.tvhome.Game
import com.joe.tvhome.Leagues
import com.joe.tvhome.Scores
import kotlinx.coroutines.delay

private fun Config.isFav(g: Game) = g.involves(favTeamsFor(g.league))

/** A thin scrolling strip of scores. OK opens the full Scores page. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScoresStrip(config: Config, games: List<Game>, openPage: (String) -> Unit) {
    val accent = config.accentColor
    val text = buildAnnotatedString {
        games.forEachIndexed { i, g ->
            if (i > 0) withStyle(SpanStyle(color = config.textCol.copy(alpha = 0.35f))) { append("     •     ") }
            withStyle(SpanStyle(color = config.textCol.copy(alpha = 0.6f), fontWeight = FontWeight.Bold)) {
                append(Leagues.label(g.league)); append("  ")
            }
            withStyle(SpanStyle(color = if (config.isFav(g)) accent else config.textCol,
                fontWeight = if (g.live) FontWeight.SemiBold else FontWeight.Normal)) { append(g.line()) }
        }
    }
    FocusBox(
        Modifier.fillMaxWidth().padding(top = 14.dp), accent = accent, corner = 10.dp, grow = 1.01f,
        onClick = { openPage(Builtin.SCORES) },
    ) { f ->
        Box(Modifier.fillMaxWidth().background(if (f) Color(0x33FFFFFF) else Color(0x14FFFFFF)).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(text, fontSize = 18.sp, maxLines = 1, modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE))
        }
    }
}

/** A small card that cycles through the games every few seconds. */
@Composable
fun ScoresCorner(config: Config, games: List<Game>, openPage: (String) -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(games.size) { while (true) { delay(5000); index++ } }
    if (games.isEmpty()) return
    val g = games[index.mod(games.size)]
    FocusBox(Modifier.padding(end = 24.dp), accent = config.accentColor, corner = 10.dp, grow = 1.03f,
        onClick = { openPage(Builtin.SCORES) }) { f ->
        Column(Modifier.background(if (f) Color(0x33FFFFFF) else Color(0x14FFFFFF)).padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text("${Leagues.label(g.league)} · ${g.detail}", color = config.textCol.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 1)
            Text(
                if (g.state == "pre") "${g.away} @ ${g.home}" else "${g.away} ${g.awayScore}  –  ${g.home} ${g.homeScore}",
                color = if (config.isFav(g)) config.accentColor else config.textCol,
                fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
        }
    }
}

/** Every game ESPN lists today, grouped by league. */
@Composable
fun ScoresScreen(config: Config, openPage: (String) -> Unit) {
    val games by Scores.games.collectAsState()
    val accent = config.accentColor
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Scores", color = config.textCol, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Pill("Home", accent, focusRequester = if (games.isEmpty()) first else null) { openPage(Builtin.HOME) }
        }
        Spacer(Modifier.height(12.dp))
        when {
            !config.showScores -> Text("Scores are switched off. Turn them on in Settings.", color = config.textCol, fontSize = 18.sp)
            games.isEmpty() -> Text(Scores.lastError?.let { "Couldn't load scores ($it)." } ?: "No games today, or still loading.",
                color = config.textCol, fontSize = 18.sp)
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(270.dp),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                var firstSet = false
                config.scoreLeagues.forEach { league ->
                    val list = games.filter { it.league == league }
                    if (list.isEmpty()) return@forEach
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(Leagues.label(league), color = accent, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                    val takeFocus = !firstSet
                    firstSet = true
                    items(list, key = { "${it.league}-${it.id}" }) { g ->
                        GameCard(config, g, if (takeFocus && g == list.first()) first else null)
                    }
                }
            }
        }
    }
    LaunchedEffect(games.isEmpty()) { delay(150); runCatching { first.requestFocus() } }
}

@Composable
private fun GameCard(config: Config, g: Game, fr: FocusRequester?) {
    val fav = config.isFav(g)
    FocusBox(Modifier.fillMaxWidth(), accent = config.accentColor, corner = 12.dp, grow = 1.03f, focusRequester = fr, onClick = {}) { f ->
        Column(Modifier.fillMaxWidth().background(if (f) Color(0x33FFFFFF) else Color(0x1AFFFFFF)).padding(14.dp)) {
            Text(if (g.live) "● ${g.detail}" else g.detail, fontSize = 14.sp,
                color = if (g.live) Color(0xFFEF4444) else config.textCol.copy(alpha = 0.6f))
            Spacer(Modifier.height(6.dp))
            TeamLine(config, g.away, if (g.state == "pre") "" else g.awayScore, fav && config.favTeamsFor(g.league).any { it.equals(g.away, true) })
            TeamLine(config, g.home, if (g.state == "pre") "" else g.homeScore, fav && config.favTeamsFor(g.league).any { it.equals(g.home, true) })
        }
    }
}

@Composable
private fun TeamLine(config: Config, team: String, score: String, highlight: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(team, color = if (highlight) config.accentColor else config.textCol, fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(score, color = config.textCol, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.width(1.dp))
}
