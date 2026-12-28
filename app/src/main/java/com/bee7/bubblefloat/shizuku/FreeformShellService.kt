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
 * - amStart(...) returns the exact Int exit code of the shell command.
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
