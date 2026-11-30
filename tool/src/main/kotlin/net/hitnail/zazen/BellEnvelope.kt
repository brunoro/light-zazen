package net.hitnail.zazen

import com.thelightphone.sdk.LightVibrationWaveform
import com.thelightphone.sdk.VibrationAmplitude
import kotlin.time.Duration.Companion.milliseconds

private const val STEP_MS = 50L

/** A vibration waveform that follows [amplitudes] (0–255, one value per [STEP_MS]). */
internal fun vibrationWaveform(amplitudes: List<Int>): LightVibrationWaveform =
    LightVibrationWaveform(
        durations = List(amplitudes.size) { STEP_MS.milliseconds },
        amplitudes = amplitudes.map { VibrationAmplitude(it.coerceIn(0, 255)) },
    )
