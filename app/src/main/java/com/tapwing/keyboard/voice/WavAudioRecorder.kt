// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Process
import android.util.Log
import com.tapwing.keyboard.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

enum class WavStopReason {
    USER_STOP,
    MAX_DURATION_REACHED,
    SILENCE_TIMEOUT,
    AUDIO_FOCUS_LOST,
    DEVICE_DISCONNECTED,
    RECORD_ERROR
}

data class WavRecordingResult(
    val file: File,
    val durationMs: Long,
    val peakSampleAbs: Int,
    val stopReason: WavStopReason = WavStopReason.USER_STOP,
    val totalPcmBytes: Long = 0L,
    val voicedFrames: Int = -1,
    val isTooShort: Boolean = durationMs < MIN_VALID_SPEECH_MS,
    val isSilent: Boolean = peakSampleAbs < MIN_SPEECH_PEAK_ABS ||
        (voicedFrames in 0 until MIN_VOICED_FRAMES)
) {
    val hasVoicedSpeech: Boolean
        get() = voicedFrames < 0 || voicedFrames >= MIN_VOICED_FRAMES

    /**
     * Unified capture gate shared by production and debug evaluation:
     * rejects too-short captures, pure silence, and isolated stop-tap transients
     * while preserving genuine quiet human speech with sustained voiced frames.
     */
    fun shouldRejectCapture(): Boolean = isTooShort || isSilent || !hasVoicedSpeech

    companion object {
        const val MIN_VALID_SPEECH_MS: Long = 220L
        const val MIN_SPEECH_PEAK_ABS: Int = 45
        const val MIN_VOICED_FRAMES: Int = 3

        /** Milliseconds of PCM bytes since the last voiced frame ended. */
        internal fun silenceMsSinceLastVoiced(totalBytes: Long, lastActivityEnd: Long): Long =
            (totalBytes - lastActivityEnd).coerceAtLeast(0L) * 1_000L / WavHeaderUtil.PCM_BYTES_PER_SECOND

        /**
         * Silence auto-stop decision (Issue #321): never when disabled
         * ([timeoutMs] <= 0), never before any voiced speech (initial silence
         * must not kill the capture), and never when a manual stop was
         * requested — a manual stop always wins over the silence timer,
         * even if it arrives while a frame is being read. Otherwise stops
         * once the configured silence has elapsed.
         */
        internal fun shouldAutoStopForSilence(
            timeoutMs: Long,
            silenceMs: Long,
            hasVoicedSpeech: Boolean,
            manualStopRequested: Boolean = false
        ): Boolean =
            !manualStopRequested && timeoutMs > 0 && hasVoicedSpeech && silenceMs >= timeoutMs
    }
}

/**
 * High-quality 16 kHz Mono 16-bit PCM WAV audio recorder using Android's VOICE_RECOGNITION
 * source, with audio focus, Bluetooth headset routing, urgent audio thread priority,
 * non-blocking PCM/chunk dispatch channels, and optional noise suppression / gain control.
 */
