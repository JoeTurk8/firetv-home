package com.joe.tvhome

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.UUID

/**
 * The editor web page, served from the TV on the home network at http://<tv-ip>:8642.
 * Everything except the page itself needs the PIN shown on the TV.
 */
class EditorServer(private val ctx: Context) : NanoHTTPD(PORT) {

    override fun serve(session: IHTTPSession): Response = try {
        route(session)
    } catch (e: Exception) {
        json(Response.Status.INTERNAL_ERROR, JSONObject().put("error", e.message ?: "error"))
    }

    private fun route(s: IHTTPSession): Response {
        val path = s.uri.trimEnd('/').ifEmpty { "/" }
        val method = s.method

        if (method == Method.GET && (path == "/" || path == "/index.html")) {
            return asset("editor/index.html", "text/html; charset=utf-8")
        }
        if (method == Method.POST && path == "/api/login") {
            val body = JSONObject(readBody(s))
            return if (body.optString("pin") == Store.pin) {
                val token = UUID.randomUUID().toString()
                tokens.add(token)
                json(JSONObject().put("token", token))
            } else json(Response.Status.UNAUTHORIZED, JSONObject().put("error", "Wrong PIN"))
        }

        if (!path.startsWith("/api/")) return text(Response.Status.NOT_FOUND, "Not found")
        val token = s.headers["x-token"] ?: s.parameters["t"]?.firstOrNull()
        if (token == null || token !in tokens) {
            return json(Response.Status.UNAUTHORIZED, JSONObject().put("error", "PIN needed"))
        }

        return when {
            path == "/api/config" && method == Method.GET -> json(Store.config.value.toJson())
            path == "/api/config" && (method == Method.PUT || method == Method.POST) -> {
                val c = Config.fromJson(JSONObject(readBody(s)))
                Store.replace(c)
                json(JSONObject().put("ok", true))
            }
            path == "/api/reset" && method == Method.POST -> {
                Store.resetLayout(); json(Store.config.value.toJson())
            }
            path == "/api/apps" -> json(appsJson())
            path == "/api/browsers" -> json(JSONObject().put("apps", JSONArray().apply {
                Apps.linkHandlers(ctx).forEach { put(JSONObject().put("pkg", it.pkg).put("label", it.label)) }
            }).put("auto", Apps.browserPackage(ctx) ?: ""))
            path.startsWith("/api/icon/") -> {
                val pkg = path.removePrefix("/api/icon/")
                val banner = s.parameters["banner"]?.firstOrNull() == "1"
                val bmp = (if (banner) Apps.banner(ctx, pkg) else null) ?: Apps.icon(ctx, pkg)
                    ?: return text(Response.Status.NOT_FOUND, "No icon")
                png(bmp)
            }
            path == "/api/image" && method == Method.POST -> {
                // Body: {"data": "data:image/jpeg;base64,...."} (the editor shrinks pictures first)
                val data = JSONObject(readBody(s)).getString("data")
                val ext = Regex("data:image/(\\w+);").find(data)?.groupValues?.get(1) ?: "jpg"
                val bytes = Base64.decode(data.substringAfter(","), Base64.DEFAULT)
                json(JSONObject().put("name", Store.saveImage(bytes, ext)))
            }
            path.startsWith("/api/image/") -> {
                val f = Store.imageFile(path.removePrefix("/api/image/")) ?: return text(Response.Status.NOT_FOUND, "No image")
                val mime = if (f.name.endsWith(".png")) "image/png" else if (f.name.endsWith(".webp")) "image/webp" else "image/jpeg"
                newFixedLengthResponse(Response.Status.OK, mime, f.inputStream(), f.length())
            }
            path == "/api/launch" && method == Method.POST -> {
                val tile = Tile.fromJson(JSONObject(readBody(s)))
                json(JSONObject().put("ok", Launcher.launchTile(ctx, tile)))
            }
            path == "/api/learn" && method == Method.POST -> {
                Store.learned.value = null
                Store.learning.value = true
                json(JSONObject().put("serviceOn", HomeButtonService.isEnabled(ctx)))
            }
            path == "/api/learn" && method == Method.DELETE -> {
                Store.learning.value = false; json(JSONObject().put("ok", true))
            }
            path == "/api/learn" -> {
                val l = Store.learned.value
                json(JSONObject().put("learning", Store.learning.value)
                    .put("code", l?.first ?: JSONObject.NULL).put("name", l?.second ?: JSONObject.NULL))
            }
            path == "/api/status" -> json(JSONObject()
                .put("serviceOn", HomeButtonService.isEnabled(ctx))
                .put("usageAccess", Apps.hasUsageAccess(ctx))
                .put("address", address() ?: "")
                .put("version", BuildConfig.VERSION_NAME)
                .put("windows", JSONArray(Store.recentWindows()))
                .put("scoresError", Scores.lastError ?: "")
                .put("games", Scores.games.value.size)
                .put("weather", Weather.now.value?.let { "${it.place}: ${it.temp}°${it.units}, ${it.text}" } ?: "")
                .put("weatherError", Weather.lastError ?: ""))
            path == "/api/pin" && method == Method.POST -> {
                val p = JSONObject(readBody(s)).optString("pin")
                if (!Regex("\\d{4,8}").matches(p)) return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Use 4 to 8 digits"))
                Store.setPin(p)
                val t = UUID.randomUUID().toString(); tokens.add(t)
                json(JSONObject().put("token", t))
            }
            path == "/api/export" -> json(exportJson())
            path == "/api/import" && method == Method.POST -> {
                importJson(JSONObject(readBody(s))); json(JSONObject().put("ok", true))
            }
            else -> text(Response.Status.NOT_FOUND, "Not found")
        }
    }

