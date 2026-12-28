package com.bee7.bubblefloat.shizuku

import android.content.Context
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * Shizuku user service: instantiated inside the Shizuku server process and runs
 * with the server identity (shell via wireless debugging / ADB, or root if the
 * user started Shizuku with root - the app itself never calls root).
 *
 * Follows the official Shizuku user-service pattern:
 * - extends the AIDL Stub;
 * - has a default constructor (older Shizuku) and a Context constructor (v13+);
 * - implements the reserved destroy() transaction (16777114) for cleanup.
 */
class FreeformShellService : IFreeformShellService.Stub() {

    /** Shizuku v13+ tries this constructor first. */
    constructor(context: Context?) : this()

    override fun destroy() {
        Log.i(TAG, "user service destroy")
        System.exit(0)
    }

    /** Runs a shell command (used for `am start --windowingMode 5 ...`); returns the exit code. */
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

    private companion object {
        private const val TAG = "BubbleFloat"
    }
}
