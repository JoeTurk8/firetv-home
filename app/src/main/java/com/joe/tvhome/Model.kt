package com.joe.tvhome

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** What a tile opens. */
object TileType {
    const val APP = "app"        // an installed app (first installed package in [Tile.pkgs])
    const val URL = "url"        // a web link or deep link, optionally in a chosen app
    const val INTENT = "intent"  // an advanced Android intent URI (intent:#Intent;...;end)
    const val BUILTIN = "builtin"
}

/** Built-in screens a tile or a remote button can open. */
object Builtin {
    const val HOME = "home"
    const val EXTRA = "extra"
    const val SYSTEM = "system"
    const val SETTINGS = "settings"
    const val AMAZON_HOME = "amazon_home"
    const val FIRE_SETTINGS = "fire_settings"
    const val EDITOR = "editor"
    const val SCORES = "scores"

    val all = listOf(
        HOME to "TV App home",
        EXTRA to "Extra (all apps)",
        SYSTEM to "System apps",
        SETTINGS to "TV App settings",
        AMAZON_HOME to "Amazon home screen",
        FIRE_SETTINGS to "Fire TV settings",
        EDITOR to "Editor address",
        SCORES to "Scores",
    )

    fun label(id: String) = all.firstOrNull { it.first == id }?.second ?: id
}

/** Special value of [Tile.browserPkg]: use Amazon's Internet (Silk) browser. */
const val BROWSER_AUTO = "auto"

data class Tile(
    val id: String = newId(),
    val label: String = "",
    val type: String = TileType.APP,
    val pkgs: List<String> = emptyList(),
    val url: String = "",
    val browserPkg: String = BROWSER_AUTO,
    val intentUri: String = "",
    val builtin: String = "",
    /** Solid colour such as "#1E3A8A". Empty means use the app's own banner. */
    val color: String = "",
    /** Name of an uploaded picture in the app's images folder. */
    val image: String = "",
    val textColor: String = "#FFFFFF",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("label", label).put("type", type)
        .put("pkgs", JSONArray(pkgs)).put("url", url).put("browserPkg", browserPkg)
        .put("intentUri", intentUri).put("builtin", builtin)
        .put("color", color).put("image", image).put("textColor", textColor)

    companion object {
        fun fromJson(o: JSONObject) = Tile(
            id = o.optString("id").ifBlank { newId() },
            label = o.optString("label"),
            type = o.optString("type", TileType.APP),
            pkgs = o.optJSONArray("pkgs").strings(),
            url = o.optString("url"),
            browserPkg = o.optString("browserPkg", BROWSER_AUTO),
            intentUri = o.optString("intentUri"),
            builtin = o.optString("builtin"),
            color = o.optString("color"),
            image = o.optString("image"),
            textColor = o.optString("textColor", "#FFFFFF").ifBlank { "#FFFFFF" },
        )
    }
}

data class Row(
    val id: String = newId(),
    val name: String = "",
    val tiles: List<Tile> = emptyList(),
    /** Per-row tile size; empty means use the global size. S, M, L or XL. */
    val tileSize: String = "",
    val showName: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("tileSize", tileSize).put("showName", showName)
        .put("tiles", JSONArray().apply { tiles.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject) = Row(
            id = o.optString("id").ifBlank { newId() },
            name = o.optString("name"),
            tileSize = o.optString("tileSize"),
            showName = o.optBoolean("showName", true),
            tiles = o.optJSONArray("tiles").objects().map { Tile.fromJson(it) },
        )
    }
}