    private fun appsJson(): JSONObject {
        val apps = Apps.installed(ctx)
        val scores = Apps.usageScores(ctx)
        return JSONObject().put("apps", JSONArray().apply {
            apps.forEach {
                put(JSONObject().put("pkg", it.pkg).put("label", it.label).put("system", it.system)
                    .put("banner", it.hasBanner).put("used", (scores[it.pkg] ?: 0) + Store.launchCount(it.pkg)))
            }
        })
    }

    /** The whole layout plus its pictures, as one file. */
    private fun exportJson(): JSONObject {
        val c = Store.config.value
        val images = JSONObject()
        (c.allTiles().map { it.image } + c.backgroundImage).filter { it.isNotBlank() }.distinct().forEach { name ->
            Store.imageFile(name)?.let { images.put(name, Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)) }
        }
        return JSONObject().put("app", "TV App").put("format", 1).put("layout", c.toJson()).put("images", images)
    }

    private fun importJson(o: JSONObject) {
        val layout = o.optJSONObject("layout") ?: o
        val images = o.optJSONObject("images")
        var text = layout.toString()
        images?.keys()?.forEach { old ->
            val bytes = Base64.decode(images.getString(old), Base64.DEFAULT)
            val fresh = Store.saveImage(bytes, old.substringAfterLast('.', "jpg"))
            text = text.replace("\"$old\"", "\"$fresh\"")
        }
        Store.replace(Config.fromJson(JSONObject(text)))
    }

    private fun readBody(s: IHTTPSession): String {
        val len = s.headers["content-length"]?.toIntOrNull() ?: 0
        if (len <= 0) return "{}"
        require(len < 30_000_000) { "Too large" }
        val buf = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = s.inputStream.read(buf, read, len - read)
            if (n < 0) break
            read += n
        }
        return String(buf, 0, read, Charsets.UTF_8)
    }

    private fun asset(name: String, mime: String): Response {
        val bytes = ctx.assets.open(name).use { it.readBytes() }
        return newFixedLengthResponse(Response.Status.OK, mime, ByteArrayInputStream(bytes), bytes.size.toLong())
            .apply { addHeader("Cache-Control", "no-store") }
    }

    private fun png(b: Bitmap): Response {
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.PNG, 100, out)
        val bytes = out.toByteArray()
        return newFixedLengthResponse(Response.Status.OK, "image/png", ByteArrayInputStream(bytes), bytes.size.toLong())
            .apply { addHeader("Cache-Control", "max-age=3600") }
    }

    private fun json(o: JSONObject) = json(Response.Status.OK, o)
    private fun json(status: Response.Status, o: JSONObject): Response =
        newFixedLengthResponse(status, "application/json", o.toString()).apply { addHeader("Cache-Control", "no-store") }
    private fun text(status: Response.Status, t: String): Response = newFixedLengthResponse(status, "text/plain", t)

    companion object {
        const val PORT = 8642
        val tokens: MutableSet<String> = Collections.synchronizedSet(HashSet())
        @Volatile private var running: EditorServer? = null

        fun ensureRunning(ctx: Context) {
            if (running?.isAlive == true) return
            try {
                val s = EditorServer(ctx.applicationContext)
                s.start(SOCKET_READ_TIMEOUT, true)
                running = s
            } catch (e: Exception) { /* port busy: an older instance still has it */ }
        }

        /** "http://192.168.1.50:8642", or null when the TV has no network. */
        fun address(): String? {
            val ip = try {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { it.isSiteLocalAddress }?.hostAddress
            } catch (e: Exception) { null }
            return ip?.let { "http://$it:$PORT" }
        }
    }
}
