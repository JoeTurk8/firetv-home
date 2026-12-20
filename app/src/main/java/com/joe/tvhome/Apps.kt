package com.joe.tvhome

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Process
import androidx.core.graphics.drawable.toBitmap
import java.util.concurrent.ConcurrentHashMap

data class AppInfo(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val hasBanner: Boolean,
)

/** Reads what is installed on the TV, and the apps' banners and icons. */
object Apps {
    private val bannerCache = ConcurrentHashMap<String, Bitmap>()
    private val iconCache = ConcurrentHashMap<String, Bitmap>()

    /** Packages that should never appear in Extra or System. */
    private fun ownAndLaunchers(ctx: Context) = setOf(ctx.packageName, KnownApps.AMAZON_LAUNCHER)

    /** Every app that can be opened from a TV launcher, sorted by name. */
    fun installed(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        val found = LinkedHashMap<String, AppInfo>()
        val skip = ownAndLaunchers(ctx)
        for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            @Suppress("DEPRECATION")
            val list = pm.queryIntentActivities(intent, 0)
            for (ri in list) {
                val ai = ri.activityInfo?.applicationInfo ?: continue
                val pkg = ai.packageName
                if (pkg in skip || found.containsKey(pkg)) continue
                val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0 &&
                    pkg !in KnownPreinstalledUserApps
                found[pkg] = AppInfo(
                    pkg = pkg,
                    label = ai.loadLabel(pm).toString(),
                    system = system,
                    hasBanner = ai.banner != 0 || ri.activityInfo.banner != 0,
                )
            }
        }
        return found.values.sortedBy { it.label.lowercase() }
    }

    /** Apps Amazon ships as system apps that people think of as normal apps. */
    private val KnownPreinstalledUserApps: Set<String> =
        (KnownApps.PRIME + KnownApps.NETFLIX + KnownApps.YOUTUBE + KnownApps.BROWSERS).toSet()

    fun isInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getApplicationInfo(pkg, 0); true
    } catch (e: PackageManager.NameNotFoundException) { false }

    fun firstInstalled(ctx: Context, pkgs: List<String>): String? = pkgs.firstOrNull { isInstalled(ctx, it) }

    fun label(ctx: Context, pkg: String): String? = try {
        val pm = ctx.packageManager
        pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
    } catch (e: Exception) { null }

    fun launchIntent(ctx: Context, pkg: String): Intent? {
        val pm = ctx.packageManager
        return pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
    }

    /** The app's wide TV banner if it has one. */
    fun banner(ctx: Context, pkg: String): Bitmap? {
        bannerCache[pkg]?.let { return it }
        val pm = ctx.packageManager
        val d: Drawable? = try {
            launchIntent(ctx, pkg)?.let { pm.getActivityBanner(it) } ?: pm.getApplicationBanner(pkg)
        } catch (e: Exception) { null }
        val b = d?.let { drawableToBitmap(it, 320, 180) } ?: return null
        bannerCache[pkg] = b
        return b
    }

    fun icon(ctx: Context, pkg: String): Bitmap? {
        iconCache[pkg]?.let { return it }
        val d = try { ctx.packageManager.getApplicationIcon(pkg) } catch (e: Exception) { null } ?: return null
        val b = drawableToBitmap(d, 192, 192)
        iconCache[pkg] = b
        return b
    }

    fun clearCaches() {
        bannerCache.clear(); iconCache.clear()
    }

    private fun drawableToBitmap(d: Drawable, w: Int, h: Int): Bitmap {
        val iw = if (d.intrinsicWidth > 0) d.intrinsicWidth else w
        val ih = if (d.intrinsicHeight > 0) d.intrinsicHeight else h
        return try {
            d.toBitmap(iw, ih, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); d.setBounds(0, 0, w, h); d.draw(c); b
        }
    }

    /** Amazon's Internet browser (or whichever browser is installed) for links. */
    fun browserPackage(ctx: Context): String? {
        KnownApps.BROWSERS.firstOrNull { isInstalled(ctx, it) }?.let { return it }
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), 0)
        val pkgs = list.mapNotNull { it.activityInfo?.packageName }.distinct()
        return pkgs.firstOrNull { (label(ctx, it) ?: "").contains("Internet", true) }
            ?: pkgs.firstOrNull { (label(ctx, it) ?: "").contains("Silk", true) }
            ?: pkgs.firstOrNull()
    }

    /** Apps that can open web links, for the editor's "open with" list. */
    fun linkHandlers(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), 0)
        return list.mapNotNull { it.activityInfo?.applicationInfo }.distinctBy { it.packageName }
            .map { AppInfo(it.packageName, it.loadLabel(pm).toString(), false, false) }
    }

    // ---- Most used ----

    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * A score per package: minutes used in the last 30 days when the TV allows it
     * (granted by the on-TV setup), plus how often it was opened from TV App.
     */
    fun usageScores(ctx: Context): Map<String, Long> {
        val scores = HashMap<String, Long>()
        if (hasUsageAccess(ctx)) {
            try {
                val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
                val end = System.currentTimeMillis()
                val start = end - 30L * 24 * 60 * 60 * 1000
                usm.queryAndAggregateUsageStats(start, end).forEach { (pkg, s) ->
                    scores[pkg] = s.totalTimeInForeground / 60000
                }
            } catch (e: Exception) { /* fall back to launch counts */ }
        }
        return scores
    }
}
