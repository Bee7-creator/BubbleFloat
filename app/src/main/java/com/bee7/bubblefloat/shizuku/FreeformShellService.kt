package com.bee7.bubblefloat.shizuku

import android.content.Context
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * Shizuku user service: instantiated inside the Shizuku server process and runs
 * with the server identity (shell via wireless debugging / ADB, or root if the
 * user started Shizuku with root - the app itself never calls root).
 *
 * Follows the official Shizuku 13.1.5 user-service pattern:
 * - extends the AIDL Stub generated from IFreeformShellService.aidl
 *   (generated only when buildFeatures { aidl = true } is set in Gradle);
 * - offers a default constructor (older Shizuku) AND a Context constructor
 *   (Shizuku v13+ UserService reflects on the Context constructor first);
 * - implements the reserved destroy() transaction (16777114) for cleanup;
 * - amStart(...) returns the exact Int exit code of the shell command;
 * - run(...) returns the (bounded) combined stdout+stderr of a shell command,
 *   used for the `dumpsys activity activities` task-id probe.
 */
class FreeformShellService : IFreeformShellService.Stub {

    /** Older Shizuku versions instantiate the service via the default constructor. */
    @Suppress("unused")
    constructor() : super()

    /** Shizuku v13+ UserService tries this Context constructor first. */
    @Suppress("unused")
    constructor(context: Context?) : super()

    override fun destroy() {
        Log.i(TAG, "user service destroy")
        System.exit(0)
    }

    /** Runs a shell command (used for `am start ...` / `am stack move-task ...`); returns the exit code. */
    override fun amStart(command: String): Int {
        Log.i(TAG, "amStart: $command")
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            if (proc.waitFor(10, TimeUnit.SECONDS)) proc.exitValue() else {
                Log.w(TAG, "amStart timed out")
                proc.destroy()
                -2
            }
        } catch (t: Throwable) {
            Log.w(TAG, "amStart failed: ${t.message}")
            -1
        }
    }

    /**
     * Runs a shell command and returns its combined stdout+stderr (bounded at
     * ~64 KB / 2000 lines). Used for the best-effort task-id probe via
     * `dumpsys activity activities`; never throws.
     */
    override fun run(command: String): String {
        Log.i(TAG, "run: $command")
        return try {
            val proc = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val out = StringBuilder()
            val reader = proc.inputStream.bufferedReader()
            var lines = 0
            while (lines < 2000) {
                val line = reader.readLine() ?: break
                if (out.length < 64_000) out.appendLine(line)
                lines++
            }
            if (!proc.waitFor(5, TimeUnit.SECONDS)) {
                Log.w(TAG, "run timed out")
                proc.destroy()
            }
            out.toString()
        } catch (t: Throwable) {
            Log.w(TAG, "run failed: ${t.message}")
            ""
        }
    }

    private companion object {
        private const val TAG = "BubbleFloat"
    }
}
