# Zazen

A zazen timer for the Light Phone III.

1. Press START.
2. Settle timer runs (skip, 2 min or custom).
3. A start bell (the Big Bell or Sodo Bell, at random) marks the start of zazen.
4. Zazen timer runs (20 min, 40 min or custom).
5. The Medium Bell marks the end.

Bells can be replaced by, or combined with, vibration. Everything keeps working while the phone is locked: the whole session plays as one detached audio queue (silence and bells), so playback keeps time.

## Bell

The start bell is `big-bell.mp3` or `sodo-bell.mp3` (chosen at random), and the end bell is `medium-bell.mp3`. Their durations are read from the MP3 files at build time (`tool/build.gradle.kts`); sources are credited in [`src/main/assets/audio/CREDITS.md`](src/main/assets/audio/CREDITS.md).

## Vibration

Uses the upstream Light SDK 0.2.4 `sealedActivity.vibrator` API with bell-shaped waveforms and `LightVibrationUsage.Alarm` for timer alerts, including while the screen is off.

## Build and install (LP3)

```bash
./gradlew :tool:testDebugUnitTest :tool:assembleDebug
adb install -r tool/build/outputs/apk/debug/tool-debug.apk
adb shell monkey -p net.hitnail.zazen -c android.intent.category.LAUNCHER 1
```

## Planned work

[Explore synthesized zazen bell sounds](../docs/tasks/001-synthesize-zazen-bell/TASK.md).
