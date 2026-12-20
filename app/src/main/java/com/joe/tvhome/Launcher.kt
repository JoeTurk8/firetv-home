package com.joe.tvhome

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import android.os.Handler
import android.os.Looper

/** Opens tiles, apps and built-in screens. Safe to call from any thread. */
object Launcher {
    private const val TAG = "TvAppLauncher"
    const val EXTRA_PAGE = "page"

    /** The context used to start activities: the Home button service when it is running. */
    private fun starter(ctx: Context): Context = HomeButtonService.instance ?: ctx.applicationContext

    fun launchTile(ctx: Context, tile: Tile): Boolean = when (tile.type) {
        TileType.APP -> {
            val pkg = Apps.firstInstalled(ctx, tile.pkgs)
            if (pkg == null) { toast(ctx, "${tile.label.ifBlank { "This app" }} isn't installed"); false }
            else launchApp(ctx, pkg)
        }
        TileType.URL -> openUrl(ctx, tile.url, tile.browserPkg)
        TileType.INTENT -> openIntentUri(ctx, tile.intentUri)
        TileType.BUILTIN -> openBuiltin(ctx, tile.builtin)
        else -> false
    }

    fun launchApp(ctx: Context, pkg: String): Boolean {
        val intent = Apps.launchIntent(ctx, pkg) ?: run {
            toast(ctx, "Can't open ${Apps.label(ctx, pkg) ?: pkg}"); return false
        }
        Store.countLaunch(pkg)
        return start(ctx, intent)
    }

    /**
     * Opens a link. [browserPkg] is a package name, [BROWSER_AUTO] for Amazon's Internet
     * browser, or empty to let Fire TV pick the app (useful for deep links).
     */
    fun openUrl(ctx: Context, url: String, browserPkg: String): Boolean {
        if (url.isBlank()) return false
        val fixed = if (!url.contains("://") && !url.startsWith("intent:")) "https://$url" else url
        if (fixed.startsWith("intent:")) return openIntentUri(ctx, fixed)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(fixed))
        val pkg = when (browserPkg) {
            BROWSER_AUTO -> Apps.browserPackage(ctx)
            "" -> null
            else -> browserPkg.takeIf { Apps.isInstalled(ctx, it) }
        }
        if (pkg != null) {
            intent.setPackage(pkg)
            Store.countLaunch(pkg)
            if (start(ctx, intent, quiet = true)) return true
            intent.setPackage(null)
        }
        return start(ctx, intent)
    }

    fun openIntentUri(ctx: Context, uri: String): Boolean {
        return try {
            val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
            intent.selector = null
            intent.component?.packageName?.let { Store.countLaunch(it) }
            start(ctx, intent)
        } catch (e: Exception) {
            toast(ctx, "That intent isn't valid"); false
        }
    }

    fun openBuiltin(ctx: Context, id: String): Boolean = when (id) {
        Builtin.AMAZON_HOME -> {
            Store.redirectPaused = true
            val i = Apps.launchIntent(ctx, KnownApps.AMAZON_LAUNCHER)
                ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(KnownApps.AMAZON_LAUNCHER)
            start(ctx, i)
        }
        Builtin.FIRE_SETTINGS -> {
            val direct = listOf("com.amazon.tv.settings.v2", "com.amazon.tv.settings")
                .firstNotNullOfOrNull { Apps.launchIntent(ctx, it) }
            (direct != null && start(ctx, direct, quiet = true)) || start(ctx, Intent(Settings.ACTION_SETTINGS))
        }
        else -> showPage(ctx, id)
    }

    /** Brings TV App to the front on one of its own pages. */
    fun showPage(ctx: Context, page: String): Boolean {
        Store.navigate.value = page
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            .putExtra(EXTRA_PAGE, page)
        return start(ctx, i)
    }

    /** Runs the action stored for a remote button ("builtin:x", "tile:id" or "app:pkg"). */
    fun runAction(ctx: Context, action: String): Boolean {
        val (kind, value) = action.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        return when (kind) {
            "builtin" -> openBuiltin(ctx, value)
            "tile" -> Store.config.value.allTiles().firstOrNull { it.id == value }?.let { launchTile(ctx, it) } ?: false
            "app" -> launchApp(ctx, value)
            else -> false
        }
    }

    private fun start(ctx: Context, intent: Intent, quiet: Boolean = false): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            starter(ctx).startActivity(intent); true
        } catch (e: ActivityNotFoundException) {
            if (!quiet) toast(ctx, "No app on this TV can open that")
            false
        } catch (e: Exception) {
            Log.w(TAG, "start failed", e)
            if (!quiet) toast(ctx, "Couldn't open that")
            false
        }
    }

    fun toast(ctx: Context, msg: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(ctx.applicationContext, msg, Toast.LENGTH_LONG).show()
        }
    }
}
