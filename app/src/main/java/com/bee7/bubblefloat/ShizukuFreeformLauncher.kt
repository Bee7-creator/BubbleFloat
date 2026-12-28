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
 * Freeform restore = best-effort `dumpsys activity activities` task-id probe,
 * then `am stack move-task <id> 5 true` (keeps the live task, no restart), then
 * `am start --activity-reorder-to-front --windowingMode 5 -n <activity>` (raises
 * the existing instance without recreating it while ZUI keeps the task alive).
 * All executed through a Shizuku user service (`Shizuku.newProcess` is private
 * in API 13.1.5, so the AIDL user service is the supported way to run shell
 * commands). Falls back cleanly (returns false) when Shizuku is not installed,
 * not running, or not permitted, so callers can do a normal launch; [lastReason]
 * always holds the why, so callers can log `reason=...` on every fallback.
 */
object ShizukuFreeformLauncher {

    private const val TAG = "BubbleFloat"

    const val REQUEST_CODE = 4271
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val FREEFORM_WINDOWING_MODE = 5 // ActivityManager.WINDOWING_MODE_FREEFORM

    enum class Status { READY, NOT_PERMITTED, NOT_RUNNING }

    private const val BIND_WAIT_MS = 1500L
    private const val COMMAND_TIMEOUT_S = 6L
    private const val DUMP_TIMEOUT_S = 8L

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

