package com.bee7.bubblefloat

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Opt-in corner-parking AccessibilityService (OFF by default: the user enables
 * it in Settings > Accessibility; the dashboard exposes a chip + enable button).
 *
 * Event-driven only (no polling, no battery burn): on window state / window
 * content change events it reads the FOCUSED application window's screen bounds
 * and, when that window is a real freeform-ish window sitting in a screen-corner
 * drop zone, parks it as a bubble (BubbleOverlayService.ACTION_PARK) and sends
 * the task behind the home screen with GLOBAL_ACTION_HOME - no kill, ZUI keeps
 * the task alive so a later bubble tap restores it without a cold refresh.
 *
 * Exclusions: our own package, launchers/system UI/input methods, and ANY
 * banking/UPI/payment package (conservative keyword denylist). The exclusion
 * check runs FIRST, before any window access, so payment apps are never
 * inspected or parked.
 */
class CornerParkAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "BubbleFloat"

        /** Corner drop zone: window center within this fraction of both dimensions. */
        private const val CORNER_ZONE_FRACTION = 0.18f

        /** A window bigger than this fraction of the screen is fullscreen, not freeform. */
        private const val FULLSCREEN_FRACTION = 0.95f

        /** Minimum ms between parks of the same package (anti-repeat, still event-driven). */
        private const val PARK_COOLDOWN_MS = 3000L

        /** Banking / UPI / payment denylist keywords (conservative substring match). */
        private val PAYMENT_KEYWORDS = listOf(
            "bank", "pay", "upi", "wallet", "finance", "bhim", "phonepe", "paytm",
            "mobikwik", "freecharge", "cred", "sbi", "hdfc", "icici", "kotak",
            "axisbank", "yono", "paypal", "cashapp", "venmo", "zelle"
        )

        /** Never parked: ourselves, launchers, system UI, input methods, ZUI shell. */
        private val SYSTEM_KEYWORDS = listOf(
            "com.bee7.bubblefloat", "launcher", "systemui", "inputmethod",
            "com.zui", "com.lenovo"
        )

        /** Returns true when [pkg] must never be inspected or parked. */
        fun isExcluded(pkg: String?): Boolean {
            if (pkg.isNullOrEmpty()) return true
            val p = pkg.lowercase()
            return PAYMENT_KEYWORDS.any { p.contains(it) } ||
                SYSTEM_KEYWORDS.any { p.contains(it) }
        }

        /** Whether the user enabled this service in Settings > Accessibility. */
        fun isEnabled(context: android.content.Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.contains("CornerParkAccessibilityService")
        }
    }

    private val lastParkAt = HashMap<String, Long>()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return

        // Exclusion gate FIRST: payment apps are dropped before any window access.
        val pkg = event.packageName?.toString() ?: return
        if (isExcluded(pkg)) return

        val focused = windows.firstOrNull {
            it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION
        } ?: return
        val bounds = Rect()
        focused.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return

        val dm = resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels

        // Fullscreen / maximized windows are not freeform - never park them.
        if (bounds.width() >= (w * FULLSCREEN_FRACTION).toInt() ||
            bounds.height() >= (h * FULLSCREEN_FRACTION).toInt()
        ) return

        val cx = bounds.centerX()
        val cy = bounds.centerY()
        val zoneW = (w * CORNER_ZONE_FRACTION).toInt()
        val zoneH = (h * CORNER_ZONE_FRACTION).toInt()
        val inCorner = (cx <= zoneW || cx >= w - zoneW) && (cy <= zoneH || cy >= h - zoneH)
        if (!inCorner) return

        val now = System.currentTimeMillis()
        val last = lastParkAt[pkg] ?: 0L
        if (now - last < PARK_COOLDOWN_MS) return
        lastParkAt[pkg] = now

        Log.i(TAG, "corner park pkg=$pkg bounds=$bounds")
        try {
            startService(
                Intent(this, BubbleOverlayService::class.java)
                    .setAction(BubbleOverlayService.ACTION_PARK)
                    .putExtra(BubbleOverlayService.EXTRA_PACKAGE, pkg)
            )
        } catch (t: Throwable) {
            Log.w(TAG, "corner park service start failed: ${t.message}")
        }
        // Minimize without killing: send the task behind the home screen. ZUI keeps
        // the freeform task alive; the bubble tap restores it (no cold refresh).
        try {
            performGlobalAction(GLOBAL_ACTION_HOME)
            Log.i(TAG, "corner park pkg=$pkg action=GLOBAL_HOME")
        } catch (t: Throwable) {
            Log.w(TAG, "global home failed: ${t.message}")
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "accessibility interrupted")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "accessibility corner-park connected")
    }

    override fun onDestroy() {
        Log.i(TAG, "accessibility corner-park destroyed")
        super.onDestroy()
    }
}