data class Config(
    val title: String = "TV App",
    /** When true the title is replaced by "Good morning/afternoon/evening". */
    val greeting: Boolean = false,
    val accent: String = "#3B82F6",
    val background: String = "#0B0F14",
    val backgroundImage: String = "",
    /** 0..100, how much to darken a background picture. */
    val dim: Int = 50,
    val textColor: String = "#E5E7EB",
    val tileSize: String = "M",
    /** Corner roundness in dp. */
    val corner: Int = 12,
    /** focused, always or never. */
    val labels: String = "focused",
    val font: String = "sans",
    val clock24: Boolean = false,
    val showClock: Boolean = true,
    val showDate: Boolean = true,
    val showEditorHint: Boolean = true,
    val showShortcuts: Boolean = true,
    val homeRedirect: Boolean = true,
    /** used (most used first) or az. */
    val extraSort: String = "used",
    val extraTileSize: String = "M",
    val hiddenApps: List<String> = emptyList(),
    val rows: List<Row> = emptyList(),
    /** Remote key code to action, e.g. "82" -> "builtin:extra" or "tile:<id>". */
    val buttons: Map<String, String> = emptyMap(),
    // ---- Scores ----
    val showScores: Boolean = true,
    val scoreLeagues: List<String> = listOf("nfl", "nhl"),
    /** live (only while games are on), today (today's games) or always. */
    val scoresWhen: String = "live",
    /** top (scrolling strip) or corner (small card). */
    val scoresPosition: String = "top",
    /** Favourite teams as "league:ABBR", e.g. "nfl:KC". */
    val favTeams: List<String> = emptyList(),
    val scoresFavOnly: Boolean = false,
    // ---- Weather ----
    val showWeather: Boolean = true,
    /** City, ZIP code or "lat,lon". */
    val weatherPlace: String = "08610",
    /** F or C. */
    val weatherUnits: String = "F",
) {
    fun favTeamsFor(league: String) = favTeams.filter { it.startsWith("$league:") }.map { it.substringAfter(':') }

    fun allTiles() = rows.flatMap { it.tiles }

    fun toJson(): JSONObject = JSONObject()
        .put("title", title).put("greeting", greeting).put("accent", accent)
        .put("background", background).put("backgroundImage", backgroundImage).put("dim", dim)
        .put("textColor", textColor).put("tileSize", tileSize).put("corner", corner)
        .put("labels", labels).put("font", font).put("clock24", clock24)
        .put("showClock", showClock).put("showDate", showDate)
        .put("showEditorHint", showEditorHint).put("showShortcuts", showShortcuts)
        .put("homeRedirect", homeRedirect).put("extraSort", extraSort)
        .put("extraTileSize", extraTileSize)
        .put("hiddenApps", JSONArray(hiddenApps))
        .put("rows", JSONArray().apply { rows.forEach { put(it.toJson()) } })
        .put("buttons", JSONObject().apply { buttons.forEach { (k, v) -> put(k, v) } })
        .put("showScores", showScores).put("scoreLeagues", JSONArray(scoreLeagues))
        .put("scoresWhen", scoresWhen).put("scoresPosition", scoresPosition)
        .put("favTeams", JSONArray(favTeams)).put("scoresFavOnly", scoresFavOnly)
        .put("showWeather", showWeather).put("weatherPlace", weatherPlace).put("weatherUnits", weatherUnits)

    companion object {
        fun fromJson(o: JSONObject): Config {
            val d = Config()
            val buttons = mutableMapOf<String, String>()
            o.optJSONObject("buttons")?.let { b -> b.keys().forEach { k -> buttons[k] = b.optString(k) } }
            return Config(
                title = o.optString("title", d.title),
                greeting = o.optBoolean("greeting", d.greeting),
                accent = o.optString("accent", d.accent),
                background = o.optString("background", d.background),
                backgroundImage = o.optString("backgroundImage"),
                dim = o.optInt("dim", d.dim).coerceIn(0, 100),
                textColor = o.optString("textColor", d.textColor),
                tileSize = o.optString("tileSize", d.tileSize),
                corner = o.optInt("corner", d.corner).coerceIn(0, 40),
                labels = o.optString("labels", d.labels),
                font = o.optString("font", d.font),
                clock24 = o.optBoolean("clock24", d.clock24),
                showClock = o.optBoolean("showClock", d.showClock),
                showDate = o.optBoolean("showDate", d.showDate),
                showEditorHint = o.optBoolean("showEditorHint", d.showEditorHint),
                showShortcuts = o.optBoolean("showShortcuts", d.showShortcuts),
                homeRedirect = o.optBoolean("homeRedirect", d.homeRedirect),
                extraSort = o.optString("extraSort", d.extraSort),
                extraTileSize = o.optString("extraTileSize", d.extraTileSize),
                hiddenApps = o.optJSONArray("hiddenApps").strings(),
                rows = o.optJSONArray("rows").objects().map { Row.fromJson(it) },
                buttons = buttons,
                showScores = o.optBoolean("showScores", d.showScores),
                scoreLeagues = if (o.has("scoreLeagues")) o.optJSONArray("scoreLeagues").strings() else d.scoreLeagues,
                scoresWhen = o.optString("scoresWhen", d.scoresWhen),
                scoresPosition = o.optString("scoresPosition", d.scoresPosition),
                favTeams = o.optJSONArray("favTeams").strings(),
                scoresFavOnly = o.optBoolean("scoresFavOnly", d.scoresFavOnly),
                showWeather = o.optBoolean("showWeather", d.showWeather),
                weatherPlace = o.optString("weatherPlace", d.weatherPlace),
                weatherUnits = o.optString("weatherUnits", d.weatherUnits),
            )
        }

        /** The first-launch layout joe asked for. */
        fun default() = Config(
            rows = listOf(
                Row(
                    name = "Watch",
                    tiles = listOf(
                        Tile(
                            label = "NFL", type = TileType.URL,
                            url = "https://crackstreams.fi/league/nflstreams",
                            browserPkg = BROWSER_AUTO, color = "#013369",
                        ),
                        Tile(label = "Prime Video", pkgs = KnownApps.PRIME),
                        Tile(label = "Netflix", pkgs = KnownApps.NETFLIX),
                        Tile(label = "Paramount+", pkgs = KnownApps.PARAMOUNT),
                        Tile(label = "YouTube", pkgs = KnownApps.YOUTUBE),
                        Tile(label = "Apple TV", pkgs = KnownApps.APPLE_TV),
                    ),
                ),
            ),
        )
    }
}

/** Package names the popular apps use on Fire TV (first installed one wins). */
object KnownApps {
    val PRIME = listOf("com.amazon.firebat", "com.amazon.avod", "com.amazon.avod.thirdpartyclient")
    val NETFLIX = listOf("com.netflix.ninja", "com.netflix.mediaclient")
    val PARAMOUNT = listOf("com.cbs.ott", "com.cbs.app", "com.cbs.ca")
    val YOUTUBE = listOf("com.amazon.firetv.youtube", "com.google.android.youtube.tv", "com.google.android.youtube")
    val APPLE_TV = listOf("com.apple.atve.amazon.appletv", "com.apple.atve.androidtv.appletv")
    /** Amazon's "Internet" app (formerly Silk Browser). */
    val BROWSERS = listOf("com.amazon.cloud9", "com.amazon.silk", "com.amazon.experience.browser")
    const val AMAZON_LAUNCHER = "com.amazon.tv.launcher"
}

fun newId(): String = UUID.randomUUID().toString().substring(0, 8)

fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { optString(it) }.filter { it.isNotBlank() }

fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