    /**
     * Current Shizuku state as seen from this app. Every Shizuku call is guarded
     * behind Shizuku.pingBinder(), so checkSelfPermission() can never throw when
     * the daemon binder is unbound/dead. The package-visibility probe is used
     * only for the reason string, never to gate the status (it masked a bound
     * daemon before and left the dashboard stuck on "Not running").
     * Logs exact diagnostics: `shizuku status binder=... perm=... installed=... reason=...`.
     *
     * 0.03 note: binder=false with a running server means the server never
     * DELIVERED the binder to this process (it pushes at process start via its
     * process/uid observers; a ZUI warm reopen keeps the old process alive), so
     * an explicit recovery hint is logged with the deterministic fix.
     */
    fun status(context: Context): Status {
        val installed = try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: Throwable) {
            false
        }
        val binder: Boolean = try {
            Shizuku.pingBinder()
        } catch (t: Throwable) {
            Log.w(TAG, "shizuku pingBinder threw: ${t.message}")
            false
        }
        val perm: Boolean = if (binder) {
            try {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            } catch (t: Throwable) {
                Log.w(TAG, "shizuku checkSelfPermission threw: ${t.message}")
                false
            }
        } else {
            false
        }
        val reason = when {
            !installed -> "shizuku_app_missing"
            !binder -> "binder_not_bound_or_dead"
            !perm -> "permission_not_granted"
            else -> "ok"
        }
        val st = when {
            !binder -> Status.NOT_RUNNING
            !perm -> Status.NOT_PERMITTED
            else -> Status.READY
        }
        Log.i(TAG, "shizuku status binder=$binder perm=$perm installed=$installed reason=$reason")
        if (!binder && installed) {
            Log.w(
                TAG,
                "shizuku recovery hint=binder_never_delivered " +
                    "fix=server_pushes_binder_at_process_start; force_stop BubbleFloat " +
                    "and reopen, or use Restart process (Shizuku button, second tap)"
            )
        }
        lastReason = when (st) {
            Status.READY -> "shizuku_ok"
            Status.NOT_PERMITTED -> "shizuku_not_permitted"
            Status.NOT_RUNNING -> "shizuku_not_running"
        }
        return st
    }

    /** Shows the Shizuku authorization dialog; result arrives via the listener. */
    fun requestPermission() {
        val binder = try {
            Shizuku.pingBinder()
        } catch (t: Throwable) {
            Log.w(TAG, "shizuku pingBinder threw: ${t.message}")
            false
        }
        if (!binder) {
            Log.w(TAG, "shizuku requestPermission skipped reason=binder_not_bound_or_dead")
            return
        }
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
                // version 2: AIDL gained String run(String) = 2; Shizuku restarts
                // the user service process when the version differs from the last
                // bind, so the running instance always has the run() method.
                .version(2)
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
     * Restores/launches [pkg] in a real freeform window via the Shizuku server.
     * A still-alive task is moved into freeform mode and raised WITHOUT a restart
     * (no cold refresh); with no live task it is a plain freeform start.
     * Returns false (and lets the caller fall back) when Shizuku is unavailable,
     * not permitted, or the shell command failed; [lastReason] says which.
     */
    fun launchFreeform(context: Context, pkg: String): Boolean {
        val st = status(context)
        if (st != Status.READY) {
            // lastReason already set by status() (shizuku_not_running / not_permitted).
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
        return try {
            // 1) Best-effort probe for a still-alive task: the ActivityRecord lines
            //    of `dumpsys activity activities` carry the task id as t<id>;
            //    parse the last match. Any failure -> -1 and we just freeform-start.
            val taskId = probeTaskId(svc, pkg)
            // 2) Live task found: move it into freeform windowing mode without
            //    restarting it. If a ZUI build rejects the move-task syntax, that
            //    only yields a non-zero exit code and is logged and ignored.
            if (taskId > 0) {
                val mv = execShellExit(svc, "am stack move-task $taskId $FREEFORM_WINDOWING_MODE true")
                Log.i(TAG, "restore move-task id=$taskId exit=$mv")
            }
            // 3) Raise the existing instance to the front in freeform mode.
            //    --activity-reorder-to-front does NOT recreate a live activity,
            //    so ZUI-kept tasks keep their state (no cold refresh).
            val cmd = "am start --user 0 --windowingMode $FREEFORM_WINDOWING_MODE " +
                "--activity-reorder-to-front -n ${comp.flattenToString()}"
            val exit: Int = executor
                .submit(Callable<Int> { svc.amStart(cmd) })
                .get(COMMAND_TIMEOUT_S, TimeUnit.SECONDS)
            if (exit == 0) {
                lastReason = "shizuku_ok"
                Log.i(
                    TAG,
                    "launch path=SHIZUKU_FREEFORM pkg=$pkg taskId=$taskId " +
                        "restore=${if (taskId > 0) "existing_task" else "new_task"}"
                )
                true
            } else {
                lastReason = "shizuku_am_start_exit_$exit"
                Log.w(TAG, "shizuku am start exit=$exit pkg=$pkg")
                false
            }
        } catch (t: Throwable) {
            lastReason = "shizuku_binder_error"
            Log.w(TAG, "shizuku freeform launch failed: ${t.message}")
            false
        }
    }

    /** Runs a shell command for its exit code; never throws (errors logged, -1). */
    private fun execShellExit(svc: IFreeformShellService, cmd: String): Int = try {
        executor
            .submit(Callable<Int> { svc.amStart(cmd) })
            .get(COMMAND_TIMEOUT_S, TimeUnit.SECONDS)
    } catch (t: Throwable) {
        Log.w(TAG, "shizuku exec failed ($cmd): ${t.message}")
        -1
    }

    /** Best-effort task-id probe via dumpsys; -1 when nothing is found or it fails. */
    private fun probeTaskId(svc: IFreeformShellService, pkg: String): Int {
        return try {
            val out: String = executor
                .submit(
                    Callable<String> {
                        svc.run("dumpsys activity activities | grep -F \"$pkg\" | tail -n 5")
                    }
                )
                .get(DUMP_TIMEOUT_S, TimeUnit.SECONDS)
            val ids = Regex("\\bt(\\d+)")
                .findAll(out)
                .map { it.groupValues[1].toInt() }
                .toList()
            ids.lastOrNull() ?: -1
        } catch (t: Throwable) {
            Log.w(TAG, "task probe failed: ${t.message}")
            -1
        }
    }
}
