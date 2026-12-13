package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures 48 kHz Stereo 16-bit PCM from Android microphone when user explicitly grants RECORD_AUDIO
 * and enables Phone Mic uplink to the paired laptop.
 */
class AudioMicUploader(
    private val onMicFrame: (pcmBytes: ByteArray, timestampUs: Long) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var captureThread: Thread? = null

    @Volatile
    private var micGain: Float = 0.75f

    fun setGain(gain: Float) {
        micGain = gain.coerceIn(0f, 1.5f)
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running.getAndSet(true)) return
        captureThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val sampleRate = 48000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(1920)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull() ?: run {
                running.set(false)
                return@Thread
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                running.set(false)
                return@Thread
            }

            val monoBuf = ByteArray(480) // 5 ms mono @ 48 kHz = 240 samples * 2 bytes
            val stereoBuf = ByteArray(960) // upmixed to stereo 48 kHz for symmetric pipeline
            runCatching {
                recorder.startRecording()
                while (running.get()) {
                    val read = recorder.read(monoBuf, 0, monoBuf.size)
                    if (read < 0) break
                    if (read > 0) {
                        val gain = micGain
                        var i = 0
                        var outIdx = 0
                        while (i + 1 < read && outIdx + 3 < stereoBuf.size) {
                            val raw = ((monoBuf[i + 1].toInt() shl 8) or (monoBuf[i].toInt() and 0xFF))
                            val scaled = (raw * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            val lo = (scaled and 0xFF).toByte()
                            val hi = ((scaled shr 8) and 0xFF).toByte()
                            stereoBuf[outIdx] = lo
                            stereoBuf[outIdx + 1] = hi
                            stereoBuf[outIdx + 2] = lo
                            stereoBuf[outIdx + 3] = hi
                            i += 2
                            outIdx += 4
                        }
                        if (outIdx > 0) {
                            onMicFrame(stereoBuf.copyOf(outIdx), System.nanoTime() / 1000L)
                        }
                    }
                }
            }
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }, "FamSound-MicCapture").apply { start() }
    }

    fun stop() {
        running.set(false)
        captureThread?.join(400)
        captureThread = null
    }
}
