# BubbleFloat — Handoff (0.02 corner parking)

## Current Goal
Android tablet overlay "bubble" app (Kotlin, minSdk 26, targetSdk 35) for the Lenovo Idea Tab
Pro (ZUI): park running freeform windows as draggable bubbles with the app's real icon, and
restore the live task (no cold refresh) on bubble tap via Shizuku (shell identity, no root).
Version sequence: **0.02**, versionCode **5**, BUILD_TAG `bf-0.02-corner-park-2026-12-28`.
Spawn Test Bubbles is GONE — the app only deals with real floating windows/tasks.

Scope constraints unchanged: no direct root calls, no background polling loops, no UPI/banking
hooks, no CI workflow changes, no heavy UI redesigns.

## Version sequence
- versionName **0.02**; next bumps 0.03, 0.04 ... until the owner bumps again.
- versionCode **5** (monotonic: 5 > 4, installs straight over the 0.01 build, no uninstall).

## Completed Files / Commits (history)
- `616b191` HANDOFF init; `627800e` prototype source; `afb3c87` Android 14/15 FGS specialUse fix;
- `72c3a35` dashboard polish + Clear all; `7b49ab6` Shizuku freeform launch (AIDL user service);
- `263cdb1` AIDL build-feature fix; `0469a63` 0.01 sequence reset + dark Material 3 dashboard.

## Commit 8 (`5f39bd1`) — 0.02: real bubbles only + Shizuku status sync fix + restore-without-refresh
- `app/build.gradle.kts`: versionCode 5, versionName `0.02`, BUILD_TAG `bf-0.02-corner-park-2026-12-28`.
- Spawn Test Bubbles removed completely: button + strings (`spawn_test_bubbles`,
  `toast_spawned`, `no_apps_found`, `test_bubbles_note`) + `ACTION_SPAWN`/`EXTRA_PACKAGES` +
  `firstLaunchableApps()`/`TEST_BUBBLE_COUNT` in MainActivity. New `ACTION_PARK` +
  `EXTRA_PACKAGE` in BubbleOverlayService (used by the accessibility service; excluded
  packages are re-checked there as a second line of defense).
- Shizuku status fix (`ShizukuFreeformLauncher.status`): every call guarded behind
  `Shizuku.pingBinder()`; `checkSelfPermission()` only runs when the binder is alive; the
  Shizuku app-package probe no longer gates the status (it masked a bound daemon and left the
  chip stuck on `• Not running` while Shizuku was running + authorized — the reported bug).
  Diagnostics logged on EVERY check: `shizuku status binder=... perm=... reason=...`
  (reasons: `ok` / `shizuku_app_missing` / `binder_not_bound_or_dead` / `permission_not_granted`).
- MainActivity: registers `addBinderReceivedListener` + `addBinderDeadListener` +
  `addRequestPermissionResultListener` in `onStart`, removes all three in `onStop`, and
  re-runs the full status refresh (Overlay + Shizuku + Accessibility chips) in `onResume`.
- Restore without refresh (`ShizukuFreeformLauncher.launchFreeform`):
  1. best-effort task probe — new AIDL method `String run(String command) = 2` returns
     bounded stdout; runs `dumpsys activity activities | grep -F "<pkg>" | tail -n 5` and
     parses the last `t<id>` task-id token;
  2. live task found → `am stack move-task <id> 5 true` (no restart; non-zero exit only
     logged, e.g. if ZUI rejects the syntax);
  3. always: `am start --user 0 --windowingMode 5 --activity-reorder-to-front -n <component>`
     — raises the existing instance WITHOUT recreating it while ZUI keeps the task alive.
  User service `.version(2)` so Shizuku restarts the service process for the new AIDL method.
  Logs `launch path=SHIZUKU_FREEFORM pkg=... taskId=... restore=existing_task|new_task`.
  `FALLBACK_NORMAL` path unchanged (`reason=...` always logged).
