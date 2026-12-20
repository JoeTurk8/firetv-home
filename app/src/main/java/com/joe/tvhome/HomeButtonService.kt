package com.joe.tvhome

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Sends the Home button to TV App: when Amazon's home screen comes to the front, it opens
 * TV App instead. It also runs the remote button shortcuts. It only looks at which app's
 * window is in front, never at what is on the screen.
 */
class HomeButtonService : AccessibilityService() {

    private var lastRedirect = 0L
    private var foregroundPkg: String? = null
    /** Key codes whose press went to a shortcut, so their release is swallowed too. */
    private val swallowed = HashSet<Int>()

    override fun onServiceConnected() {
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui" || pkg == "android") return
        foregroundPkg = pkg

        if (pkg == KnownApps.AMAZON_LAUNCHER) {
            val cls = event.className?.toString() ?: ""
            // Amazon's launcher also hosts some of its own settings pages; only redirect its home.
            if (cls.contains("settings", ignoreCase = true)) return
            if (!Store.config.value.homeRedirect || Store.redirectPaused) return
            val now = System.currentTimeMillis()
            if (now - lastRedirect < 800) return
            lastRedirect = now
            Launcher.showPage(this, Builtin.HOME)
        } else if (pkg != packageName) {
            // Any other app opened: the "Amazon home screen" pause is over.
            Store.redirectPaused = false
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code in PROTECTED_KEYS) return false

        if (Store.learning.value) {
            if (event.action == KeyEvent.ACTION_UP) {
                Store.learned.value = code to keyName(code)
                Store.learning.value = false
            }
            return true
        }

        if (event.action == KeyEvent.ACTION_UP && swallowed.remove(code)) return true

        val action = Store.config.value.buttons[code.toString()] ?: return false
        // Inside TV App the ☰ button edits tiles, so shortcuts only run in other apps.
        if (foregroundPkg == packageName && code == KeyEvent.KEYCODE_MENU) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) Launcher.runAction(this, action)
            swallowed.add(code)
        }
        return true
    }

    override fun onInterrupt() {}

    companion object {
        @Volatile var instance: HomeButtonService? = null

        /** Arrows, OK and Back can never be mapped, so the remote can't end up unusable. */
        val PROTECTED_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
        )

        fun keyName(code: Int): String = when (code) {
            KeyEvent.KEYCODE_MENU -> "☰ Menu"
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "Play/Pause"
            KeyEvent.KEYCODE_MEDIA_REWIND -> "Rewind"
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "Fast forward"
            KeyEvent.KEYCODE_SEARCH -> "Search"
            KeyEvent.KEYCODE_SETTINGS -> "Settings"
            KeyEvent.KEYCODE_GUIDE -> "Guide"
            else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").replace('_', ' ')
                .lowercase().replaceFirstChar { it.uppercase() }
        }

        fun component(ctx: Context) = ComponentName(ctx, HomeButtonService::class.java).flattenToString()

        fun isEnabled(ctx: Context): Boolean {
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            return list.split(':').any { it.equals(component(ctx), ignoreCase = true) }
        }

        /**
         * Turns the service on by itself, which works once the on-TV setup (or adb) has
         * granted WRITE_SECURE_SETTINGS. Fire OS sometimes turns services off after an
         * update, so TV App calls this every time it starts.
         */
        fun tryEnable(ctx: Context): Boolean {
            if (isEnabled(ctx)) return true
            return try {
                val cr = ctx.contentResolver
                val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
                val next = (current.split(':').filter { it.isNotBlank() } + component(ctx)).joinToString(":")
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next)
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                true
            } catch (e: SecurityException) { false }
        }
    }
}
