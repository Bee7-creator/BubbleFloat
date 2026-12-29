# BubbleFloat — Handoff (0.03 corner-park fix)

## Current Goal
Android tablet overlay "bubble" app (Kotlin, minSdk 26, targetSdk 35) for the Lenovo Idea Tab
Pro (ZUI): park running freeform windows as draggable bubbles with the app's real icon, and
restore the live task (no cold refresh) on bubble tap via Shizuku (shell identity, no root).
Version sequence: **0.03**, versionCode **6**, BUILD_TAG `bf-0.03-corner-park-fix-2026-12-28`.
Spawn Test Bubbles is GONE — the app only deals with real floating windows/tasks.

Scope constraints unchanged: no direct root calls, no background polling loops, no UPI/banking
hooks, no CI workflow changes, no UI theme changes (dashboard layout untouched in 0.03).

## Version sequence
- versionName **0.03**; next bumps 0.04, 0.05 ... until the owner bumps again.
- versionCode **6** (monotonic: 6 > 5, installs straight over 0.02, no uninstall).

## Completed Files / Commits (history)
- `616b191` HANDOFF init; `627800e` prototype source; `afb3c87` Android 14/15 FGS specialUse fix;
- `72c3a35` dashboard polish + Clear all; `7b49ab6` Shizuku freeform launch (AIDL user service);
- `263cdb1` AIDL build-feature fix; `0469a63` 0.01 sequence reset + dark Material 3 dashboard;
- `5f39bd1` 0.02 corner parking (real bubbles only, Shizuku status sync, restore-without-refresh);
- `2ccddb5` 0.02 strings fix + HANDOFF rewrite;
- `4f489e6` **0.03 corner-park fix** (Shizuku binder delivery recovery + ZUI freeform window
  events) — the commit below;
- `4235de0` 0.03 compile fix: dropped the nonexistent `AccessibilityWindowInfo.TYPE_BASE_APPLICATION`
  reference (CI run 52251597202 was red with `Unresolved reference: TYPE_BASE_APPLICATION` on
  `:app:compileDebugKotlin`); the exact CI toolchain was reproduced locally (Gradle 8.7 + AGP
  8.5.2 + Kotlin 1.9.24, compileSdk 35) and the fix builds `app-debug.apk` green; CI run 11
  confirmed. Detection behavior unchanged (freeform app windows report TYPE_APPLICATION).

## 0.03 (`4f489e6` + `4235de0`) — why 0.02 failed on device and what changed
Observed on the Idea Tab Pro with build 0.02: Accessibility On with the service connected
(0 parked), Shizuku 13.6.adb running with 9 authorized apps, but BubbleFloat missing from
Shizuku's list and the chip stuck on `• Not running`; dragging a freeform window into a
corner never parked it (`parked stays 0`).

### 1) Shizuku integration (chip stuck on Not running + missing from the authorized list)
Root cause (server source verified): the Shizuku server delivers its binder to an app process
ONLY through the app's own `ShizukuProvider` (authority `${applicationId}.shizuku`), pushed by
`BinderSender` at **server startup** (to already-eligible clients) and via **process/UID
observers when a process starts**. Eligibility = the app declares
`moe.shizuku.manager.permission.API_V23`. A warm reopen on ZUI (tapping the icon on an
existing task) does NOT start a new process, so the binder was never delivered:
`pingBinder()` stayed false → chip `Not running` → `requestPermission()` never ran → the app
never registered in Shizuku's authorized list. The 9 authorized apps all work because they
were already registered/eligible when the server started.

Changes:
- `AndroidManifest.xml`: `ShizukuProvider` gains `android:grantUriPermissions="true"`
  (matches the official Shizuku-API sample); authority stays `${applicationId}.shizuku`;
  the bogus `<queries><provider android:authorities="rikka.shizuku.provider"/></queries>`
  entry was removed (no provider with that authority exists in the Shizuku app). Package
  queries kept: `moe.shizuku.privileged.api` + legacy `moe.shizuku.manager` + `rikka.sui`.
- `ShizukuFreeformLauncher.status`: diagnostics now log
  `shizuku status binder=... perm=... installed=... reason=...`; when `binder=false` while
  the Shizuku app is installed it additionally logs
  `shizuku recovery hint=binder_never_delivered fix=server_pushes_binder_at_process_start; ...`.
  Request/check flow unchanged (pingBinder guards; permission result listener live).
- `MainActivity`: the Shizuku button on `NOT_RUNNING` now opens the Shizuku app, shows the
  recovery hint (`shizuku_restart_hint`) and counts consecutive taps; from the second tap it
  offers **Restart process** (MaterialAlertDialog → clean `exitProcess(0)`). Relaunching the
  app then creates a fresh process → the server's process observer delivers the binder →
  `Shizuku.attachApplication` registers the app → chip flips to `Not permitted` → one tap
  requests access → the app appears in Shizuku's authorized applications list. All taps/logs
  are recorded (`shizuku recovery state=NOT_RUNNING taps=N action=...`,
  `shizuku recovery action=process_restart`). No layout/theme change — same button, dialog
  only, plus 5 new strings.

### 2) Corner parking (parked stayed 0)
Root cause: dragging an existing ZUI freeform window changes WINDOW BOUNDS only — no view
content change and no window add/remove — so the 0.02 event set
(`typeWindowStateChanged|typeWindowContentChanged`) never fired during a drag. The 0.02
handler also only inspected the single focused application window.

Changes:
- `res/xml/corner_park_service_config.xml`: event types now include **`typeWindowsChanged`**
  (fired on window bounds churn = the drag itself); `flagRetrieveInteractiveWindows` keeps
  window bounds available; 300 ms debounce kept.
