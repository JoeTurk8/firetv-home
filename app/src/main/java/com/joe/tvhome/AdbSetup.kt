package com.joe.tvhome

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One-time setup done from the TV itself, with no computer: TV App connects to the TV's
 * own "ADB debugging" (Settings > My Fire TV > Developer options), Fire TV asks you to
 * allow it once, and TV App then grants itself the two permissions it needs:
 *  - WRITE_SECURE_SETTINGS, to switch its Home button service on (and back on after updates)
 *  - usage access, so "Extra" can sort by the apps you use most.
 */
object AdbSetup {

    suspend fun run(ctx: Context, onStatus: (String) -> Unit): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val priv = File(ctx.filesDir, "adbkey")
            val pub = File(ctx.filesDir, "adbkey.pub")
            if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
            val keys = AdbKeyPair.read(priv, pub)
            onStatus("Connecting… If the TV asks \"Allow USB debugging?\", tick \"Always allow\" and choose OK.")
            val pkg = ctx.packageName
            val hosts = listOfNotNull("127.0.0.1", EditorServer.address()?.removePrefix("http://")?.substringBefore(':'))
            var lastError: Throwable? = null
            var adbConn: Dadb? = null
            for (host in hosts) {
                try {
                    val d = Dadb.create(host, 5555, keys, connectTimeout = 5000, socketTimeout = 60000)
                    d.shell("echo ok") // forces the connection and the "Allow USB debugging?" prompt
                    adbConn = d
                    break
                } catch (e: Throwable) { lastError = e }
            }
            val conn = adbConn ?: throw (lastError ?: IllegalStateException("no connection"))
            conn.use { adb ->
                val results = listOf(
                    adb.shell("pm grant $pkg android.permission.WRITE_SECURE_SETTINGS"),
                    adb.shell("appops set $pkg GET_USAGE_STATS allow"),
                )
                val failed = results.filter { it.exitCode != 0 }
                if (failed.isNotEmpty()) error(failed.joinToString("\n") { it.allOutput.trim() })
            }
            if (!HomeButtonService.tryEnable(ctx)) error("The permission didn't stick. Try again.")
            "Done. The Home button now opens TV App."
        }.recoverCatching { e ->
            val detail = "${e.javaClass.simpleName}: ${e.message ?: ""}".take(160)
            if (e is java.net.ConnectException || (e.message ?: "").contains("refused", true)) {
                error("Couldn't reach ADB debugging. Turn it on in Settings > My Fire TV > Developer options, then try again. ($detail)")
            } else error("Setup failed: $detail")
        }
    }
}
