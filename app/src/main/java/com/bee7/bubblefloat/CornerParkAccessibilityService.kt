package com.bee7.bubblefloat

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Opt-in corner-parking AccessibilityService (OFF by default: the user enables
 * it in Settings > Accessibility; the dashboard exposes a chip + enable button).
 *
 * 0.03 fix for ZUI freeform (parked stayed 0 on the Idea Tab Pro): dragging an
 * existing freeform window changes WINDOW BOUNDS only — no view content change
 * and no new window state — so the 0.02 event set (state/content change, read
 * via the single focused window) never fired during a drag. The config now also
 * receives TYPE_WINDOWS_CHANGED (fired on window bounds churn = the drag
 * itself), and every event scans ALL application windows (bounds metadata only,
 * never view/node content) instead of only the focused one. Screen geometry
 * comes from maximumWindowMetrics on R+ so ZUI display scaling cannot shrink
 * the corner zones.
 *
 * Candidate windows sitting in a screen-corner drop zone are logged as
 * `corner probe pkg=... zone=TL|TR|BL|BR focused=... bounds=[l,t][r,b]` under
 * tag BubbleFloat; a cornered window parks via BubbleOverlayService.ACTION_PARK
 * (the overlay service attaches the real app icon and bumps the parked count),
 * then the task is minimized with GLOBAL_ACTION_HOME — no kill, ZUI keeps the
 * freeform task alive so a later bubble tap restores it without a cold refresh.
 *
 * Package resolution: the event package when the event carries one; otherwise
 * (TYPE_WINDOWS_CHANGED often carries none) a window-title -> launchable-package
 * map, because ZUI freeform window titles are the app label.
 *
 * Exclusions: our own package, launchers/system UI/input methods, ZUI shell and
 * ANY banking/UPI/payment package (conservative keyword denylist) run FIRST,
 * before any park decision — excluded packages are never parked, and no view
 * content of any window is ever read (bounds are window metadata).
 */
class CornerParkAccessibilityService : AccessibilityService() {

    /** One app window worth checking: screen bounds, title, corner zone. */
    private class Candidate(
        val bounds: Rect,
        val title: String?,
        val zone: String,
        val focused: Boolean
    )

    companion object {
        private const val TAG = "BubbleFloat"

        /** Corner drop zone: window center within this fraction of both dimensions. */
        private const val CORNER_ZONE_FRACTION = 0.18f

        /** A window bigger than this fraction of the screen is fullscreen, not freeform. */
        private const val FULLSCREEN_FRACTION = 0.95f

        /** Minimum ms between parks of the same package (anti-repeat, still event-driven). */
        private const val PARK_COOLDOWN_MS = 3000L

        /** Minimum ms between probe logs of the same package (a drag emits many events). */
        private const val PROBE_LOG_COOLDOWN_MS = 250L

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
    private val lastProbeAt = HashMap<String, Long>()

    /** Lazy window-title -> launchable-package map (ZUI freeform titles = app label). */
    private var labelToPkg: Map<String, String>? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) return

        // Exclusion gate FIRST: events attributed to an excluded package (payment
        // apps, ZUI shell, ourselves) are dropped before any inspection.
        val eventPkg = event.packageName?.toString()
        if (eventPkg != null && isExcluded(eventPkg)) return

        val screen = realScreenBounds()
        val zoneW = (screen.width() * CORNER_ZONE_FRACTION).toInt()
        val zoneH = (screen.height() * CORNER_ZONE_FRACTION).toInt()

        // Scan ALL application windows (bounds metadata only). Freeform drags
        // churn window bounds without touching view content, so relying on the
        // focused window alone (0.02) missed every drag. TYPE_APPLICATION only:
        // AccessibilityWindowInfo has no TYPE_BASE_APPLICATION constant (that
        // name exists on WindowManager.LayoutParams, not here).
        val candidates = mutableListOf<Candidate>()
        for (w in windows) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val b = Rect()
            w.getBoundsInScreen(b)
            if (b.isEmpty) continue
            if (b.width() >= (screen.width() * FULLSCREEN_FRACTION).toInt() ||
                b.height() >= (screen.height() * FULLSCREEN_FRACTION).toInt()
            ) continue
            val zone = cornerZone(b, screen, zoneW, zoneH) ?: continue
            candidates.add(Candidate(b, w.title?.toString(), zone, w.isFocused))
        }
        if (candidates.isEmpty()) return

        if (eventPkg != null) {
            // The drag source is the event package; the focused cornered candidate
            // is the dragged window, fall back to any cornered candidate.
            val hit = candidates.firstOrNull { it.focused } ?: candidates.first()
            maybePark(eventPkg, hit)
        } else {
            // TYPE_WINDOWS_CHANGED often carries no usable package: resolve each
            // cornered window through its title instead.
            candidates.forEach { c ->
                val pkg = resolveByTitle(c.title)
                if (pkg != null && !isExcluded(pkg)) maybePark(pkg, c)
            }
        }
    }

    /** Rate-limited probe log, then park [pkg] once per cooldown window. */
    private fun maybePark(pkg: String, c: Candidate) {
        val now = System.currentTimeMillis()
        val lastProbe = lastProbeAt[pkg] ?: 0L
        if (now - lastProbe >= PROBE_LOG_COOLDOWN_MS) {
            lastProbeAt[pkg] = now
            Log.i(
                TAG,
                "corner probe pkg=$pkg zone=${c.zone} focused=${c.focused} " +
                    "bounds=[${c.bounds.left},${c.bounds.top}]" +
                    "[${c.bounds.right},${c.bounds.bottom}]"
            )
        }

        val last = lastParkAt[pkg] ?: 0L
        if (now - last < PARK_COOLDOWN_MS) return
        lastParkAt[pkg] = now

        Log.i(TAG, "corner park pkg=$pkg bounds=${c.bounds} zone=${c.zone}")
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

    /** TL/TR/BL/BR when the window center sits in the corner drop zone, else null. */
    private fun cornerZone(b: Rect, screen: Rect, zoneW: Int, zoneH: Int): String? {
        val cx = b.centerX()
        val cy = b.centerY()
        val left = cx <= screen.left + zoneW
        val right = cx >= screen.right - zoneW
        val top = cy <= screen.top + zoneH
        val bottom = cy >= screen.bottom - zoneH
        return when {
            top && left -> "TL"
            top && right -> "TR"
            bottom && left -> "BL"
            bottom && right -> "BR"
            else -> null
        }
    }

    /**
     * Real display bounds. maximumWindowMetrics on R+ (Idea Tab Pro is on far
     * newer firmware): the service-context displayMetrics can differ from the
     * physical screen on ZUI and would silently shrink the corner zones.
     */
    private fun realScreenBounds(): Rect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            return wm.maximumWindowMetrics.bounds
        }
        val dm = resources.displayMetrics
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    private fun resolveByTitle(title: String?): String? {
        if (title.isNullOrEmpty()) return null
        val map = labelToPkg ?: buildLabelMap().also { labelToPkg = it }
        return map[title.trim().lowercase()]
    }

    private fun buildLabelMap(): Map<String, String> =
        packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ).associate {
            (it.loadLabel(packageManager)?.toString()?.trim()?.lowercase() ?: "") to
                it.activityInfo.packageName
        }

    override fun onInterrupt() {
        Log.w(TAG, "accessibility interrupted")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(
            TAG,
            "accessibility corner-park connected " +
                "windowsFlag=interactive screen=${realScreenBounds().flattenToString()}"
        )
    }

    override fun onDestroy() {
        Log.i(TAG, "accessibility corner-park destroyed")
        super.onDestroy()
    }
}