- `CornerParkAccessibilityService`: every qualifying event now scans ALL application windows
  (`TYPE_APPLICATION`) — bounds metadata only, view content is never read — instead of only
  the focused one; fullscreen-sized windows are filtered; screen geometry uses
  `WindowManager.maximumWindowMetrics.bounds` on R+ (the service-context displayMetrics can
  differ on ZUI and would silently shrink the corner zones).
  Corner-zone verdicts are logged for every detected floating package (rate-limited to one
  line per package per 250 ms):
  `corner probe pkg=... zone=TL|TR|BL|BR focused=... bounds=[l,t][r,b]`.
  Package resolution: the event package when the event carries one; otherwise
  (TYPE_WINDOWS_CHANGED often carries none) a window-title → launchable-package map, because
  ZUI freeform window titles are the app label.
- Parking: cornered window → `corner park pkg=... bounds=... zone=...` →
  `ACTION_PARK` to `BubbleOverlayService` (real app icon via PackageManager, `parkedCount`
  bumped, `notifyUi()` refreshes the dashboard) → `corner park pkg=... action=GLOBAL_HOME`
  (no kill; ZUI keeps the task alive). 3 s per-package park cooldown unchanged.
- Payment/UPI/banking denylist (bank, pay, upi, wallet, finance, bhim, phonepe, paytm,
  mobikwik, freecharge, cred, sbi, hdfc, icici, kotak, axisbank, yono, paypal, cashapp,
  venmo, zelle) + ZUI/launcher/systemui/inputmethod/own-package exclusions run FIRST, before
  any park decision; `BubbleOverlayService.handlePark` re-checks. Excluded event packages are
  dropped before any inspection; title-resolved excluded packages are skipped.

### 3) Unchanged / safe
- `BubbleOverlayService`: Clear all bubbles (dashboard + notification action), dock/panel,
  snap-to-edge, `FALLBACK_NORMAL` launch path with `reason=...`, Shizuku freeform restore
  (`launch path=SHIZUKU_FREEFORM ... restore=existing_task|new_task`) — all untouched.
- `.github/workflows/android-debug.yml` NOT touched. Dashboard layout/theme NOT touched.

## On-device verification (Idea Tab Pro, Logcat filter tag `BubbleFloat`)

### Shizuku registration + chip
1. Install 0.03 over 0.02 (6 > 5, no uninstall); badge reads
   `build 0.03 · bf-0.03-corner-park-fix-2026-12-28`.
2. Fresh start with the daemon already running:
   `shizuku status binder=false perm=false installed=true reason=binder_not_bound_or_dead`
   followed by `shizuku recovery hint=binder_never_delivered ...` is EXPECTED on the first
   open (warm reopen of the old process — this is the bug, now made visible).
3. Tap the Shizuku button twice → `shizuku recovery state=NOT_RUNNING taps=1 ...` then the
   Restart process dialog → confirm → `shizuku recovery action=process_restart`.
4. Reopen BubbleFloat (new process) → expect `shizuku binder received` and the chip on
   `• Not permitted`; `shizuku status binder=true perm=false installed=true reason=permission_not_granted`.
5. Tap the Shizuku button once → grant → chip `• Ready`;
   `shizuku permission grantResult=0`; BubbleFloat now appears in Shizuku →
   Settings → Authorized applications (it previously never appeared at all).
6. Start/stop the daemon in the Shizuku app and watch the chip flip live
   (`shizuku binder received` / `shizuku binder dead`).

### Corner parking
1. Enable Settings → Accessibility → BubbleFloat corner parking; start the bubble service;
   on connect expect `accessibility corner-park connected windowsFlag=interactive screen=Rect(...)`.
2. Open any non-payment app in a freeform window and drag it into a screen corner → during
   the drag expect repeated `corner probe pkg=<app> zone=TL|TR|BL|BR focused=... bounds=[...]`
   (this is the 0.03 fix: these lines prove the drag events are now seen), then
   `corner park pkg=<app> bounds=... zone=...`, a bubble with the app's REAL icon,
   `corner park pkg=<app> action=GLOBAL_HOME`, and the dashboard/note "N parked" count going up.
3. Tap the bubble → `launch path=SHIZUKU_FREEFORM pkg=<app> taskId=<id> restore=existing_task`
   and NO cold refresh (ZUI kept the task). With Shizuku stopped →
   `launch path=FALLBACK_NORMAL ... reason=shizuku_not_running`.
4. Exclusion check: a banking/UPI app dragged into a corner must produce NO
   `corner park` line (excluded event packages are dropped silently before any inspection)
   and must never be parked.
5. Clear all bubbles from the dashboard AND from the notification action →
   `all bubbles cleared`, parked count back to 0.

## Known Blockers
- No Gradle wrapper committed (binary JAR cannot be pushed via the GitHub API); CI and
  Android Studio handle builds.
- Resource references must be self-checked BEFORE every push (card_accessibility broke CI
  once; TYPE_BASE_APPLICATION broke it once). When a run goes red, reproduce locally:
  `git clone ... && gradle wrapper --gradle-version 8.7 && ./gradlew :app:assembleDebug`.
- If the Restart-process flow is skipped, a server started AFTER BubbleFloat's process was
  created can still leave the chip on `• Not running` until a force-stop or restart — this
  is Shizuku's delivery design, not a BubbleFloat bug; the recovery hint is logged every time.
- Corner parking is a window-bounds heuristic: the park lands on the first event that shows
  the window centered in a corner drop zone (18% of both dimensions), so parking can occur
  while the drag is still in flight if the window pauses near a corner; raise PARK_COOLDOWN_MS
  / shrink CORNER_ZONE_FRACTION / tighten the probe rate in the service if needed.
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
