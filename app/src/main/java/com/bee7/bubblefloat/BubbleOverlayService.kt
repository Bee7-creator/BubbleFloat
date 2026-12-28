package com.bee7.bubblefloat

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

class BubbleOverlayService : Service() {

    /** One overlay bubble: package it opens, its view and its window params. */
    private class Bubble(
        val pkg: String,
        val view: FrameLayout,
        val params: WindowManager.LayoutParams
    )

    companion object {
        private const val TAG = "BubbleFloat"
        private const val NOTIF_ID = 42
        private const val CHANNEL_ID = "bubble_float_service"
        private const val LONG_PRESS_MS = 500L

        const val ACTION_START = "com.bee7.bubblefloat.action.START"
        const val ACTION_STOP = "com.bee7.bubblefloat.action.STOP"
        const val ACTION_SET_MODE = "com.bee7.bubblefloat.action.SET_MODE"
        const val ACTION_PARK = "com.bee7.bubblefloat.action.PARK"
        const val ACTION_CLEAR_ALL = "com.bee7.bubblefloat.action.CLEAR_ALL"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_PACKAGE = "extra_package"
        const val MODE_SEPARATE = "SEPARATE"
        const val MODE_SINGLE_DOCK = "SINGLE_DOCK"

        @Volatile
        var isRunning: Boolean = false
            private set

        /** Live parked-app count for the activity status indicator. */
        @Volatile
        var parkedCount: Int = 0
            private set

        /** UI sync hook: the service pushes state changes to the activity (no polling). */
        @Volatile
        var uiSync: (() -> Unit)? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var mode: String = MODE_SEPARATE
    private val apps = mutableListOf<String>()
    private val bubbles = mutableListOf<Bubble>()
    private val iconCache = HashMap<String, Drawable?>()
    private var dock: Bubble? = null
    private var dockPanel: LinearLayout? = null
    private var bubbleSizePx = 0
    private var gapPx = 0
    private var spawnTopPx = 0
    private lateinit var wm: WindowManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        bubbleSizePx = (56 * density).toInt()
        gapPx = (8 * density).toInt()
        // Bubbles spawn lower on the right edge (below the status bar / header area).
        spawnTopPx = (resources.displayMetrics.heightPixels * 0.22f)
            .toInt()
            .coerceAtLeast((96 * density).toInt())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Log.i(TAG, "stop requested")
            stopSelf()
            return START_NOT_STICKY
        }

        // A foreground start must always reach startForeground, whatever the action.
        if (!isRunning) {
            startInForeground()
            isRunning = true
            Log.i(TAG, "service started")
            notifyUi()
        }

