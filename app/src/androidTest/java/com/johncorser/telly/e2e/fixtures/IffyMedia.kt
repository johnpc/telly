package com.johncorser.telly.e2e.fixtures

import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.max
import kotlin.math.min

/**
 * The MPEG-TS bytes the fault profiles serve and how fast they are meant to
 * play (port of tools/iffy-stream/source.py over the bundled news-one.ts).
 * Real-time pacing, `drop;at`, `reset;at` and the 2 s HLS segments are all
 * byte counts derived from [BITS_PER_SECOND].
 */
object IffyMedia {
    /** ffprobe `format.bit_rate` of e2e/fixtures/streams/news-one.ts (1,756,484 B over 60.02 s). */
    const val BITS_PER_SECOND = 234_107.0

    const val SEGMENT_S = 2.0
    private const val TS_PACKET = 188
    private const val BITS_PER_BYTE = 8

    val data: ByteArray by lazy {
        InstrumentationRegistry
            .getInstrumentation()
            .context.assets
            .open("fixtures/streams/news-one.ts")
            .use { it.readBytes() }
    }

    /** One segment's bytes, rounded down to whole TS packets. */
    val segmentBytes: Int
        get() {
            val raw = (BITS_PER_SECOND / BITS_PER_BYTE * SEGMENT_S).toInt()
            return max(TS_PACKET, raw - raw % TS_PACKET)
        }

    val segmentCount: Int get() = max(1, data.size / segmentBytes)

    /** Segment [index] of the endlessly wrapping live stream. */
    fun segment(index: Int): ByteArray {
        val start = (index % segmentCount) * segmentBytes
        return data.copyOfRange(start, min(start + segmentBytes, data.size))
    }

    /** How many bytes [seconds] of media are at [rate] × real time. */
    fun bytesFor(
        seconds: Double,
        rate: Double = 1.0,
    ): Int = (BITS_PER_SECOND / BITS_PER_BYTE * seconds * rate).toInt()
}
