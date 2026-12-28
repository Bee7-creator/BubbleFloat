package com.bee7.bubblefloat

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import com.bee7.bubblefloat.shizuku.FreeformShellService
import com.bee7.bubblefloat.shizuku.IFreeformShellService
import rikka.shizuku.Shizuku
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Freeform launcher backed by Shizuku (shell identity, no root).
 *
 * Freeform launch = `am start --user 0 --windowingMode 5 -n <activity>` executed
 * through a Shizuku user service (note: `Shizuku.newProcess` is private in API
 * 13.1.5, so the AIDL user service is the supported way to run shell commands).
 * Falls back cleanly (returns false) when Shizuku is not installed, not running,
 * or not permitted, so callers can do a normal launch; [lastReason] always holds
 * the why, so callers can log `reason=...` on every fallback.
 */
object ShizukuFreeformLauncher {

    private const val TAG = "BubbleFloat"

    const val REQUEST_CODE = 4271
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val FREEFORM_WINDOWING_MODE = 5 // ActivityManager.WINDOWING_MODE_FREEFORM

    enum class Status { READY, NOT_PERMITTED, NOT_RUNNING }

    private const val BIND_WAIT_MS = 1500L
    private const val COMMAND_TIMEOUT_S = 5L

    @Volatile
    private var service: IFreeformShellService? = null

    @Volatile
    private var latch = CountDownLatch(1)

    @Volatile
    private var bindAttempted = false

    /**
     * Why the last launchFreeform() call did not take the Shizuku path (or
     * "shizuku_ok" when it did). Read by callers to log reason=... on fallbacks.
     */
    @Volatile
    var lastReason: String = "shizuku_unavailable"
        private set

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "BubbleFloatShizuku").apply { isDaemon = true }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            Log.i(TAG, "shizuku user service connected")
            service = IFreeformShellService.Stub.asInterface(binder)
            latch.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            Log.w(TAG, "shizuku user service disconnected")
            service = null
            latch = CountDownLatch(1)
        }
    }

    /** Current Shizuku state as seen from this app. Never throws. */
    fun status(context: Context): Status {
        val installed = try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: Throwable) {
            false
        }
        if (!installed) return Status.NOT_RUNNING
        return try {
            if (!Shizuku.pingBinder()) Status.NOT_RUNNING
            else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) Status.READY
            else Status.NOT_PERMITTED
        } catch (t: Throwable) {
            Log.w(TAG, "shizuku status check failed: ${t.message}")
            Status.NOT_RUNNING
        }
    }

    /** Shows the Shizuku authorization dialog; result arrives via the listener. */
    fun requestPermission() {
        try {
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (t: Throwable) {
            Log.w(TAG, "shizuku requestPermission failed: ${t.message}")
        }
    }

    /** Binds the user service once; waits up to [BIND_WAIT_MS] for the first connect. */
    private fun obtainService(context: Context): IFreeformShellService? {
        // Plain local read instead of `service?.let { return it }`: no non-local
        // return inside a lambda and no `it` ambiguity.
        val existing = service
        if (existing != null) return existing
        if (!bindAttempted) {
            bindAttempted = true
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, FreeformShellService::class.java.name)
            )
                .daemon(false)
                .processNameSuffix("freeform_shell")
                .debuggable(false)
                .version(1)
            try {
                Shizuku.bindUserService(args, connection)
            } catch (t: Throwable) {
                Log.w(TAG, "bindUserService failed: ${t.message}")
                bindAttempted = false
                return null
            }
        }
        return if (latch.await(BIND_WAIT_MS, TimeUnit.MILLISECONDS)) service else null
    }

    /**
     * Launches [pkg] in a real freeform window via the Shizuku server.
     * Returns false (and lets the caller fall back) when Shizuku is unavailable,
     * not permitted, or the shell `am start` failed; [lastReason] says which.
     */
    fun launchFreeform(context: Context, pkg: String): Boolean {
        val st = status(context)
        if (st != Status.READY) {
            lastReason = "shizuku_${st.name.lowercase()}"
            return false
        }
        val comp = context.packageManager.getLaunchIntentForPackage(pkg)?.component
        if (comp == null) {
            lastReason = "shizuku_no_launch_intent"
            return false
        }
        val svc = obtainService(context)
        if (svc == null) {
            lastReason = "shizuku_bind_failed"
            return false
        }
        val cmd = "am start --user 0 --windowingMode $FREEFORM_WINDOWING_MODE -n ${comp.flattenToString()}"
        return try {
            // amStart() is an AIDL method returning Int; Callable<Int> keeps the
            // future's value typed as Int so the check below is a real Int
            // comparison (exit == 0), never a Unit == Int mismatch.
            val exitCode: Int = executor
                .submit(Callable<Int> { svc.amStart(cmd) })
                .get(COMMAND_TIMEOUT_S, TimeUnit.SECONDS)
            if (exitCode == 0) {
                lastReason = "shizuku_ok"
                Log.i(TAG, "launch path=SHIZUKU_FREEFORM pkg=$pkg")
                true
            } else {
                lastReason = "shizuku_am_start_exit_$exitCode"
                Log.w(TAG, "shizuku am start exit=$exitCode")
                false
            }
        } catch (t: Throwable) {
            lastReason = "shizuku_binder_error"
            Log.w(TAG, "shizuku freeform launch failed: ${t.message}")
            false
        }
    }
}
