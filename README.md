# BubbleFloat

Prototype: floating "bubble" overlay for parking running apps on Android tablets
(Kotlin, minSdk 26, targetSdk 35). Designed/verified on a Lenovo Idea Tab Pro.

## Features
- **SEPARATE** mode: one bubble per parked app, stacked non-overlapping along the right edge.
- **SINGLE_DOCK** mode: one dock bubble toggling a compact anchored quick-pick list.
- Smooth edge-snapping drags via `ViewPropertyAnimator` (no polling loops).
- Tap: attempts a freeform windowed launch via reflection-guarded
  `ActivityOptions.setLaunchBounds`, falls back to a normal `startActivity`. The used
  path is logged under the `BubbleFloat` tag.
- Long-press: removes the bubble (dock long-press stops the service).

## Scope constraints (intentional)
No Shizuku, no AccessibilityService, no root, no background polling,
no UPI/banking hooks, no extra dashboards.

## Build
No Gradle wrapper is committed (binary). Open in Android Studio, or run:

```
gradle wrapper --gradle-version 8.7 && ./gradlew :app:assembleDebug
```

## Verify
1. Install the debug APK on the Lenovo Idea Tab Pro.
2. Grant overlay permission, start the service, tap **Spawn Test Bubbles**
   (loads the first 3 non-system launchable apps).
3. Toggle **SEPARATE / SINGLE_DOCK** and drag bubbles to check for lag.
4. Tap a bubble and check Logcat (`BubbleFloat`) for `launch path=FREEFORM`
   vs `launch path=FALLBACK_NORMAL`.
