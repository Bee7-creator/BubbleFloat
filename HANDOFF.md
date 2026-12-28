# BubbleFloat — Handoff (credit-limit tracker)

## Current Goal
Android tablet overlay "bubble" app (Kotlin, minSdk 26, targetSdk 35) for parking running apps
as draggable floating bubbles. Prototype pushed; Android 14/15 foreground-service crash fixed;
next step is on-device verification on the Lenovo Idea Tab Pro (incl. green GitHub Actions build).

Scope constraints (hard): no Shizuku, no AccessibilityService, no root, no background polling,
no UPI/banking hooks, no extra dashboards, no CI workflow changes.

## Completed Files / Commits
- Commit 1 (`616b191`): `HANDOFF.md` — initializes `main` in the previously empty repo.
- Commit 2 (`627800e`) prototype source, one commit:
  - Build: `.gitignore`, `README.md`, `settings.gradle.kts`, `build.gradle.kts`,
    `gradle.properties`, `app/build.gradle.kts` (minSdk 26, targetSdk 35, Kotlin, JVM 17)
  - `app/src/main/AndroidManifest.xml` (SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE,
    POST_NOTIFICATIONS, `<queries>` for launcher apps, overlay service declaration)
  - `app/src/main/java/com/bee7/bubblefloat/MainActivity.kt` (monochrome Material 3:
    overlay-permission button, service start/stop toggle, SEPARATE/SINGLE_DOCK selector,
    Spawn Test Bubbles → first 3 non-system launchable apps)
  - `app/src/main/java/com/bee7/bubblefloat/BubbleOverlayService.kt` (TYPE_APPLICATION_OVERLAY
    windows, foreground service with stop action, drag + ViewPropertyAnimator edge snap,
    SEPARATE stacked bubbles, SINGLE_DOCK dock + anchored quick-pick list,
    freeform launch attempt via reflection-guarded `setLaunchBounds` with logged fallback,
    long-press remove)
  - Resources: `activity_main.xml`, `strings.xml`, `colors.xml`, `themes.xml`,
    `bg_bubble.xml`, `bg_panel.xml`, `ic_dock.xml`, `ic_launcher_foreground.xml`,
    `mipmap-anydpi-v26/ic_launcher.xml`
- Commit 3 (`afb3c87`) **Android 14/15 crash fix + status indicator**:
  - Manifest: declared `android:foregroundServiceType="specialUse"` on the service with the
    required `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" .../>`,
    and added the `FOREGROUND_SERVICE_SPECIAL_USE` permission. This fixes the crash when
    tapping "Start bubble service" on Android 14/15 (targetSdk 35 requires a declared FGS
    type for startForegroundService).`.github/workflows/android-debug.yml` was NOT touched.
  - `BubbleOverlayService.startInForeground()`: on API 34+ passes
    `ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE` to `startForeground(...)`, wrapped in
    try/catch with an untyped retry fallback.
  - `BubbleOverlayService`: `WindowManager.addView(...)` paths (bubble / dock / panel) are now
    guarded by `Settings.canDrawOverlays(this)` and already catch exceptions — the service no
    longer crashes if the overlay permission is revoked mid-session.
  - `MainActivity`: added a bold status line (`Service started — bubbles active (N parked)` /
    `Service stopped`) plus Toasts for start/spawn success and the exact exception message for
    any start/spawn failure; new `parkedCount` live counter in the service companion.
  - Layout/strings: added `statusLine` TextView and the new status/toast strings. Bubble
    layout and drag logic were NOT changed.

## Remaining Steps
- Wait for the GitHub Actions debug-APK build (`.github/workflows/android-debug.yml`) to turn
  green, then reinstall on the Lenovo Idea Tab Pro.
- On-device verification:
  1. Grant overlay permission, tap "Start bubble service" → NO crash popup, button stays
     "Stop bubble service", persistent notification appears.
  2. Tap "Spawn Test Bubbles" → circular app icons appear on the right edge (SEPARATE).
  3. Toggle SEPARATE / SINGLE_DOCK and drag bubbles to check for lag.
  4. Tap a bubble and check Logcat (`BubbleFloat` tag) for
     `launch path=FREEFORM` vs `launch path=FALLBACK_NORMAL`.

## Known Blockers
- No Gradle wrapper committed (binary JAR cannot be pushed via the GitHub API); CI workflow
  and Android Studio handle builds.
- Freeform windowed launch is device/build dependent; the service logs which launch path was
  attempted. Some OEM builds silently ignore launch bounds.
- Untested on-device: the fix has not yet been verified on hardware; report any new crash
  with Logcat output for a follow-up patch.

## Exact Resume Command
```
git clone https://github.com/Bee7-creator/BubbleFloat.git && cd BubbleFloat && gradle wrapper --gradle-version 8.7 && ./gradlew :app:assembleDebug
```
