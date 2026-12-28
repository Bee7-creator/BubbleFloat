# BubbleFloat — Handoff (credit-limit tracker)

## Current Goal
Android tablet overlay "bubble" app (Kotlin, minSdk 26, targetSdk 35) for parking running apps
as draggable floating bubbles. Bubbles spawn lower on the right edge; tapping a bubble or a
dock/panel item now launches the app in a REAL freeform window via Shizuku (shell identity,
no root). Next step: on-device verification of the Shizuku freeform flow on the Lenovo Idea
Tab Pro (incl. green GitHub Actions build).

Scope constraints (updated this step): AccessibilityService, direct root calls, background
polling, UPI/banking hooks, extra dashboards and CI workflow changes remain banned. Shizuku
was explicitly authorized by the owner for this step (freeform launches via shell identity).

## Completed Files / Commits
- Commit 1 (`616b191`): `HANDOFF.md` — initializes `main` in the previously empty repo.
- Commit 2 (`627800e`): prototype source, one commit — build files, manifest, MainActivity
  (overlay-permission button, start/stop toggle, SEPARATE/SINGLE_DOCK selector, spawn test
  bubbles), BubbleOverlayService (TYPE_APPLICATION_OVERLAY windows, drag + edge snap,
  dock + quick-pick panel, long-press remove), resources.
- Commit 3 (`afb3c87`): Android 14/15 FGS specialUse crash fix + status indicator
  (startForeground typed overload, addView overlay-permission guards, parkedCount counter).
- Commit 4 (`72c3a35`): dashboard polish — edge-to-edge top insets, live-synced Start/Stop +
  parked count (service callback, no polling), Material 3 spacing, visible build badge,
  "manual parks" note, lower spawn (~22% screen height, min 96dp), Clear all bubbles
  (dashboard button + notification action). versionCode 2 / 0.2.0-parking-build2.
- Commit 5 (`7b49ab6e675d6344ff2f839d068750e73fb65cc3`): **Shizuku freeform launch**
  - Gradle: `dev.rikka.shizuku:api:13.1.5` + `dev.rikka.shizuku:provider:13.1.5` (latest 13.x);
    versionCode 3, versionName `0.3.0-shizuku-build3`, BUILD_TAG `bf-shizuku-2026-12-28`.
  - Manifest: `moe.shizuku.manager.permission.API_V23` permission; `rikka.shizuku.ShizukuProvider`
    registered as `${applicationId}.shizuku` (exported, API_V23-guarded, multiprocess=false);
    `<queries>` for Shizuku/Sui packages and the `rikka.shizuku.provider` provider — BubbleFloat
    appears in Shizuku → Authorized applications.
  - `app/src/main/aidl/com/bee7/bubblefloat/shizuku/IFreeformShellService.aidl`:
    `int amStart(String command) = 1;` plus the reserved `void destroy() = 16777114;`.
  - `app/src/main/java/com/bee7/bubblefloat/shizuku/FreeformShellService.kt`: Shizuku user
    service (Stub subclass, default + Context constructors) that executes
    `am start --user 0 --windowingMode 5 -n <component>` with the server identity and returns
    the exit code. NOTE: `Shizuku.newProcess` is PRIVATE in API 13.1.5 — the user-service
    AIDL above is the supported way to run shell commands.
  - `app/src/main/java/com/bee7/bubblefloat/ShizukuFreeformLauncher.kt`: status detection
    (`Ready / Not permitted / Not running`), `Shizuku.requestPermission(...)` with
    `OnRequestPermissionResultListener`, `bindUserService` with bounded await, and
    `launchFreeform()` logging `launch path=SHIZUKU_FREEFORM` under tag `BubbleFloat`.
  - MainActivity: one-tap "Request Shizuku access" button + live `Shizuku: Ready / Not
    permitted / Not running` status line (button opens the Shizuku app when the server is
    not running, shows the permission dialog when not yet authorized). No other layout
    redesign; Shizuku permission result listener registered in onStart/onStop.
  - BubbleOverlayService: bubble taps AND dock/panel item taps route through
    `ShizukuFreeformLauncher.launchFreeform()`; clean fallback to normal `startActivity`
    (logged `launch path=FALLBACK_NORMAL`) when Shizuku is stopped or denied. The old
    reflection-guarded `setLaunchBounds` attempt was removed (superseded by Shizuku).
  - No AccessibilityService, no root calls from the app, no polling, no UPI hooks;
    `.github/workflows/android-debug.yml` was NOT touched.