- Opt-in `CornerParkAccessibilityService` (OFF by default; user enables it in Settings →
  Accessibility; dashboard adds one Accessibility chip + "Enable corner parking" button that
  opens the settings screen). Minimal config `res/xml/corner_park_service_config.xml`
  (window state + content change events, 300 ms debounce, `flagRetrieveInteractiveWindows`).
  Event-driven ONLY — no polling: on each (non-excluded) event it reads the focused
  application window bounds; if the window is not fullscreen and its center sits in the
  corner drop zone (18% of both dimensions), it parks the package via `ACTION_PARK` and
  minimizes with `GLOBAL_ACTION_HOME` (no kill — ZUI keeps the freeform task alive so the
  bubble tap restores it). Banking/UPI/payment denylist (keyword match: bank, pay, upi,
  wallet, finance, bhim, phonepe, paytm, gpay, mobikwik, freecharge, cred, sbi, hdfc, icici,
  kotak, axisbank, yono, paypal, cashapp, venmo, zelle) is checked BEFORE any window access,
  plus ZUI/launcher/systemui/inputmethod exclusions; BubbleOverlayService re-checks.
- Clear all bubbles: unchanged, works from the dashboard and the notification action.
- Manifest: `.CornerParkAccessibilityService` declared with
  `android.permission.BIND_ACCESSIBILITY_SERVICE`, intent filter, meta-data XML; nothing
  else changed; `.github/workflows/android-debug.yml` NOT touched.
- Commit 9 (this commit): strings fix (`card_accessibility` was referenced by the layout but
  missing — would have broken `processDebugResources`) + this HANDOFF rewrite.

## Remaining Steps
- CI: wait for the 5f39bd1 / follow-up run to go green (`assembleDebug`) and upload
  `BubbleFloat-debug-apk` (0.02, versionCode 5).
- On-device (Idea Tab Pro): install over 0.01 (5 > 4, no uninstall); confirm badge
  `build 0.02 · bf-0.02-corner-park-2026-12-28`.
- Verify Shizuku chip: start/stop the daemon and watch the chip flip live; if it ever
  sticks, capture Logcat (tag `BubbleFloat`): the line
  `shizuku status binder=<true|false> perm=<true|false> reason=<...>` is the diagnosis.
- Verify restore: park an app (see below), then tap the bubble → expect
  `launch path=SHIZUKU_FREEFORM pkg=... taskId=<id> restore=existing_task` and NO cold
  refresh (ZUI kept the task); stop Shizuku → tap → `launch path=FALLBACK_NORMAL ... reason=shizuku_not_running`.
- Verify corner parking: enable it in Settings → Accessibility ("BubbleFloat corner
  parking"), start the bubble service, drag a freeform window into a screen corner →
  Logcat `corner park pkg=... bounds=...` then `corner park pkg=... action=GLOBAL_HOME`,
  bubble appears with the real icon; tapping restores the window.
- Verify exclusions: a banking/UPI app dragged into a corner must NOT be parked
  (no `corner park` line) and never inspected.
- Verify Clear all bubbles from dashboard + notification.

## Known Blockers
- No Gradle wrapper committed (binary JAR cannot be pushed via the GitHub API); CI and
  Android Studio handle builds.
- Corner parking is a window-bounds heuristic on TYPE_WINDOW_STATE_CHANGED /
  TYPE_WINDOW_CONTENT_CHANGED events (300 ms debounce, 3 s per-package cooldown): ZUI may
  not emit an event exactly when a drag finishes, so a park can land on the next window
  event instead; re-focusing an already-cornered window parks it (by design). If too
  eager, raise PARK_COOLDOWN_MS / shrink CORNER_ZONE_FRACTION (both in the service).
- `am stack move-task <id> 5 true` syntax can differ on OEM builds; a non-zero exit is
  logged (`restore move-task id=... exit=...`) and ignored — the reorder-to-front
  `am start` is the reliable restore path.
- The dumpsys task probe is best-effort; if parsing yields nothing, restore falls through
  to a plain freeform start (`restore=new_task`).
- Shizuku user service needs a running Shizuku server; if it dies mid-session the launcher
  falls back to normal launches automatically (logged with reason=...), never crashes.
- History note: first Shizuku build (run 52228221237 on 7b49ab6) was red — missing
  `buildFeatures { aidl = true }` (fixed in 263cdb1). Verify each new run is green before
  installing an APK.

## Exact Resume Command
```
git clone https://github.com/Bee7-creator/BubbleFloat.git && cd BubbleFloat && gradle wrapper --gradle-version 8.7 && ./gradlew :app:assembleDebug
```
