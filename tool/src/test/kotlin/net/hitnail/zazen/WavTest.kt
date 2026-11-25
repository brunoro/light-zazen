package net.hitnail.zazen

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WavTest {
    @Test
    fun silenceIsAllZeroSamples() {
        val wav = silenceWav(100L)

        assertEquals(44 + 1_600, wav.size)
        assertTrue(wav.drop(44).all { it == 0.toByte() })
    }
}
