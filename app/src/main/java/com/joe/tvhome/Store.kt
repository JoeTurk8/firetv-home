package com.joe.tvhome

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Holds the layout (one JSON file in the app's private storage, kept across updates),
 * the editor PIN, launch counts and pictures. Everything in the UI observes [config].
 */
object Store {
    private lateinit var appContext: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var configFile: File
    lateinit var imagesDir: File
        private set

    private val _config = MutableStateFlow(Config())
    val config: StateFlow<Config> = _config

    /** True while the editor or the TV settings is waiting for a remote button press. */
    val learning = MutableStateFlow(false)
    /** The last button captured while learning: key code and its name. */
    val learned = MutableStateFlow<Pair<Int, String>?>(null)

    /** Set by the "Amazon home screen" tile: don't redirect Home until another app opens. */
    @Volatile var redirectPaused = false

    /** Asks the TV screen to switch to a page (set by remote buttons and the editor). */
    val navigate = MutableStateFlow<String?>(null)

    private val bitmapCache = ConcurrentHashMap<String, Bitmap>()

    /** The last windows that came to the front (for troubleshooting the Home redirect). */
    private val windowLog = ArrayDeque<String>()

    @Synchronized
    fun logWindow(pkg: String, cls: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        windowLog.addLast("$t $pkg $cls")
        while (windowLog.size > 40) windowLog.removeFirst()
    }

    @Synchronized
    fun recentWindows(): List<String> = windowLog.toList()

    fun init(context: Context) {
        appContext = context.applicationContext
        prefs = appContext.getSharedPreferences("tvhome", Context.MODE_PRIVATE)
        configFile = File(appContext.filesDir, "layout.json")
        imagesDir = File(appContext.filesDir, "images").apply { mkdirs() }
        _config.value = load()
        if (prefs.getString("pin", null) == null) newPin() else pinState.value = pin
    }

    private fun load(): Config {
        return try {
            if (configFile.exists()) Config.fromJson(JSONObject(configFile.readText()))
            else Config.default().also { write(it) }
        } catch (e: Exception) {
            // Keep the broken file for inspection and start from the default layout.
            configFile.renameTo(File(appContext.filesDir, "layout.broken.json"))
            Config.default().also { write(it) }
        }
    }

    @Synchronized
    private fun write(c: Config) {
        val tmp = File(configFile.parentFile, "layout.json.tmp")
        tmp.writeText(c.toJson().toString(2))
        tmp.renameTo(configFile)
    }

    @Synchronized
    fun update(transform: (Config) -> Config) {
        val prev = _config.value
        val next = transform(prev)
        write(next)
        _config.value = next
        if (prev.showScores != next.showScores || prev.scoreLeagues != next.scoreLeagues) Scores.refresh()
        if (prev.showWeather != next.showWeather || prev.weatherPlace != next.weatherPlace || prev.weatherUnits != next.weatherUnits) Weather.refresh()
        cleanImages(next)
    }

    fun replace(c: Config) = update { c }

    fun resetLayout() = update { Config.default() }

    // ---- Editor PIN ----

    val pin: String get() = prefs.getString("pin", "0000") ?: "0000"
    val pinState = MutableStateFlow("")

    fun setPin(p: String) {
        prefs.edit().putString("pin", p).apply()
        pinState.value = p
        EditorServer.tokens.clear()
    }

    fun newPin(): String {
        val p = String.format("%04d", SecureRandom().nextInt(10000))
        setPin(p)
        return p
    }

    // ---- Launch counts for "most used" ----

    fun countLaunch(pkg: String?) {
        if (pkg.isNullOrBlank()) return
        val o = launchCounts()
        o.put(pkg, o.optInt(pkg) + 1)
        prefs.edit().putString("launches", o.toString()).apply()
    }

    fun launchCount(pkg: String): Int = launchCounts().optInt(pkg)

    private fun launchCounts(): JSONObject =
        try { JSONObject(prefs.getString("launches", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    // ---- Pictures ----

    fun imageFile(name: String): File? {
        if (name.isBlank() || name.contains('/') || name.contains("..")) return null
        return File(imagesDir, name).takeIf { it.exists() }
    }

    fun bitmap(name: String): Bitmap? {
        if (name.isBlank()) return null
        bitmapCache[name]?.let { return it }
        val f = imageFile(name) ?: return null
        val b = BitmapFactory.decodeFile(f.absolutePath) ?: return null
        bitmapCache[name] = b
        return b
    }

    fun saveImage(bytes: ByteArray, ext: String): String {
        val safeExt = if (ext.lowercase() in listOf("png", "jpg", "jpeg", "webp")) ext.lowercase() else "jpg"
        val name = "${newId()}${newId()}.$safeExt"
        File(imagesDir, name).writeBytes(bytes)
        return name
    }

    /** Deletes pictures no tile or background uses any more. */
    private fun cleanImages(c: Config) {
        val used = (c.allTiles().map { it.image } + c.backgroundImage).filter { it.isNotBlank() }.toSet()
        // Keep files younger than 10 minutes: the editor may be about to use one it just uploaded.
        val cutoff = System.currentTimeMillis() - 10 * 60 * 1000
        imagesDir.listFiles()?.forEach { f ->
            if (f.name !in used && f.lastModified() < cutoff) {
                f.delete()
                bitmapCache.remove(f.name)
            }
        }
    }
}

/** Small layout edits used by the TV's own menus. */
object Layout {
    fun moveTile(rowId: String, tileId: String, delta: Int) = Store.update { c ->
        c.copy(rows = c.rows.map { r ->
            if (r.id != rowId) r else {
                val list = r.tiles.toMutableList()
                val i = list.indexOfFirst { it.id == tileId }
                val j = i + delta
                if (i < 0 || j < 0 || j >= list.size) r
                else { java.util.Collections.swap(list, i, j); r.copy(tiles = list) }
            }
        })
    }

    fun removeTile(rowId: String, tileId: String) = Store.update { c ->
        c.copy(rows = c.rows.map { r -> if (r.id != rowId) r else r.copy(tiles = r.tiles.filter { it.id != tileId }) })
    }

    fun addTile(rowId: String?, tile: Tile) = Store.update { c ->
        if (c.rows.isEmpty()) c.copy(rows = listOf(Row(name = "Watch", tiles = listOf(tile))))
        else {
            val target = rowId ?: c.rows.first().id
            c.copy(rows = c.rows.map { r -> if (r.id != target) r else r.copy(tiles = r.tiles + tile) })
        }
    }

    fun moveTileToRow(fromRowId: String, tileId: String, toRowId: String) = Store.update { c ->
        val tile = c.rows.firstOrNull { it.id == fromRowId }?.tiles?.firstOrNull { it.id == tileId } ?: return@update c
        c.copy(rows = c.rows.map { r ->
            when (r.id) {
                fromRowId -> r.copy(tiles = r.tiles.filter { it.id != tileId })
                toRowId -> r.copy(tiles = r.tiles + tile)
                else -> r
            }
        })
    }

    fun addRow(name: String) = Store.update { c -> c.copy(rows = c.rows + Row(name = name)) }

    fun hideApp(pkg: String) = Store.update { c -> c.copy(hiddenApps = (c.hiddenApps + pkg).distinct()) }
}
