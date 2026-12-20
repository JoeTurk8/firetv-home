package com.joe.tvhome

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One game from ESPN's public scoreboard. */
data class Game(
    val league: String,          // "nfl" or "nhl"
    val id: String,
    val away: String,            // team abbreviation, e.g. "KC"
    val home: String,
    val awayScore: String,
    val homeScore: String,
    val state: String,           // "pre", "in" or "post"
    val detail: String,          // e.g. "Q3 4:12", "Final", "Sun 1:00 PM"
    val startMillis: Long,
) {
    val live get() = state == "in"
    fun involves(teams: Collection<String>) = teams.any { it.equals(away, true) || it.equals(home, true) }
    fun line(): String = if (state == "pre") "$away @ $home · $detail" else "$away $awayScore – $home $homeScore · $detail"
}

object Leagues {
    val all = listOf(
        "nfl" to "NFL",
        "nhl" to "NHL",
    )
    fun path(league: String) = when (league) {
        "nhl" -> "hockey/nhl"
        else -> "football/nfl"
    }
    fun label(league: String) = all.firstOrNull { it.first == league }?.second ?: league.uppercase()

    val teams = mapOf(
        "nfl" to listOf("ARI", "ATL", "BAL", "BUF", "CAR", "CHI", "CIN", "CLE", "DAL", "DEN", "DET", "GB", "HOU",
            "IND", "JAX", "KC", "LV", "LAC", "LAR", "MIA", "MIN", "NE", "NO", "NYG", "NYJ", "PHI", "PIT", "SF", "SEA",
            "TB", "TEN", "WSH"),
        "nhl" to listOf("ANA", "BOS", "BUF", "CGY", "CAR", "CHI", "COL", "CBJ", "DAL", "DET", "EDM", "FLA", "LA",
            "MIN", "MTL", "NSH", "NJ", "NYI", "NYR", "OTT", "PHI", "PIT", "SJ", "SEA", "STL", "TB", "TOR", "UTAH",
            "VAN", "VGK", "WSH", "WPG"),
    )
}

/**
 * Fetches live scores from ESPN's free public scoreboard: every 30 seconds while a game is
 * on, every 5 minutes otherwise, and not at all when the scores bar is switched off.
 */
object Scores {
    private val _games = MutableStateFlow<List<Game>>(emptyList())
    val games: StateFlow<List<Game>> = _games
    @Volatile var lastError: String? = null
        private set

    private var started = false
    private val wake = MutableStateFlow(0)

    fun start() {
        if (started) return
        started = true
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            while (true) {
                val c = Store.config.value
                if (c.showScores && c.scoreLeagues.isNotEmpty()) {
                    val all = mutableListOf<Game>()
                    for (league in c.scoreLeagues) {
                        try { all += fetch(league); lastError = null }
                        catch (e: Exception) { lastError = "${Leagues.label(league)}: ${e.message}" }
                    }
                    _games.value = all.sortedWith(compareBy<Game>({ order(it.state) }, { it.startMillis }))
                } else {
                    _games.value = emptyList()
                }
                val anyLive = _games.value.any { it.live }
                val wait = if (anyLive) 30_000L else 5 * 60_000L
                // Sleep, but wake early when the settings change (e.g. scores switched on).
                val before = wake.value
                var slept = 0L
                while (slept < wait && wake.value == before) { delay(1000); slept += 1000 }
            }
        }
    }

    /** Fetch again soon (called when the scores settings change). */
    fun refresh() { wake.value++ }

    private fun order(state: String) = when (state) { "in" -> 0; "pre" -> 1; else -> 2 }

    private fun fetch(league: String): List<Game> {
        val url = URL("https://site.api.espn.com/apis/site/v2/sports/${Leagues.path(league)}/scoreboard")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            setRequestProperty("User-Agent", "TVApp/1.0")
        }
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val root = JSONObject(text)
        val events = root.optJSONArray("events") ?: return emptyList()
        val out = mutableListOf<Game>()
        for (i in 0 until events.length()) {
            val e = events.optJSONObject(i) ?: continue
            val comp = e.optJSONArray("competitions")?.optJSONObject(0) ?: continue
            val teams = comp.optJSONArray("competitors") ?: continue
            var home: JSONObject? = null; var away: JSONObject? = null
            for (k in 0 until teams.length()) {
                val t = teams.optJSONObject(k) ?: continue
                if (t.optString("homeAway") == "home") home = t else away = t
            }
            if (home == null || away == null) continue
            val type = (comp.optJSONObject("status") ?: e.optJSONObject("status"))?.optJSONObject("type")
            val state = type?.optString("state") ?: "pre"
            val detail = type?.optString("shortDetail").orEmpty().ifBlank { type?.optString("detail").orEmpty() }
            out += Game(
                league = league,
                id = e.optString("id"),
                away = away.optJSONObject("team")?.optString("abbreviation").orEmpty(),
                home = home.optJSONObject("team")?.optString("abbreviation").orEmpty(),
                awayScore = away.optString("score", "0"),
                homeScore = home.optString("score", "0"),
                state = state,
                detail = detail.replace(" - ", " "),
                startMillis = parseDate(e.optString("date")),
            )
        }
        return out
    }

    private fun parseDate(s: String): Long = try {
        // ESPN uses e.g. "2026-12-20T18:00Z"
        val fmt = java.text.SimpleDateFormat(if (s.length > 17) "yyyy-MM-dd'T'HH:mm:ss'Z'" else "yyyy-MM-dd'T'HH:mm'Z'", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
        fmt.parse(s)?.time ?: 0L
    } catch (e: Exception) { 0L }

    /** The games the bar should show right now, given the settings. */
    fun visible(c: Config, all: List<Game>): List<Game> {
        val leagues = all.filter { it.league in c.scoreLeagues }
        val shown = when (c.scoresWhen) {
            "always" -> leagues
            "today" -> leagues.filter { it.live || it.state == "post" || isToday(it.startMillis) }
            else -> leagues.filter { it.live }
        }
        return if (c.scoresFavOnly && c.favTeams.isNotEmpty()) shown.filter { g -> g.involves(c.favTeamsFor(g.league)) } else shown
    }

    private fun isToday(ms: Long): Boolean {
        if (ms == 0L) return false
        val a = java.util.Calendar.getInstance()
        val b = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        return a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
            a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
    }
}
