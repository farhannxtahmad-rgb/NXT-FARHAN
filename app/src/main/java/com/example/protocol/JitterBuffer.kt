package com.example.protocol

import java.util.TreeMap
import kotlin.math.abs

/**
 * Adaptive jitter buffer for 48 kHz Stereo 16-bit PCM frames (5 ms = 960 bytes default).
 * Handles sequence reordering, RFC 3550 jitter estimation, adaptive target depth,
 * and smooth Packet-Loss Concealment (PLC) via exponentially attenuated frame decay.
 */
class JitterBuffer(
    private val frameDurationMs: Int = 5,
    private val defaultFrameBytes: Int = 960
) {
    data class BufferedFrame(
        val sequence: Long,
        val timestampUs: Long,
        val pcmBytes: ByteArray
    )

    data class PopResult(
        val pcmBytes: ByteArray,
        val wasConcealed: Boolean,
        val bufferFillMs: Float,
        val jitterMs: Float,
        val packetsReceived: Long,
        val packetsLost: Long,
        val packetsRecovered: Long
    )

    private val lock = Any()
    private val queue = TreeMap<Long, BufferedFrame>()
    private var nextExpectedSeq: Long? = null
    private var lastValidFrame: ByteArray = ByteArray(defaultFrameBytes)
    private var consecutiveConcealed: Int = 0
    private var primed: Boolean = false

    private var packetsReceived: Long = 0L
    private var packetsLost: Long = 0L
    private var packetsRecovered: Long = 0L

    // RFC 3550 jitter estimator in microseconds
    private var lastArrivalUs: Long = -1L
    private var lastSenderTsUs: Long = -1L
    private var jitterUs: Double = 0.0

    fun push(
        sequence: Long,
        timestampUs: Long,
        pcmBytes: ByteArray,
        arrivalUs: Long = System.nanoTime() / 1000L
    ) = synchronized(lock) {
        if (lastArrivalUs >= 0L) {
            val d = abs((arrivalUs - lastArrivalUs) - (timestampUs - lastSenderTsUs)).toDouble()
            jitterUs += (d - jitterUs) / 16.0
        }
        lastArrivalUs = arrivalUs
        lastSenderTsUs = timestampUs
        packetsReceived++

        val expected = nextExpectedSeq
        if (expected != null && sequence < expected) {
            // Late packet past playout cursor
            return@synchronized
        }

        if (!queue.containsKey(sequence)) {
            queue[sequence] = BufferedFrame(sequence, timestampUs, pcmBytes)
        }

        // Prevent runaway growth on severe burst
        while (queue.size > 80) {
            val droppedKey = queue.firstKey()
            queue.remove(droppedKey)
            nextExpectedSeq = droppedKey + 1
        }
    }

    fun popNext(
        targetBufferMs: Int,
        adaptive: Boolean
    ): PopResult? = synchronized(lock) {
        val effectiveTargetMs = if (adaptive) {
            val adaptiveFloor = (jitterUs / 1000.0 * 2.2 + 10.0).toInt().coerceIn(15, 110)
            maxOf(targetBufferMs, adaptiveFloor)
        } else {
            targetBufferMs.coerceIn(10, 150)
        }

        val currentFillMs = queue.size * frameDurationMs.toFloat()

        if (!primed) {
            if (currentFillMs < effectiveTargetMs) {
                return@synchronized null
            }
            primed = true
            nextExpectedSeq = queue.firstKey()
        }

        if (queue.isEmpty()) {
            // Buffer underrun -> synthesize smooth decay PLC frame or re-prime if prolonged
            consecutiveConcealed++
            if (consecutiveConcealed > 8) {
                primed = false
                lastValidFrame.fill(0)
                return@synchronized null
            }
            packetsLost++
            packetsRecovered++
            val concealed = synthesizePlcFrame(lastValidFrame, consecutiveConcealed)
            lastValidFrame = concealed
            return@synchronized PopResult(
                pcmBytes = concealed,
                wasConcealed = true,
                bufferFillMs = 0f,
                jitterMs = (jitterUs / 1000.0).toFloat(),
                packetsReceived = packetsReceived,
                packetsLost = packetsLost,
                packetsRecovered = packetsRecovered
            )
        }

        val cursor = nextExpectedSeq ?: queue.firstKey()
        val exact = queue.remove(cursor)
        if (exact != null) {
            nextExpectedSeq = cursor + 1
            consecutiveConcealed = 0
            lastValidFrame = exact.pcmBytes
            return@synchronized PopResult(
                pcmBytes = exact.pcmBytes,
                wasConcealed = false,
                bufferFillMs = queue.size * frameDurationMs.toFloat(),
                jitterMs = (jitterUs / 1000.0).toFloat(),
                packetsReceived = packetsReceived,
                packetsLost = packetsLost,
                packetsRecovered = packetsRecovered
            )
        }

        // Missing sequence number while future packets exist -> PLC frame!
        val firstAvailable = queue.firstKey()
        if (firstAvailable - cursor > 12) {
            // Large gap (e.g., sender restarted): jump cursor forward cleanly
            val jumped = queue.remove(firstAvailable)!!
            packetsLost += (firstAvailable - cursor)
            nextExpectedSeq = firstAvailable + 1
            consecutiveConcealed = 0
            lastValidFrame = jumped.pcmBytes
            return@synchronized PopResult(
                pcmBytes = jumped.pcmBytes,
                wasConcealed = false,
                bufferFillMs = queue.size * frameDurationMs.toFloat(),
                jitterMs = (jitterUs / 1000.0).toFloat(),
                packetsReceived = packetsReceived,
                packetsLost = packetsLost,
                packetsRecovered = packetsRecovered
            )
        }

        nextExpectedSeq = cursor + 1
        consecutiveConcealed++
        packetsLost++
        packetsRecovered++
        val concealed = synthesizePlcFrame(lastValidFrame, consecutiveConcealed)
        lastValidFrame = concealed
        PopResult(
            pcmBytes = concealed,
            wasConcealed = true,
            bufferFillMs = queue.size * frameDurationMs.toFloat(),
            jitterMs = (jitterUs / 1000.0).toFloat(),
            packetsReceived = packetsReceived,
            packetsLost = packetsLost,
            packetsRecovered = packetsRecovered
        )
    }

    fun currentFillMs(): Float = synchronized(lock) {
        queue.size * frameDurationMs.toFloat()
    }

    fun clear() = synchronized(lock) {
        queue.clear()
        nextExpectedSeq = null
        lastValidFrame.fill(0)
        consecutiveConcealed = 0
        primed = false
        lastArrivalUs = -1L
        lastSenderTsUs = -1L
        jitterUs = 0.0
    }

    private fun synthesizePlcFrame(previous: ByteArray, step: Int): ByteArray {
        val out = ByteArray(previous.size)
        val gain = when (step) {
            1 -> 0.78f
            2 -> 0.56f
            3 -> 0.35f
            4 -> 0.18f
            else -> 0.06f
        }
        var i = 0
        while (i + 1 < previous.size) {
            val lo = previous[i].toInt() and 0xFF
            val hi = previous[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val scaled = (sample * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i] = (scaled and 0xFF).toByte()
            out[i + 1] = ((scaled shr 8) and 0xFF).toByte()
            i += 2
        }
        return out
    }
}
