package net.hitnail.zazen

import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val SILENCE_SAMPLE_RATE = 8_000
private const val SILENCE_BYTES_PER_SAMPLE = 2
private const val CHUNK_HEADER_BYTES = 8
private const val WAV_HEADER_BYTES = 44

/** Mono 16-bit PCM silence, 8 kHz. */
fun silenceWav(durationMs: Long): ByteArray {
    val dataBytes = (durationMs * SILENCE_SAMPLE_RATE / 1_000L).toInt() * SILENCE_BYTES_PER_SAMPLE
    val byteRate = SILENCE_SAMPLE_RATE * SILENCE_BYTES_PER_SAMPLE
    return ByteBuffer.allocate(WAV_HEADER_BYTES + dataBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray(Charsets.US_ASCII))
        putInt(WAV_HEADER_BYTES - CHUNK_HEADER_BYTES + dataBytes)
        put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
        putInt(16)
        putShort(1) // PCM
        putShort(1) // mono
        putInt(SILENCE_SAMPLE_RATE)
        putInt(byteRate)
        putShort(SILENCE_BYTES_PER_SAMPLE.toShort())
        putShort((SILENCE_BYTES_PER_SAMPLE * 8).toShort())
        put("data".toByteArray(Charsets.US_ASCII))
        putInt(dataBytes)
    }.array()
}