class WavAudioRecorder(
    context: Context? = null
) {

    private val appContext: Context? = context?.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal class Capture(val file: File) {
        @Volatile var stop = false
        @Volatile var paused = false
        @Volatile var stopReason: WavStopReason = WavStopReason.USER_STOP
        lateinit var job: Job
        var result: WavRecordingResult? = null
    }

    private val microphone = Mutex()
    @Volatile
    private var current: Capture? = null

    fun setPaused(paused: Boolean): Boolean {
        val capture = current ?: return false
        capture.paused = paused
        return true
    }

    fun isPaused(): Boolean = current?.paused == true

    @SuppressLint("MissingPermission")
    fun start(
        outputFile: File,
        onRmsDb: (Float) -> Unit,
        onElapsedSeconds: (Int) -> Unit,
        onError: (String) -> Unit,
        onReady: () -> Unit = {},
        onPcm: ((ByteArray, Int) -> Unit)? = null,
        canScheduleChunk: (() -> Boolean)? = null,
        onSpeechChunk: ((File) -> Unit)? = null,
        skipFinalTrim: Boolean = false,
        chunkSoftMaxSeconds: Int = 16,
        chunkHardMaxSeconds: Int = 24,
        maxDurationSeconds: Int = DEFAULT_MAX_DURATION_SECONDS,
        maxPcmBytes: Long = maxDurationSeconds.toLong() * PCM_BYTES_PER_SECOND,
        silenceAutoStopMs: Long = 0L,
        onAutoStop: ((WavStopReason) -> Unit)? = null
    ): Boolean {
        if (current != null) return false
        val capture = Capture(outputFile)
        current = capture
        capture.job = scope.launch {
            try {
                microphone.withLock {
                    if (!capture.stop) {
                        capture.result = record(
                            capture, onReady, onRmsDb, onElapsedSeconds,
                            onPcm, canScheduleChunk, onSpeechChunk, skipFinalTrim,
                            chunkSoftMaxSeconds, chunkHardMaxSeconds,
                            maxDurationSeconds, maxPcmBytes, silenceAutoStopMs, onAutoStop
                        )
                    }
                }
            } catch (ce: CancellationException) {
                if (current === capture) current = null
                try { capture.file.delete() } catch (_: Throwable) {}
                throw ce
            } catch (ex: Exception) {
                Log.w(TAG, "Microphone capture failed", ex)
                if (current === capture) current = null
                try { capture.file.delete() } catch (_: Throwable) {}
                onError("Microphone unavailable")
            } finally {
                if (capture.result == null && current === capture) {
                    current = null
                }
            }
        }
        return true
    }

    @SuppressLint("MissingPermission")
    private suspend fun record(
        capture: Capture,
        onReady: () -> Unit,
        onRmsDb: (Float) -> Unit,
        onElapsedSeconds: (Int) -> Unit,
        onPcm: ((ByteArray, Int) -> Unit)?,
        canScheduleChunk: (() -> Boolean)?,
        onSpeechChunk: ((File) -> Unit)?,
        skipFinalTrim: Boolean,
        chunkSoftMaxSeconds: Int,
        chunkHardMaxSeconds: Int,
        maxDurationSeconds: Int,
        maxPcmBytes: Long,
        silenceAutoStopMs: Long,
        onAutoStop: ((WavStopReason) -> Unit)?
    ): WavRecordingResult {
        val audioSession = acquireAudioRoutingAndFocus(appContext, capture, onAutoStop)
        if (audioSession.focusDenied) {
            // AudioHardening (Issue #354): never start a capture whose
            // exclusive focus was denied or whose request failed — that
            // used to record silently. Release the routing acquired above
            // and surface the failure via onError in start()'s catch.
            releaseAudioRoutingAndFocus(audioSession)
            error("Audio focus denied")
        }
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        check(minBuffer > 0)
        val preferCommunication = audioSession.usedBluetoothSco || audioSession.usedCommunicationDevice
        val (recorder, _) = checkNotNull(
            createBestAudioRecord(
                bufferSize = maxOf(minBuffer * 4, SAMPLE_RATE * 2),
                preferCommunicationSource = preferCommunication
            )
        )
        val sessionId = recorder.audioSessionId
        val noiseSuppression = runCatching {
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()
        val gainControl = runCatching {
            if (AutomaticGainControl.isAvailable()) {
                AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()
        val echoCanceler = runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()

        val pcmChannel = onPcm?.let {
            Channel<ByteArray>(capacity = 320, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        }
        val pcmWorker = if (pcmChannel != null) {
            scope.launch(Dispatchers.IO) {
                for (frame in pcmChannel) {
                    runCatchingCancellable { onPcm.invoke(frame, frame.size) }
                }
            }
        } else null

        val chunkChannel = onSpeechChunk?.let {
            Channel<LongRange>(capacity = 16)
        }
        val chunkWorker = if (chunkChannel != null) {
            scope.launch(Dispatchers.IO) {
                for (range in chunkChannel) {
                    runCatchingCancellable {
                        val part = copySpeechChunkFromFile(capture.file, range)
                        onSpeechChunk.invoke(part)
                    }.onFailure { err ->
                        Log.w(TAG, "Chunk dispatch failed", err)
                    }
                }
            }
        } else null

        val previousPriority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) } catch (_: Throwable) {}

        try {
            return RandomAccessFile(capture.file, "rw").use { wav ->
                wav.write(ByteArray(WAV_HEADER_BYTES))
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                onReady()
                val pcm = ShortArray(READ_CHUNK_SAMPLES)
                val bytes = ByteArray(pcm.size * 2)
                var totalBytes = 0L
                var peak = 0
                var firstActivity = -1L
                var lastActivityEnd = 0L
                var voicedFrames = 0
                var reportedSeconds = 0
                val vad = AdaptiveSpeechDetector()
                val boundaries = onSpeechChunk?.let {
                    SpeechChunkBoundaries(
                        softMaxSeconds = chunkSoftMaxSeconds,
                        hardMaxSeconds = chunkHardMaxSeconds
                    )
                }

                while (!capture.stop) {
                    val read = recorder.read(pcm, 0, pcm.size)
                    check(read >= 0) { "AudioRecord read error $read" }
                    if (read == 0) continue
                    if (capture.paused) {
                        onRmsDb(0f)
                        continue
                    }
                    var sumSquares = 0.0
                    var framePeak = 0
                    var zeroCrossings = 0
                    var prevSample = 0
                    for (i in 0 until read) {
                        val sample = pcm[i].toInt()
                        framePeak = maxOf(framePeak, abs(sample))
                        sumSquares += sample.toDouble() * sample
                        if (i > 0 && ((sample >= 0 && prevSample < 0) || (sample < 0 && prevSample >= 0))) {
                            zeroCrossings++
                        }
                        prevSample = sample
                        writeShortLE(bytes, i * 2, sample)
                    }
                    peak = maxOf(peak, framePeak)
                    val byteCount = read * 2
                    val rms = sqrt(sumSquares / read).coerceAtLeast(1.0)
                    val zcr = if (read > 1) zeroCrossings.toDouble() / (read - 1) else 0.0
                    val voiced = vad.observe(rms, zcr)
                    val hasSignal = vad.hasSignal(framePeak)
                    if (voiced) {
                        voicedFrames++
                        if (firstActivity < 0) firstActivity = totalBytes
                        lastActivityEnd = totalBytes + byteCount
                    }
                    val effectiveMaxBytes = minOf(
                        maxPcmBytes.coerceAtLeast(PCM_BYTES_PER_SECOND * 5L),
                        maxDurationSeconds.coerceAtLeast(5).toLong() * PCM_BYTES_PER_SECOND
                    )
                    if (totalBytes + byteCount >= effectiveMaxBytes) {
                        val remaining = (effectiveMaxBytes - totalBytes).toInt().coerceIn(0, byteCount)
                        if (remaining > 0) {
                            wav.write(bytes, 0, remaining)
                            totalBytes += remaining
                        }
                        capture.stopReason = WavStopReason.MAX_DURATION_REACHED
                        capture.stop = true
                        onAutoStop?.invoke(WavStopReason.MAX_DURATION_REACHED)
                        break
                    }
                    if (WavRecordingResult.shouldAutoStopForSilence(
                            timeoutMs = silenceAutoStopMs,
                            silenceMs = WavRecordingResult.silenceMsSinceLastVoiced(totalBytes + byteCount, lastActivityEnd),
                            hasVoicedSpeech = voicedFrames > 0,
                            manualStopRequested = capture.stop
                        )
                    ) {
                        wav.write(bytes, 0, byteCount)
                        totalBytes += byteCount
                        capture.stopReason = WavStopReason.SILENCE_TIMEOUT
                        capture.stop = true
                        onAutoStop?.invoke(WavStopReason.SILENCE_TIMEOUT)
                        break
                    }
                    pcmChannel?.trySend(bytes.copyOf(byteCount))
                    wav.write(bytes, 0, byteCount)
                    totalBytes += byteCount
                    boundaries?.observe(
                        totalBytes, voiced = voiced, decoderReady = canScheduleChunk?.invoke() == true,
                        hasSignal = hasSignal
                    )?.let { range -> chunkChannel?.trySend(range) }

                    val db = (20.0 * log10(rms / 32768.0)).toFloat()
                    onRmsDb(((db + 55f) / 4.2f).coerceIn(0f, 12f))
                    val seconds = (totalBytes / PCM_BYTES_PER_SECOND).toInt()
                    if (seconds != reportedSeconds) {
                        reportedSeconds = seconds
                        onElapsedSeconds(seconds)
                    }
                }
                boundaries?.tail(totalBytes)?.let { range ->
                    chunkChannel?.trySend(range)
                }
                pcmChannel?.close()
                chunkChannel?.close()
                pcmWorker?.join()
                chunkWorker?.join()

                val usedBytes = if (!skipFinalTrim && firstActivity >= 0 && totalBytes <= MAX_TRIM_BYTES) {
                    trimQuietEdges(wav, totalBytes, firstActivity, lastActivityEnd)
                } else totalBytes
                WavHeaderUtil.writeWavHeader(wav, usedBytes)
                val durationMs = usedBytes * 1_000 / PCM_BYTES_PER_SECOND
                WavRecordingResult(
                    file = capture.file,
                    durationMs = durationMs,
                    peakSampleAbs = peak,
                    stopReason = capture.stopReason,
                    totalPcmBytes = usedBytes,
                    voicedFrames = voicedFrames
                )
            }
        } finally {
            pcmChannel?.close()
            chunkChannel?.close()
            if (previousPriority != null) {
                try { Process.setThreadPriority(previousPriority) } catch (_: Throwable) {}
            }
            try { recorder.stop() } catch (_: Throwable) {}
            try { echoCanceler?.release() } catch (_: Throwable) {}
            try { gainControl?.release() } catch (_: Throwable) {}
            try { noiseSuppression?.release() } catch (_: Throwable) {}
            recorder.release()
            releaseAudioRoutingAndFocus(audioSession)
        }
    }

    private fun copySpeechChunkFromFile(file: File, range: LongRange): File {
        val part = File.createTempFile("tapwing_voice_chunk_", ".wav", file.parentFile)
        try {
            RandomAccessFile(file, "r").use { source ->
                source.seek(WAV_HEADER_BYTES + range.first)
                RandomAccessFile(part, "rw").use { target ->
                    var remaining = range.last - range.first + 1
                    WavHeaderUtil.writeWavHeader(target, remaining)
                    val buffer = ByteArray(16_384)
                    while (remaining > 0) {
                        val count = minOf(remaining, buffer.size.toLong()).toInt()
                        source.readFully(buffer, 0, count)
                        target.write(buffer, 0, count)
                        remaining -= count
                    }
                }
            }
            return part
        } catch (error: Exception) {
            part.delete()
            throw error
        }
    }

    private fun trimQuietEdges(wav: RandomAccessFile, total: Long, first: Long, last: Long): Long {
        val start = (first - EDGE_PADDING_BYTES).coerceAtLeast(0)
        val end = (last + EDGE_PADDING_BYTES).coerceAtMost(total)
        val length = end - start
        if (start > 0) {
            val buffer = ByteArray(16_384)
            var copied = 0L
            while (copied < length) {
                val count = (length - copied).coerceAtMost(buffer.size.toLong()).toInt()
                wav.seek(WAV_HEADER_BYTES + start + copied)
                wav.readFully(buffer, 0, count)
                wav.seek(WAV_HEADER_BYTES + copied)
                wav.write(buffer, 0, count)
                copied += count
            }
        }
        wav.setLength(WAV_HEADER_BYTES + length)
        return length
    }

    suspend fun stopAndGetResult(): WavRecordingResult? {
        val capture = current ?: return null
        capture.stop = true
        capture.job.join()
        if (current !== capture) return null
        current = null
        return capture.result.also { if (it == null) capture.file.delete() }
    }

    fun cancelAndDelete() {
        val capture = current ?: return
        current = null
        capture.stop = true
        // Wait for the reader to close before unlinking its file.
        scope.launch {
            capture.job.join()
            capture.file.delete()
        }
    }

    fun close() {
        val capture = current
        current = null
        capture?.stop = true
        scope.cancel()
        try { capture?.file?.delete() } catch (_: Throwable) {}
    }

    @SuppressLint("MissingPermission")
    private fun createBestAudioRecord(
        bufferSize: Int,
        preferCommunicationSource: Boolean = false
    ): Pair<AudioRecord, String>? {
        val sources = if (preferCommunicationSource) {
            listOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION to "VOICE_COMMUNICATION",
                MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
                MediaRecorder.AudioSource.MIC to "MIC"
            )
        } else {
            listOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
                MediaRecorder.AudioSource.MIC to "MIC"
            )
        }
        for ((src, name) in sources) {
            val rec = runCatching {
                AudioRecord(src, SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT, bufferSize)
            }.getOrNull()
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                return rec to name
            }
            try { rec?.release() } catch (_: Throwable) {}
        }
        return null
    }

    private fun writeShortLE(buf: ByteArray, offset: Int, v: Int) {
        buf[offset] = (v and 0xFF).toByte()
        buf[offset + 1] = ((v shr 8) and 0xFF).toByte()
    }

    companion object {
        private const val TAG = "TapwingVoice"
        const val SAMPLE_RATE = 16_000

        /** AudioHardening audit (Issue #354): only an explicit grant counts. */
        internal fun isFocusGranted(requestResult: Int): Boolean =
            requestResult == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

        /** Focus loss (permanent or transient) stops the capture; ducking and
         *  gains do not. Pure, so the state transition is unit-testable. */
        internal fun shouldStopForFocusChange(change: Int): Boolean =
            change == AudioManager.AUDIOFOCUS_LOSS ||
                change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT

        /** A removed device stops the capture only when it is the active
         *  Bluetooth/SCO device or any Bluetooth input device. */
        internal fun shouldStopForDeviceRemoval(
            removedIds: Set<Int>,
            removedTypes: Set<Int>,
            activeBtDeviceId: Int?
        ): Boolean =
            (activeBtDeviceId != null && activeBtDeviceId in removedIds) ||
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO in removedTypes ||
                AudioDeviceInfo.TYPE_BLE_HEADSET in removedTypes
        const val DEFAULT_MAX_DURATION_SECONDS = 360
        private const val PCM_BYTES_PER_SECOND = SAMPLE_RATE * 2L
        private const val EDGE_PADDING_BYTES = PCM_BYTES_PER_SECOND * 3 / 10
        private const val MAX_TRIM_BYTES = PCM_BYTES_PER_SECOND * 45L
        private const val WAV_HEADER_BYTES = 44
        private const val READ_CHUNK_SAMPLES = SAMPLE_RATE / 20 // ~50ms per read for snappy live streaming & VU
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }
}
