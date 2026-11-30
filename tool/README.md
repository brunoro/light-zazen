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

Each bell has its own vibration pattern, derived from the recording's peak amplitude in successive 50 ms windows. The pattern is played with `sealedActivity.vibrator` and `LightVibrationUsage.Alarm`, including in vibration-only mode.

The `*.vibration.txt` files in [`src/main/assets/audio/`](src/main/assets/audio/) travel with the MP3s, so normal builds and Light submissions don't need `ffmpeg`. Each pattern starts with the MP3's SHA-256 fingerprint so an old pattern can't silently be reused with a new recording.

When replacing an MP3, delete its old `*.vibration.txt` file. With `ffmpeg` on `PATH`, run `./gradlew :tool:generateDebugBuildConfig` from the repo root. The build generates only missing patterns. Check in the new pattern alongside the recording.

## Build and install (LP3)

```bash
./gradlew :tool:testDebugUnitTest :tool:assembleDebug
adb install -r tool/build/outputs/apk/debug/tool-debug.apk
adb shell monkey -p net.hitnail.zazen -c android.intent.category.LAUNCHER 1
```

## Planned work

### Restore alarm-volume bells after an upstream SDK fix

Zazen uses `LightAudioUsage.Music` with `LightAudioPlayback.Detached` for now. Light's submission builder uses its own SDK, not this repository's local SDK changes. In [Light SDK 0.2.12](https://github.com/lightphone/light-sdk/blob/v0.2.12/sdk/client/src/main/kotlin/com/thelightphone/sdk/audio/SdkExoPlayer.kt), both player creation and queue-item usage changes enable Media3's automatic audio focus unconditionally. An `Alarm` player therefore builds successfully but fails at runtime: Media3 throws `IllegalArgumentException` because automatic focus is only available for media and game usage.

For the upstream PR, use local commit [`36b4040`](https://github.com/brunoro/light-zazen/commit/36b40405afda6da29749a1836dde638261f82c9b) as a reference. Adapt its focus rule to both `setAudioAttributes` calls in upstream `SdkExoPlayer.kt`: enable automatic focus for `Music` and `Speech`, disable it for `Alarm` and `VoiceCall`, and preserve the audio attributes for every usage. Verify that attached and detached `Alarm` players start without an exception, that a queue can switch from a `Music` item back to the player's `Alarm` usage, and that media playback still requests focus.

Once Light's submission builder uses a release with the fix, switch Zazen's player back to `LightAudioUsage.Alarm`. Before resubmitting, verify on a locked Light Phone that both bells can be heard with media volume muted and alarm volume up.

### Bell synthesis

[Explore synthesized zazen bell sounds](../docs/tasks/001-synthesize-zazen-bell/TASK.md).
