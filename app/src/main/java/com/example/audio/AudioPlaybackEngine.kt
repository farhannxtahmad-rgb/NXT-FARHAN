package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import com.example.protocol.ClockSynchronizer
import com.example.protocol.JitterBuffer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Low-latency 48 kHz Stereo 16-bit PCM AudioTrack playback engine.
 * Features adaptive jitter buffering, PLC concealment, PlaybackParams drift correction,
 * independent volume/mute control without playback interruption, and live PCM metering.
 */
class AudioPlaybackEngine(
    private val jitterBuffer: JitterBuffer,
    private val clockSynchronizer: ClockSynchronizer
) {
    data class PlaybackMetrics(
        val isPlaying: Boolean = false,
        val bufferFillMs: Float = 0f,
        val jitterMs: Float = 0f,
        val packetsReceived: Long = 0L,
        val packetsLost: Long = 0L,
        val packetsRecovered: Long = 0L,
        val rmsLeft: Float = 0f,
        val rmsRight: Float = 0f,
        val spectrumBands: List<Float> = List(24) { 0f }
    )

    private val _metrics = MutableStateFlow(PlaybackMetrics())
    val metrics: StateFlow<PlaybackMetrics> = _metrics.asStateFlow()

    private val running = AtomicBoolean(false)
    private var playbackThread: Thread? = null
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var targetBufferMs: Int = 35
    @Volatile
    private var calibrationOffsetMs: Int = 0
    @Volatile
    private var adaptiveBuffering: Boolean = true
    @Volatile
    private var driftCorrection: Boolean = true
    @Volatile
    private var lowLatencyMode: Boolean = true
    @Volatile
    private var androidVolume: Float = 0.85f
    @Volatile
    private var androidMuted: Boolean = false

    fun updateSyncConfig(
        targetBufferMs: Int,
        calibrationOffsetMs: Int,
        adaptiveBuffering: Boolean,
        driftCorrection: Boolean,
        lowLatencyMode: Boolean
    ) {
        this.targetBufferMs = targetBufferMs
        this.calibrationOffsetMs = calibrationOffsetMs
        this.adaptiveBuffering = adaptiveBuffering
        this.driftCorrection = driftCorrection
        this.lowLatencyMode = lowLatencyMode
    }

    fun setVolume(volume: Float, muted: Boolean) {
        androidVolume = volume.coerceIn(0f, 1f)
        androidMuted = muted
        val effective = if (muted) 0f else androidVolume
        runCatching { audioTrack?.setVolume(effective) }
    }

    fun start() {
        if (running.getAndSet(true)) return
        playbackThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            runPlaybackLoop()
        }, "FamSound-AudioTrack").apply { start() }
    }

    fun stop() {
        running.set(false)
        playbackThread?.interrupt()
        playbackThread?.join(500)
        playbackThread = null
        releaseTrack()
        jitterBuffer.clear()
        _metrics.value = PlaybackMetrics()
    }

    /**
     * Plays a crisp 880 Hz 35 ms calibration tick directly through AudioTrack
     * so users can align speaker phase by ear against the laptop tick.
     */
    fun playCalibrationTick() {
        Thread({
            val sampleRate = 48000
            val frames = (sampleRate * 0.04).toInt() // 40 ms
            val pcm = ByteArray(frames * 4)
            for (i in 0 until frames) {
                val env = 1.0 - (i.toDouble() / frames)
                val s = (sin(2.0 * PI * 880.0 * i / sampleRate) * 14000.0 * env).toInt().toShort()
                val lo = (s.toInt() and 0xFF).toByte()
                val hi = ((s.toInt() shr 8) and 0xFF).toByte()
                val idx = i * 4
                pcm[idx] = lo
                pcm[idx + 1] = hi
                pcm[idx + 2] = lo
                pcm[idx + 3] = hi
            }
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return@Thread
            runCatching {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf, pcm.size))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                try {
                    if (track.state == AudioTrack.STATE_INITIALIZED) {
                        track.setVolume(if (androidMuted) 0f else androidVolume)
                        track.write(pcm, 0, pcm.size)
                        track.play()
                        Thread.sleep(60)
                        runCatching { track.stop() }
                    }
                } finally {
                    runCatching { track.release() }
                }
            }
        }, "FamSound-CalTick").start()
    }

    private fun runPlaybackLoop() {
        val sampleRate = 48000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3840)

        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && lowLatencyMode) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val track = runCatching { builder.build() }.getOrNull()
        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track?.release() }
            running.set(false)
            return
        }
        audioTrack = track
        runCatching {
            track.setVolume(if (androidMuted) 0f else androidVolume)
            track.play()
        }.onFailure {
            releaseTrack()
            running.set(false)
            return
        }

        var frameCounter = 0
        var lastRateUpdateMs = System.currentTimeMillis()

        try {
            while (running.get()) {
                val effectiveTarget = (targetBufferMs + calibrationOffsetMs).coerceIn(10, 200)
                val result = jitterBuffer.popNext(effectiveTarget, adaptiveBuffering)
                if (result != null) {
                    val written = runCatching {
                        track.write(result.pcmBytes, 0, result.pcmBytes.size)
                    }.getOrDefault(AudioTrack.ERROR_INVALID_OPERATION)
                    if (written < 0) {
                        break
                    }
                    frameCounter++

                    if (frameCounter % 4 == 0) {
                        val (lRms, rRms, bands) = analyzePcm(result.pcmBytes)
                        _metrics.value = PlaybackMetrics(
                            isPlaying = true,
                            bufferFillMs = result.bufferFillMs,
                            jitterMs = result.jitterMs,
                            packetsReceived = result.packetsReceived,
                            packetsLost = result.packetsLost,
                            packetsRecovered = result.packetsRecovered,
                            rmsLeft = lRms,
                            rmsRight = rRms,
                            spectrumBands = bands
                        )
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastRateUpdateMs >= 250L) {
                        lastRateUpdateMs = now
                        val rate = clockSynchronizer.computePlaybackRate(
                            bufferFillMs = result.bufferFillMs,
                            targetBufferMs = effectiveTarget.toFloat(),
                            driftCorrectionEnabled = driftCorrection
                        )
                        runCatching {
                            val params = track.playbackParams
                            if (abs(params.speed - rate) > 0.0005f) {
                                params.speed = rate
                                track.playbackParams = params
                            }
                        }
                    }
                } else {
                    // Waiting for jitter buffer to prime
                    if (frameCounter % 6 == 0) {
                        _metrics.value = _metrics.value.copy(
                            isPlaying = false,
                            bufferFillMs = jitterBuffer.currentFillMs(),
                            rmsLeft = 0f,
                            rmsRight = 0f,
                            spectrumBands = List(24) { 0f }
                        )
                    }
                    frameCounter++
                    if (runCatching { Thread.sleep(5) }.isFailure) {
                        break
                    }
                }
            }
        } finally {
            releaseTrack()
            running.set(false)
        }
    }

    private fun releaseTrack() {
        val track = audioTrack
        audioTrack = null
        if (track != null) {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private fun analyzePcm(pcm: ByteArray): Triple<Float, Float, List<Float>> {
        var sumSqL = 0.0
        var sumSqR = 0.0
        var samples = 0
        val bandAccum = FloatArray(24)
        val bandCounts = IntArray(24)

        var i = 0
        while (i + 3 < pcm.size) {
            val l = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toFloat() / 32768f
            val r = ((pcm[i + 3].toInt() shl 8) or (pcm[i + 2].toInt() and 0xFF)).toFloat() / 32768f
            sumSqL += l * l
            sumSqR += r * r
            val band = samples % 24
            bandAccum[band] += abs((l + r) * 0.5f)
            bandCounts[band]++
            samples++
            i += 4
        }

        val rmsL = if (samples > 0) sqrt(sumSqL / samples).toFloat().coerceIn(0f, 1f) else 0f
        val rmsR = if (samples > 0) sqrt(sumSqR / samples).toFloat().coerceIn(0f, 1f) else 0f
        val bands = List(24) { idx ->
            val count = bandCounts[idx].coerceAtLeast(1)
            ((bandAccum[idx] / count) * 2.8f).coerceIn(0.04f, 1f)
        }
        return Triple(rmsL, rmsR, bands)
    }
}
