package net.hitnail.zazen

import kotlin.test.Test
import kotlin.test.assertEquals

class BellEnvelopeTest {
    @Test
    fun waveformFollowsAmplitudes() {
        val waveform = vibrationWaveform(listOf(255, 128, 0))

        assertEquals(3, waveform.durations.size)
        assertEquals(150L, waveform.duration.inWholeMilliseconds)
        assertEquals(50L, waveform.durations[0].inWholeMilliseconds)
        assertEquals(listOf(255, 128, 0), waveform.amplitudes.map { it.value })
    }

    @Test
    fun waveformClampsAmplitudesToByteRange() {
        val waveform = vibrationWaveform(listOf(300, -5, 200))

        assertEquals(listOf(255, 0, 200), waveform.amplitudes.map { it.value })
    }
}
