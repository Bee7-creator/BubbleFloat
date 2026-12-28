package com.bee7.bubblefloat

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import rikka.shizuku.Shizuku

/**
 * aShell-You-inspired low-credit dashboard: dark Material 3 cards, small build
 * badge pill, live status chips for Overlay + Shizuku, service controls.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var modeGroup: RadioGroup
    private lateinit var permBtn: Button
    private lateinit var shizukuBtn: Button
    private lateinit var toggleBtn: Button
    private lateinit var spawnBtn: Button
    private lateinit var clearBtn: Button
    private lateinit var statusLine: TextView
    private lateinit var overlayChip: TextView
    private lateinit var shizukuChip: TextView
    private lateinit var buildBadge: TextView

    /** Shizuku permission dialog result -> refresh the Shizuku chip live. */
    private val shizukuPermListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == ShizukuFreeformLauncher.REQUEST_CODE) {
                Log.i(TAG, "shizuku permission grantResult=$grantResult")
                runOnUiThread { refreshChips() }
            }
        }

    /**
     * Shizuku server binder received (e.g. the user just started the daemon via
     * wireless debugging) -> refresh the Shizuku chip live, no polling.
     */
    private val shizukuBinderListener = Shizuku.OnBinderReceivedListener {
        Log.i(TAG, "shizuku binder received")
        runOnUiThread { refreshChips() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Edge-to-edge: draw behind the system bars and pad the root with the real
        // top inset so the header is never clipped by the status bar.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setContentView(R.layout.activity_main)

        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        modeGroup = findViewById(R.id.modeGroup)
        permBtn = findViewById(R.id.btnOverlayPermission)
        shizukuBtn = findViewById(R.id.btnShizuku)
        toggleBtn = findViewById(R.id.btnToggleService)
        spawnBtn = findViewById(R.id.btnSpawn)
        clearBtn = findViewById(R.id.btnClearAll)
        statusLine = findViewById(R.id.statusLine)
        overlayChip = findViewById(R.id.overlayChip)
        shizukuChip = findViewById(R.id.shizukuChip)
        buildBadge = findViewById(R.id.buildBadge)

        // Small build badge pill: every APK reports its own version + build tag.
        buildBadge.text = getString(
            R.string.build_badge,
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?",
            BuildConfig.BUILD_TAG
        )

        permBtn.setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }

        shizukuBtn.setOnClickListener {
            when (ShizukuFreeformLauncher.status(this)) {
                ShizukuFreeformLauncher.Status.READY ->
                    Toast.makeText(this, R.string.chip_ready, Toast.LENGTH_SHORT).show()
                ShizukuFreeformLauncher.Status.NOT_PERMITTED ->
                    ShizukuFreeformLauncher.requestPermission()
                ShizukuFreeformLauncher.Status.NOT_RUNNING -> openShizukuApp()
            }
            refreshChips()
        }

        toggleBtn.setOnClickListener {
            val willRun = !BubbleOverlayService.isRunning
            if (willRun) {
                try {
                    startForegroundService(
                        serviceIntent(BubbleOverlayService.ACTION_START)
                            .putExtra(BubbleOverlayService.EXTRA_MODE, currentMode())
                    )
                    Toast.makeText(
                        this,
                        getString(R.string.toast_started, BubbleOverlayService.parkedCount),
                        Toast.LENGTH_SHORT
                    ).show()
                } catch (t: Throwable) {
                    Log.e(TAG, "startForegroundService failed", t)
                    Toast.makeText(this, "Start failed: ${t.message}", Toast.LENGTH_LONG).show()
                }
            } else {
                try {
                    startService(serviceIntent(BubbleOverlayService.ACTION_STOP))
                } catch (t: Throwable) {
                    Log.e(TAG, "stop failed", t)
                    Toast.makeText(this, "Stop failed: ${t.message}", Toast.LENGTH_LONG).show()
                }
            }
            toggleBtn.text =
                getString(if (willRun) R.string.stop_service else R.string.start_service)
            refreshUi()
        }

        spawnBtn.setOnClickListener {
            val pkgs = firstLaunchableApps(TEST_BUBBLE_COUNT)
            if (pkgs.isEmpty()) {
                Toast.makeText(this, R.string.no_apps_found, Toast.LENGTH_SHORT).show()
            } else {
                try {
                    startForegroundService(
                        serviceIntent(BubbleOverlayService.ACTION_SPAWN)
                            .putStringArrayListExtra(
                                BubbleOverlayService.EXTRA_PACKAGES,
                                ArrayList(pkgs)
                            )
                    )
                    Toast.makeText(
                        this,
                        getString(R.string.toast_spawned, pkgs.size),
                        Toast.LENGTH_SHORT
                    ).show()
                } catch (t: Throwable) {
                    Log.e(TAG, "spawn failed", t)
                    Toast.makeText(this, "Spawn failed: ${t.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        clearBtn.setOnClickListener {
            try {
                startService(serviceIntent(BubbleOverlayService.ACTION_CLEAR_ALL))
                Toast.makeText(this, R.string.toast_cleared, Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                Log.e(TAG, "clear all failed", t)
                Toast.makeText(this, "Clear failed: ${t.message}", Toast.LENGTH_LONG).show()
            }
        }

        modeGroup.setOnCheckedChangeListener { _, _ ->
            if (BubbleOverlayService.isRunning) {
                try {
                    startForegroundService(
                        serviceIntent(BubbleOverlayService.ACTION_SET_MODE)
                            .putExtra(BubbleOverlayService.EXTRA_MODE, currentMode())
                    )
                } catch (t: Throwable) {
                    Log.e(TAG, "set mode failed", t)
                }
            }
        }

        refreshChips()
        refreshUi()
    }

    override fun onStart() {
        super.onStart()
        // Live Shizuku sync: the chip flips the moment the daemon binder appears
        // (addBinderReceivedListener) or the permission dialog is answered.
        try {
            Shizuku.addBinderReceivedListener(shizukuBinderListener)
        } catch (t: Throwable) {
            Log.w(TAG, "addBinderReceivedListener failed: ${t.message}")
        }
        try {
            Shizuku.addRequestPermissionResultListener(shizukuPermListener)
        } catch (_: Throwable) {
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            Shizuku.removeBinderReceivedListener(shizukuBinderListener)
        } catch (_: Throwable) {
        }
        try {
            Shizuku.removeRequestPermissionResultListener(shizukuPermListener)
        } catch (_: Throwable) {
        }
    }

    override fun onResume() {
        super.onResume()
        // Keep Start/Stop + parked count synced without polling: the service pushes
        // this callback whenever isRunning / parkedCount changes.
        BubbleOverlayService.uiSync = { runOnUiThread { refreshUi() } }
        refreshChips()
        refreshUi()
    }

    override fun onPause() {
        super.onPause()
        BubbleOverlayService.uiSync = null
    }

    /** Refreshes both status chips: Overlay (canDrawOverlays) + Shizuku daemon state. */
    private fun refreshChips() {
        val overlayGranted = Settings.canDrawOverlays(this)
        styleChip(
            overlayChip,
            getString(if (overlayGranted) R.string.chip_ready else R.string.chip_not_permitted),
            if (overlayGranted) getColor(R.color.chip_ready) else getColor(R.color.chip_warn)
        )
        val shizukuState = ShizukuFreeformLauncher.status(this)
        styleChip(
            shizukuChip,
            getString(
                when (shizukuState) {
                    ShizukuFreeformLauncher.Status.READY -> R.string.chip_ready
                    ShizukuFreeformLauncher.Status.NOT_PERMITTED -> R.string.chip_not_permitted
                    ShizukuFreeformLauncher.Status.NOT_RUNNING -> R.string.chip_not_running
                }
            ),
            when (shizukuState) {
                ShizukuFreeformLauncher.Status.READY -> getColor(R.color.chip_ready)
                ShizukuFreeformLauncher.Status.NOT_PERMITTED -> getColor(R.color.chip_warn)
                ShizukuFreeformLauncher.Status.NOT_RUNNING -> getColor(R.color.chip_off)
            }
        )
    }

    /** Pill tint + text for a status chip (no animations, no extra views). */
    private fun styleChip(chip: TextView, text: String, bgColor: Int) {
        chip.text = text
        chip.backgroundTintList = ColorStateList.valueOf(bgColor)
        chip.setTextColor(Color.WHITE)
    }

    private fun openShizukuApp() {
        val intent = packageManager.getLaunchIntentForPackage(ShizukuFreeformLauncher.SHIZUKU_PACKAGE)
        if (intent != null) {
            try {
                startActivity(intent)
            } catch (t: Throwable) {
                Log.w(TAG, "open shizuku failed", t)
            }
        } else {
            Toast.makeText(this, R.string.shizuku_not_installed, Toast.LENGTH_LONG).show()
        }
    }

    private fun currentMode(): String =
        if (findViewById<RadioButton>(R.id.rbSingleDock).isChecked) {
            BubbleOverlayService.MODE_SINGLE_DOCK
        } else {
            BubbleOverlayService.MODE_SEPARATE
        }

    private fun serviceIntent(action: String): Intent =
        Intent(this, BubbleOverlayService::class.java).setAction(action)

    private fun refreshUi() {
        val granted = Settings.canDrawOverlays(this)
        permBtn.isEnabled = !granted
        toggleBtn.isEnabled = granted
        spawnBtn.isEnabled = granted
        clearBtn.isEnabled = BubbleOverlayService.isRunning && BubbleOverlayService.parkedCount > 0
        toggleBtn.text =
            if (BubbleOverlayService.isRunning) getString(R.string.stop_service)
            else getString(R.string.start_service)
        statusLine.text =
            if (BubbleOverlayService.isRunning) {
                getString(R.string.status_running, BubbleOverlayService.parkedCount)
            } else {
                getString(R.string.status_stopped)
            }
    }

    /** First [count] non-system launchable apps, used as test bubble targets. */
    private fun firstLaunchableApps(count: Int): List<String> {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(query, 0)
            .filter { (it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
            .map { it.activityInfo.packageName }
            .filter { it != packageName }
            .distinct()
            .take(count)
    }

    private companion object {
        private const val TAG = "BubbleFloat"
        const val TEST_BUBBLE_COUNT = 3
    }
}