        when (intent?.action) {
            ACTION_SET_MODE -> applyMode(intent.getStringExtra(EXTRA_MODE))
            ACTION_PARK -> handlePark(intent.getStringExtra(EXTRA_PACKAGE))
            ACTION_CLEAR_ALL -> {
                hidePanel()
                bubbles.forEach { safeRemove(it.view) }
                bubbles.clear()
                apps.clear()
                parkedCount = 0
                Log.i(TAG, "all bubbles cleared")
                notifyUi()
            }
            else -> applyMode(intent?.getStringExtra(EXTRA_MODE)) // ACTION_START or restart
        }
        return START_NOT_STICKY
    }

    // ------------------------------------------------------------------ parking

    /**
     * Parks a package (sent by the opt-in CornerParkAccessibilityService after a
     * freeform window was dragged into a screen corner) as a bubble. The service
     * is started first (foreground) if it was not running, so parking works even
     * when the user parked before pressing Start. Excluded packages (banking /
     * UPI / payment, system UI, ourselves) are blocked again here as a second
     * line of defense.
     */
    private fun handlePark(pkg: String?) {
        if (pkg.isNullOrEmpty()) return
        if (CornerParkAccessibilityService.isExcluded(pkg)) {
            Log.w(TAG, "park blocked pkg=$pkg reason=excluded")
            return
        }
        if (apps.contains(pkg)) {
            Log.i(TAG, "park ignored pkg=$pkg reason=already_parked")
            return
        }
        apps.add(pkg)
        if (mode == MODE_SEPARATE) {
            addBubble(pkg)
            restackSeparate()
        } else {
            ensureDock()
            hidePanel()
        }
        parkedCount = apps.size
        Log.i(TAG, "parked pkg=$pkg count=$parkedCount")
        notifyUi()
    }

    // ------------------------------------------------------------------ mode

    private fun applyMode(newMode: String?) {
        if (newMode == null || newMode == mode) return
        mode = newMode
        Log.i(TAG, "mode=$mode")
        relayoutForMode()
    }

    private fun relayoutForMode() {
        if (mode == MODE_SINGLE_DOCK) {
            bubbles.forEach { safeRemove(it.view) }
            bubbles.clear()
            ensureDock()
            hidePanel()
        } else {
            removeDockAndPanel()
            bubbles.forEach { safeRemove(it.view) }
            bubbles.clear()
            apps.forEach { pkg -> addBubble(pkg) }
            restackSeparate()
        }
    }

    // ---------------------------------------------------------------- bubbles

    private fun addBubble(pkg: String) {
        if (bubbles.any { it.pkg == pkg }) return
        // Guard: never crash the service when the overlay permission is missing or
        // was revoked while the service runs.
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "overlay permission missing; cannot add bubble for $pkg")
            return
        }
        val view = buildBubbleView(iconFor(pkg) ?: packageManager.defaultActivityIcon)
        val lp = overlayParams(bubbleSizePx, bubbleSizePx)
        // Park initially on the lower right edge; restackSeparate() then spreads
        // the stack downward from spawnTopPx with a short slide animation.
        val dm = resources.displayMetrics
        val margin = (8 * dm.density).toInt()
        lp.x = dm.widthPixels - bubbleSizePx - margin
        lp.y = spawnTopPx
        try {
            wm.addView(view, lp)
        } catch (t: Throwable) {
            Log.w(TAG, "addView failed for $pkg: ${t.message}")
            return
        }
        bubbles.add(Bubble(pkg, view, lp))
        attachGestures(view) { launchApp(pkg) }
    }

    /** SEPARATE mode: stack bubbles non-overlapping along the right edge, starting lower. */
    private fun restackSeparate() {
        val dm = resources.displayMetrics
        val margin = (8 * dm.density).toInt()
        val targetX = dm.widthPixels - bubbleSizePx - margin
        var y = spawnTopPx
        bubbles.forEach { b ->
            val dx = targetX - b.params.x
            val dy = y - b.params.y
            b.params.x = targetX
            b.params.y = y
            b.view.animate().cancel()
            if (dx != 0 || dy != 0) {
                // Commit the window to the slot, compensate visually with a negative
                // translation, then animate the offset back to zero: a smooth slide
                // using ViewPropertyAnimator, no polling loop.
                b.view.translationX = -dx.toFloat()
                b.view.translationY = -dy.toFloat()
                try {
                    wm.updateViewLayout(b.view, b.params)
                } catch (_: Exception) {
                }
                b.view.animate()
                    .translationX(0f)
                    .translationY(0f)
                    .setDuration(160L)
                    .setInterpolator(DecelerateInterpolator())
                    .withEndAction {
                        b.view.translationX = 0f
                        b.view.translationY = 0f
                    }
                    .start()
            }
            y += bubbleSizePx + gapPx
        }
    }

    /** Snap a dragged bubble to the nearest screen edge via ViewPropertyAnimator. */
    private fun snapToEdge(v: View) {
        val lp = v.layoutParams as? WindowManager.LayoutParams ?: return
        val dm = resources.displayMetrics
        val margin = (8 * dm.density).toInt()
        val targetX =
            if (lp.x + bubbleSizePx / 2 < dm.widthPixels / 2) margin
            else dm.widthPixels - bubbleSizePx - margin
        val targetY = lp.y.coerceIn(0, (dm.heightPixels - bubbleSizePx).coerceAtLeast(0))
        val dx = targetX - lp.x
        val dy = targetY - lp.y
        if (dx == 0 && dy == 0) return
        // Commit window to target, offset view back, animate to zero (see restackSeparate).
        lp.x = targetX
        lp.y = targetY
        v.translationX = -dx.toFloat()
        v.translationY = -dy.toFloat()
        try {
            wm.updateViewLayout(v, lp)
        } catch (_: Exception) {
            return
        }
        v.animate().cancel()
        v.animate()
            .translationX(0f)
            .translationY(0f)
            .setDuration(180L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                v.translationX = 0f
                v.translationY = 0f
                if (mode == MODE_SEPARATE) {
                    restackSeparate()
                } else if (dockPanel != null) {
                    hidePanel()
                }
            }
            .start()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachGestures(view: View, onTap: () -> Unit) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var longPressed = false

        val longPress = Runnable {
            longPressed = true
            Log.i(TAG, "long-press remove")
            removeBubble(view)
        }

        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Cancel a running snap and commit any visual offset first.
                    v.animate().cancel()
                    val lp = v.layoutParams as? WindowManager.LayoutParams
                    if (lp != null && (v.translationX != 0f || v.translationY != 0f)) {
                        lp.x += v.translationX.toInt()
                        lp.y += v.translationY.toInt()
                        v.translationX = 0f
                        v.translationY = 0f
                        try {
                            wm.updateViewLayout(v, lp)
                        } catch (_: Exception) {
                        }
                    }
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startX = lp?.x ?: 0
                    startY = lp?.y ?: 0
                    moved = false
                    longPressed = false
                    handler.postDelayed(longPress, LONG_PRESS_MS)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!moved && dx * dx + dy * dy > slop.toFloat() * slop) {
                        moved = true
                        handler.removeCallbacks(longPress)
                    }
                    if (moved) {
                        val lp = v.layoutParams as? WindowManager.LayoutParams
                        if (lp != null) {
                            lp.x = startX + dx.toInt()
                            lp.y = startY + dy.toInt()
                            v.translationX = 0f
                            v.translationY = 0f
                            try {
                                wm.updateViewLayout(v, lp)
                            } catch (_: Exception) {
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        when {
                            !moved && !longPressed -> onTap()
                            moved -> snapToEdge(v)
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun removeBubble(v: View) {
        val idx = bubbles.indexOfFirst { it.view == v }
        if (idx >= 0) {
            val b = bubbles.removeAt(idx)
            safeRemove(b.view)
            apps.remove(b.pkg)
            parkedCount = apps.size
            Log.i(TAG, "bubble removed pkg=${b.pkg}")
            if (mode == MODE_SEPARATE) restackSeparate()
            notifyUi()
        } else if (dock?.view == v) {
            Log.i(TAG, "dock removed; stopping service")
            stopSelf()
        }
    }

    // ------------------------------------------------------------ dock & panel

    private fun ensureDock() {
        if (dock != null) return
        // Guard: overlay permission may have been revoked mid-session.
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "overlay permission missing; cannot add dock")
            return
        }
        val dm = resources.displayMetrics
        val margin = (8 * dm.density).toInt()
        val lp = overlayParams(bubbleSizePx, bubbleSizePx)
        lp.x = dm.widthPixels - bubbleSizePx - margin
        lp.y = dm.heightPixels / 2 - bubbleSizePx / 2
        val view = buildBubbleView(null, R.drawable.ic_dock)
        try {
            wm.addView(view, lp)
        } catch (t: Throwable) {
            Log.w(TAG, "dock addView failed: ${t.message}")
            return
        }
        dock = Bubble("", view, lp)
        attachGestures(view) { togglePanel() }
    }

    private fun togglePanel() {
        if (dockPanel != null) hidePanel() else showPanel()
    }

    private fun showPanel() {
        val d = dock ?: return
        if (dockPanel != null) return
        if (apps.isEmpty()) {
            Log.i(TAG, "no apps parked; panel stays hidden")
            return
        }
        // Guard: overlay permission may have been revoked mid-session.
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "overlay permission missing; cannot add panel")
            return
        }
        val dm = resources.displayMetrics
        val density = dm.density
        val item = (44 * density).toInt()
        val pad = (10 * density).toInt()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = getDrawable(R.drawable.bg_panel)
            setPadding(pad, pad, pad, pad)
        }
        apps.forEach { pkg ->
            val child = buildBubbleView(iconFor(pkg) ?: packageManager.defaultActivityIcon)
            val lpv = LinearLayout.LayoutParams(item, item).apply { bottomMargin = pad / 2 }
            panel.addView(child, lpv)
            child.setOnClickListener { launchApp(pkg) }
            child.setOnLongClickListener {
                apps.remove(pkg)
                parkedCount = apps.size
                Log.i(TAG, "panel item removed pkg=$pkg")
                hidePanel()
                showPanel()
                notifyUi()
                true
            }
        }
        val panelWidth = item + pad * 2
        val lp = overlayParams(panelWidth, WindowManager.LayoutParams.WRAP_CONTENT)
        lp.x = (d.params.x - panelWidth - (8 * density).toInt()).coerceAtLeast(0)
        lp.y = d.params.y
        try {
            wm.addView(panel, lp)
        } catch (t: Throwable) {
            Log.w(TAG, "panel addView failed: ${t.message}")
            return
        }
        dockPanel = panel
        Log.i(TAG, "panel shown apps=$apps")
    }

    private fun hidePanel() {
        dockPanel?.let { safeRemove(it) }
        dockPanel = null
    }

    private fun removeDockAndPanel() {
        hidePanel()
        dock?.let { safeRemove(it.view) }
        dock = null
    }

    // ------------------------------------------------------------------ launch

    private fun launchApp(pkg: String) {
        // Guard: bubble/park UI only exists while SYSTEM_ALERT_WINDOW is granted.
        // If it was revoked mid-session, block launches instead of falling through.
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "launch blocked pkg=$pkg reason=overlay_permission_off")
            return
        }
        // Shizuku freeform restore first (bubble tap or dock item tap). A live task
        // is moved to freeform + raised with --activity-reorder-to-front (no cold
        // refresh while ZUI keeps the task alive). Falls back cleanly to a normal
        // launch when Shizuku is stopped or not permitted; the reason
        // (shizuku_not_running / shizuku_not_permitted / shizuku_am_start_exit_N ...)
        // comes from the launcher's lastReason and is logged for debugging.
        if (ShizukuFreeformLauncher.launchFreeform(this, pkg)) return
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        Log.i(
            TAG,
            "launch path=FALLBACK_NORMAL pkg=$pkg reason=${ShizukuFreeformLauncher.lastReason}"
        )
        try {
            startActivity(intent)
        } catch (t: Throwable) {
            Log.w(TAG, "launch failed pkg=$pkg", t)
        }
    }

    // ----------------------------------------------------------------- helpers

    private fun overlayParams(w: Int, h: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w,
            h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun buildBubbleView(icon: Drawable?, resIcon: Int = 0): FrameLayout {
        val density = resources.displayMetrics.density
        val frame = FrameLayout(this)
        frame.background = getDrawable(R.drawable.bg_bubble)
        val iv = ImageView(this)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        if (icon != null) {
            iv.setImageDrawable(icon)
        } else if (resIcon != 0) {
            iv.setImageResource(resIcon)
        }
        val pad = (14 * density).toInt()
        iv.setPadding(pad, pad, pad, pad)
        frame.addView(
            iv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        return frame
    }

    private fun iconFor(pkg: String): Drawable? {
        iconCache[pkg]?.let { return it }
        val d: Drawable? = try {
            packageManager.getLaunchIntentForPackage(pkg)?.let {
                packageManager.getActivityIcon(it)
            }
        } catch (t: Throwable) {
            null
        }
        iconCache[pkg] = d
        return d
    }

    private fun safeRemove(v: View) {
        try {
            wm.removeView(v)
        } catch (_: Exception) {
        }
    }

    /** Pushes a state change (isRunning / parkedCount) to the activity, no polling. */
    private fun notifyUi() {
        handler.post {
            try {
                uiSync?.invoke()
            } catch (_: Throwable) {
            }
        }
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val stopPi = PendingIntent.getService(
            this,
            0,
            Intent(this, BubbleOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val clearPi = PendingIntent.getService(
            this,
            1,
            Intent(this, BubbleOverlayService::class.java).setAction(ACTION_CLEAR_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(stopPi)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_delete),
                    getString(R.string.notif_clear_all),
                    clearPi
                ).build()
            )
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+: the typed overload is required to match the manifest's
            // specialUse declaration; wrapped safely in case an OEM build rejects it.
            try {
                startForeground(
                    NOTIF_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } catch (t: Throwable) {
                Log.w(TAG, "typed startForeground failed (${t.message}); retrying untyped")
                try {
                    startForeground(NOTIF_ID, notification)
                } catch (t2: Throwable) {
                    Log.w(TAG, "startForeground failed entirely: ${t2.message}")
                }
            }
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        bubbles.forEach { safeRemove(it.view) }
        bubbles.clear()
        removeDockAndPanel()
        apps.clear()
        parkedCount = 0
        isRunning = false
        notifyUi()
        Log.i(TAG, "service destroyed")
        super.onDestroy()
    }
}
