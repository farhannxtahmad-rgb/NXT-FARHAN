package com.example.protocol

import kotlin.math.abs

/**
 * NTP-style 4-timestamp clock offset, RTT, and drift estimator.
 * Computes offset = ((t2 - t1) + (t3 - t4)) / 2 in microseconds,
 * filtering out Wi-Fi queuing spikes by favoring minimal-RTT samples.
 */
class ClockSynchronizer {
    data class SyncSnapshot(
        val offsetUs: Long = 0L,
        val rttMs: Float = 0f,
        val driftPpm: Float = 0f,
        val sampleCount: Int = 0
    )

    private val lock = Any()
    private var bestRttUs: Long = Long.MAX_VALUE
    private var smoothedOffsetUs: Double = 0.0
    private var smoothedRttUs: Double = 0.0
    private var initialOffsetUs: Long? = null
    private var initialTimeUs: Long = 0L
    private var lastOffsetUs: Long = 0L
    private var lastTimeUs: Long = 0L
    private var driftPpm: Float = 0f
    private var sampleCount: Int = 0

    fun recordSample(t1Us: Long, t2Us: Long, t3Us: Long, t4Us: Long): SyncSnapshot = synchronized(lock) {
        val rttUs = ((t4Us - t1Us) - (t3Us - t2Us)).coerceAtLeast(100L)
        val rawOffsetUs = ((t2Us - t1Us) + (t3Us - t4Us)) / 2L

        if (sampleCount == 0) {
            smoothedOffsetUs = rawOffsetUs.toDouble()
            smoothedRttUs = rttUs.toDouble()
            bestRttUs = rttUs
            initialOffsetUs = rawOffsetUs
            initialTimeUs = t4Us
        } else {
            // Decay bestRtt slowly so network shifts are still tracked
            bestRttUs = ((bestRttUs * 0.995) + (rttUs * 0.005)).toLong().coerceAtLeast(100L)
            smoothedRttUs = smoothedRttUs * 0.85 + rttUs * 0.15

            // Weight lowest-RTT samples heavily to reject asymmetric Wi-Fi buffer bloat
            val weight = if (rttUs <= bestRttUs * 1.35) 0.25 else 0.04
            smoothedOffsetUs = smoothedOffsetUs * (1.0 - weight) + rawOffsetUs * weight
        }

        val currentOffset = smoothedOffsetUs.toLong()
        if (sampleCount >= 4 && t4Us > initialTimeUs + 2_000_000L) {
            val baseOffset = initialOffsetUs ?: currentOffset
            val dtUs = (t4Us - initialTimeUs).toDouble()
            val dOffsetUs = (currentOffset - baseOffset).toDouble()
            val instantPpm = ((dOffsetUs / dtUs) * 1_000_000.0).toFloat().coerceIn(-500f, 500f)
            driftPpm = driftPpm * 0.8f + instantPpm * 0.2f
        }

        lastOffsetUs = currentOffset
        lastTimeUs = t4Us
        sampleCount++

        SyncSnapshot(
            offsetUs = currentOffset,
            rttMs = (smoothedRttUs / 1000.0).toFloat(),
            driftPpm = driftPpm,
            sampleCount = sampleCount
        )
    }

    fun reset() = synchronized(lock) {
        bestRttUs = Long.MAX_VALUE
        smoothedOffsetUs = 0.0
        smoothedRttUs = 0.0
        initialOffsetUs = null
        initialTimeUs = 0L
        lastOffsetUs = 0L
        lastTimeUs = 0L
        driftPpm = 0f
        sampleCount = 0
    }

    fun snapshot(): SyncSnapshot = synchronized(lock) {
        SyncSnapshot(
            offsetUs = smoothedOffsetUs.toLong(),
            rttMs = (smoothedRttUs / 1000.0).toFloat(),
            driftPpm = driftPpm,
            sampleCount = sampleCount
        )
    }

    fun computePlaybackRate(
        bufferFillMs: Float,
        targetBufferMs: Float,
        driftCorrectionEnabled: Boolean
    ): Float {
        if (!driftCorrectionEnabled) return 1.0f
        val errorMs = bufferFillMs - targetBufferMs
        if (abs(errorMs) < 2.5f) return 1.0f
        // Subtle +/-0.4% speed adjustment keeps pitch transparent while draining/filling smoothly
        val adjustment = (errorMs * 0.00025f).coerceIn(-0.004f, 0.004f)
        return 1.0f + adjustment
    }
}
