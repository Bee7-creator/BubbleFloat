# BubbleFloat — Handoff (credit-limit tracker)

## Current Goal
One small prototype commit: an Android tablet overlay "bubble" app (Kotlin, minSdk 26, targetSdk 35)
for parking running apps as draggable floating bubbles.

Scope constraints (hard): no Shizuku, no AccessibilityService, no root, no background polling,
no UPI/banking hooks, no extra dashboards or CI rewrites.

## Completed Files / Commits
- Commit 1 (this commit): `HANDOFF.md` — creates `main` in the previously empty repo.

## Remaining Steps
- Commit 2 (prototype source): Gradle build files, `AndroidManifest.xml`, `MainActivity`
  (monochrome Material 3 control screen), `BubbleOverlayService` (TYPE_APPLICATION_OVERLAY,
  draggable edge-snapping bubbles, SEPARATE vs SINGLE_DOCK modes, freeform launch attempt with
  fallback), vector/drawable resources, README.
- Update this handoff with the final file list once commit 2 lands.

## Known Blockers
- Repo was created empty: the Gradle wrapper JAR is a binary and cannot be pushed through the
  GitHub API. Run `gradle wrapper --gradle-version 8.7` locally (or just open the project in
  Android Studio) before the first CLI build.
- Freeform windowed launch via `ActivityOptions.setLaunchBounds` is device/build dependent; the
  service reflects on the method (reflection guard) and logs which launch path was used.

## Exact Resume Command
```
git clone https://github.com/Bee7-creator/BubbleFloat.git && cd BubbleFloat && gradle wrapper --gradle-version 8.7 && ./gradlew :app:assembleDebug
```