- Commit 6 (this fix commit — hash assigned on push): **Fix `:app:compileDebugKotlin`**
  - Root cause: commit 7b49ab6 added `IFreeformShellService.aidl` but did NOT enable the AIDL
    build feature, so the stub class was never generated and Kotlin compilation of
    `FreeformShellService.kt` / `ShizukuFreeformLauncher.kt` failed with unresolved
    `IFreeformShellService` references (CI run 52228221237 failed at "Assemble debug APK").
  - `app/build.gradle.kts`: `buildFeatures { aidl = true }` added next to `buildConfig = true`.
  - `FreeformShellService.kt`: explicit Stub extension with BOTH constructors required by the
    Shizuku 13.1.5 UserService pattern — default constructor (older Shizuku) and Context
    constructor (v13+); exact AIDL signatures kept: `destroy(): Unit` and
    `amStart(command: String): Int` (returns the shell exit code).
  - `ShizukuFreeformLauncher.kt`: `obtainService()` no longer uses a non-local `return` inside
    a lambda with an `it` reference (plain local read of the @Volatile field); the binder call
    is submitted as `Callable<Int>` with an explicitly typed `exitCode: Int`, so the success
    check is a real `Int == 0` comparison instead of a `Unit == Int` mismatch.
  - Incomplete-push check requested in the handoff: **commit 7b49ab6 is fully present on
    `main` — all 10 files verified** (HANDOFF.md, app/build.gradle.kts,
    app/src/main/AndroidManifest.xml, app/src/main/aidl/com/bee7/bubblefloat/shizuku/
    IFreeformShellService.aidl, BubbleOverlayService.kt, MainActivity.kt,
    ShizukuFreeformLauncher.kt, shizuku/FreeformShellService.kt, activity_main.xml,
    strings.xml). The push was NOT half-done; only the Gradle AIDL flag was missing.

## Remaining Steps
- CI: wait for the fix commit's GitHub Actions build to turn green (`assembleDebug`), then
  install the `0.3.0-shizuku-build3` APK (versionCode 3 > 2).
- On-device (Lenovo Idea Tab Pro) Shizuku verification:
  1. Start Shizuku (wireless debugging), open Shizuku → Authorized applications → toggle
     BubbleFloat ON (API_V23 grant).
  2. Open BubbleFloat → status line shows `Shizuku: Ready` (if it shows "Not permitted",
     tap "Request Shizuku access"; if Shizuku is stopped the button opens the Shizuku app).
  3. Start bubble service, "Spawn Test Bubbles", tap a bubble → it must open in a FLOATING
     window instead of full screen (Logcat `BubbleFloat`: `launch path=SHIZUKU_FREEFORM`).
  4. Stop Shizuku and tap a bubble again → normal full-screen launch with
     `launch path=FALLBACK_NORMAL`, no crash.
- Task-minimize: add a minimize/restore affordance so a launched freeform task can be
  re-parked into its bubble (e.g., small minimize overlay button or double-tap gesture).
- Recents tracking: keep the parked list in sync with launched freeform tasks — event-driven
  via tap actions only (no background polling).
- Optional follow-up: sized freeform launch bounds via an IActivityTaskManager binder call
  if the default `--windowingMode 5` sizing is unsuitable on the tablet.

## Known Blockers
- No Gradle wrapper committed (binary JAR cannot be pushed via the GitHub API); CI workflow
  and Android Studio handle builds.
- The Shizuku user service needs a running Shizuku server; if the server dies mid-session
  the launcher falls back to normal launches automatically (logged), never crashes.
- Freeform support still depends on the OEM build; `--windowingMode 5` is forced regardless
  of the developer "freeform windows" setting, but some OEM builds may still refuse it.
- History note: the FIRST Shizuku build (run 52228221237 on 7b49ab6) was red — missing
  `buildFeatures { aidl = true }` (fixed in commit 6). Verify the fix run is green before
  installing an APK.
- On-device verification for this commit is pending; report crashes with Logcat output
  (tag `BubbleFloat`) for a follow-up patch.

## Exact Resume Command
```
git clone https://github.com/Bee7-creator/BubbleFloat.git && cd BubbleFloat && gradle wrapper --gradle-version 8.7 && ./gradlew :app:assembleDebug
```