# BubbleFloat — Handoff (credit-limit tracker)

## Current Goal
Android tablet overlay "bubble" app (Kotlin, minSdk 26, targetSdk 35) for parking running apps
as draggable floating bubbles. Version sequence was reset to **0.01** with an aShell-You-inspired
dark Material 3 dashboard and live Overlay/Shizuku state chips. Next step: on-device verification
of the 0.01 build on the Lenovo Idea Tab Pro (green CI APK, chip/daemon sync, Spawn/Clear All).

Scope constraints: AccessibilityService, direct root calls, background polling, UPI/banking hooks,
and CI workflow changes remain banned. Shizuku stays authorized (freeform launches via shell
identity, no root).

## Version sequence (reset this step)
- versionName restarts at **0.01**; next bumps are 0.02, 0.03, ... until the owner bumps again.
- versionCode is **4** (kept monotonic: Android refuses to install a lower versionCode over an
  existing install, so 4 > 3 lets the 0.01 APK install straight over 0.3.0-shizuku-build3 without
  an uninstall).
- BUILD_TAG `bf-0.01-reset-2026-12-28`.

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
- Commit 5 (`7b49ab6`): **Shizuku freeform launch**
  - Gradle: `dev.rikka.shizuku:api:13.1.5` + `dev.rikka.shizuku:provider:13.1.5`;
    Manifest: `moe.shizuku.manager.permission.API_V23` permission, `rikka.shizuku.ShizukuProvider`
    registered as `${applicationId}.shizuku` (API_V23-guarded), `<queries>` for Shizuku/Sui —
    BubbleFloat appears in Shizuku → Authorized applications.
  - `IFreeformShellService.aidl` (`int amStart(String command) = 1;` + reserved
    `void destroy() = 16777114;`) and `FreeformShellService.kt` (Shizuku user service, shell
    identity) executing `am start --user 0 --windowingMode 5 -n <component>`.
  - `ShizukuFreeformLauncher.kt`: status detection, requestPermission, bindUserService with
    bounded await, clean fallback; logs `launch path=SHIZUKU_FREEFORM` vs `FALLBACK_NORMAL`.
  - MainActivity: "Request Shizuku access" button + status line; BubbleOverlayService routes
    bubble and dock/panel taps through the launcher.
- Commit 6 (`263cdb1`): fix `:app:compileDebugKotlin` — enable `buildFeatures { aidl = true }`
  (commit 7b49ab6 added the AIDL file without the flag, CI run 52228221237 was red);
  harden FreeformShellService constructors and the Callable<Int> exit-code check.
- Commit 7 (this commit — hash assigned on push): **0.01 sequence reset + aShell-You-style
  dashboard + state-sync fixes**
  - `app/build.gradle.kts`: versionCode 4, versionName `0.01`, BUILD_TAG
    `bf-0.01-reset-2026-12-28`; the 0.01 sequence (next 0.02, 0.03, ...) is logged here.
  - `themes.xml` → `Theme.Material3.Dark.NoActionBar`; `colors.xml` dark palette
    (card_dark / text_bright / text_dim / chip_ready / chip_warn / chip_off); new
    `drawable/bg_chip.xml` pill; `activity_main.xml`: low-credit aShell-You-inspired dark
    Material 3 look — full-dark theme, two rounded cards ("Status & permissions",
    "Service"), small build badge pill `build 0.01 · bf-0.01-reset-2026-12-28`, status
    chips for Overlay and Shizuku (`• Ready` / `• Not permitted` / `• Not running`),
    Start/Stop + parked count, Spawn Test Bubbles, Clear All. Top insets still applied to
    the root from MainActivity. No custom shape animations, no extra sections, no workflow
    edits.
  - MainActivity: live Shizuku + overlay state sync — `Shizuku.addBinderReceivedListener`
    (registered onStart, removed onStop) refreshes the Shizuku chip the moment the daemon
    binder appears; `Shizuku.OnRequestPermissionResultListener` refreshes after the grant
    dialog; chip state itself comes from `Shizuku.pingBinder()` +
    `Shizuku.checkSelfPermission()` via `ShizukuFreeformLauncher.status()`; the Overlay
    chip tracks `Settings.canDrawOverlays` and refreshes onResume/onPause of the settings
    screen. Service `uiSync` callback keeps Start/Stop + parked count live (unchanged).
  - `ShizukuFreeformLauncher`: new `lastReason` records why a freeform attempt did not take
    the Shizuku path: `shizuku_not_running` / `shizuku_not_permitted` /
    `shizuku_no_launch_intent` / `shizuku_bind_failed` / `shizuku_am_start_exit_N` /
    `shizuku_binder_error` (or `shizuku_ok`).
  - `BubbleOverlayService.launchApp()`: guard — when SYSTEM_ALERT_WINDOW is off, launches
    are blocked with `reason=overlay_permission_off`; every fallback logs
    `launch path=FALLBACK_NORMAL pkg=... reason=...` under tag `BubbleFloat`.
  - No AccessibilityService, no root calls, no polling, no UPI hooks;
    `.github/workflows/android-debug.yml` was NOT touched.

## Remaining Steps
- CI: wait for this commit's GitHub Actions run to go green (`assembleDebug`) and produce the
  0.01 APK.
- On-device: install the 0.01 APK over the previous build (versionCode 4 > 3, no uninstall
  needed); confirm the badge shows `build 0.01 · bf-0.01-reset-2026-12-28`.
- Verify state sync: start/stop the Shizuku daemon (wireless debugging) and watch the Shizuku
  chip flip live between `• Ready` / `• Not permitted` / `• Not running`; grant/revoke overlay
  permission and watch the Overlay chip + button states.
- Verify launch paths: tap a bubble → floating window + Logcat `BubbleFloat`:
  `launch path=SHIZUKU_FREEFORM`; stop Shizuku → tap again → normal full-screen launch with
  `launch path=FALLBACK_NORMAL` and `reason=shizuku_not_running`, no crash.
- Verify Spawn Test Bubbles and Clear All still work from the new cards.
- Task-minimize: add a minimize/restore affordance so a launched freeform task can be
  re-parked into its bubble (tap-driven only).
- Recents tracking: keep the parked list in sync with launched freeform tasks (tap actions
  only, no background polling).
- Optional follow-up: sized freeform launch bounds via an IActivityTaskManager binder call
  if the default `--windowingMode 5` sizing is unsuitable on the tablet.

## Known Blockers
- No Gradle wrapper committed (binary JAR cannot be pushed via the GitHub API); CI workflow
  and Android Studio handle builds.
- The Shizuku user service needs a running Shizuku server; if the server dies mid-session the
  launcher falls back to normal launches automatically (logged with reason=...), never crashes.
- Freeform support still depends on the OEM build; `--windowingMode 5` is forced regardless of
  the developer "freeform windows" setting, but some OEM builds may still refuse it.
- versionCode is kept monotonic (4) while versionName restarts at 0.01: Android blocks
  installing a lower versionCode over an existing install, so a versionCode reset to 1 would
  force an uninstall first.
- History note: the FIRST Shizuku build (run 52228221237 on 7b49ab6) was red — missing
  `buildFeatures { aidl = true }` (fixed in commit 6). Verify each new run is green before
  installing an APK.
- On-device verification for this commit is pending; report crashes with Logcat output
  (tag `BubbleFloat`) for a follow-up patch.

## Exact Resume Command
```
git clone https://github.com/Bee7-creator/BubbleFloat.git && cd BubbleFloat && gradle wrapper --gradle-version 8.7 && ./gradlew :app:assembleDebug
```