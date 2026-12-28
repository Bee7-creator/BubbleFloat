package com.bee7.bubblefloat

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var modeGroup: RadioGroup
    private lateinit var permBtn: Button
    private lateinit var toggleBtn: Button
    private lateinit var spawnBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        modeGroup = findViewById(R.id.modeGroup)
        permBtn = findViewById(R.id.btnOverlayPermission)
        toggleBtn = findViewById(R.id.btnToggleService)
        spawnBtn = findViewById(R.id.btnSpawn)

        permBtn.setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }

        toggleBtn.setOnClickListener {
            val willRun = !BubbleOverlayService.isRunning
            if (willRun) {
                startForegroundService(
                    serviceIntent(BubbleOverlayService.ACTION_START)
                        .putExtra(BubbleOverlayService.EXTRA_MODE, currentMode())
                )
            } else {
                startService(serviceIntent(BubbleOverlayService.ACTION_STOP))
            }
            toggleBtn.text =
                getString(if (willRun) R.string.stop_service else R.string.start_service)
        }

        spawnBtn.setOnClickListener {
            val pkgs = firstLaunchableApps(TEST_BUBBLE_COUNT)
            if (pkgs.isEmpty()) {
                Toast.makeText(this, R.string.no_apps_found, Toast.LENGTH_SHORT).show()
            } else {
                startForegroundService(
                    serviceIntent(BubbleOverlayService.ACTION_SPAWN)
                        .putStringArrayListExtra(
                            BubbleOverlayService.EXTRA_PACKAGES,
                            ArrayList(pkgs)
                        )
                )
            }
        }

        modeGroup.setOnCheckedChangeListener { _, _ ->
            if (BubbleOverlayService.isRunning) {
                startForegroundService(
                    serviceIntent(BubbleOverlayService.ACTION_SET_MODE)
                        .putExtra(BubbleOverlayService.EXTRA_MODE, currentMode())
                )
            }
        }

        refreshUi()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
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
        toggleBtn.text =
            if (BubbleOverlayService.isRunning) getString(R.string.stop_service)
            else getString(R.string.start_service)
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
        const val TEST_BUBBLE_COUNT = 3
    }
}
