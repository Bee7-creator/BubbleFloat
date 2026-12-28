# BubbleFloat — Handoff (credit-limit tracker)

## Current Goal
One small prototype commit: an Android tablet overlay "bubble" app (Kotlin, minSdk 26, targetSdk 35)
for parking running apps as draggable floating bubbles. Prototype source has been pushed;
next milestone is on-device verification on the Lenovo Idea Tab Pro.

Scope constraints (hard): no Shizuku, no AccessibilityService, no root, no background polling,
no UPI/banking hooks, no extra dashboards or CI rewrites.

## Completed Files / Commits
- Commit 1 (`616b191`): `HANDOFF.md` — initializes `main` in the previously empty repo.
- Commit 2 (prototype source, one commit):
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

## Remaining Steps
- On-device verification (Lenovo Idea Tab Pro):
  1. Build/install the debug APK.
  2. Grant overlay permission, start the service, tap "Spawn Test Bubbles".
  3. Toggle SEPARATE / SINGLE_DOCK and drag bubbles to check for lag.
  4. Tap a bubble and check Logcat (`BubbleFloat` tag) for
     `launch path=FREEFORM` vs `launch path=FALLBACK_NORMAL`.

## Known Blockers
- No Gradle wrapper committed (binary JAR cannot be pushed via the GitHub API).
  Use Android Studio, or run `gradle wrapper --gradle-version 8.7` locally first.
- Freeform windowed launch is device/build dependent; the service logs which
  launch path was actually attempted. Some OEM builds silently ignore launch
  bounds (the log still says FREEFORM because the launch did not throw).
- Untested on-device: this commit was authored remotely and has not been compiled
  yet; expect possible first-build fixes (dependency version drift, etc.).

## Exact Resume Command
```
git clone https://github.com/Bee7-creator/BubbleFloat.git && cd BubbleFloat && gradle wrapper --gradle-version 8.7 && ./gradlew :app:assembleDebug
```
