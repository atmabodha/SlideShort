package com.example.engine

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Call-safe PCM WAV voiceover recorder supporting start, pause, resume, and retake.
 *
 * Hardware citizenship guarantees:
 * - Never touches or opens the camera.
 * - Immediately releases AudioRecord hardware and abandons audio focus whenever paused,
 *   backgrounded, silenced by the OS, or when audio focus is lost (e.g., incoming phone call,
 *   WhatsApp voice/video call, or another communication app).
 * - Refuses to grab the microphone if a voice/VoIP call is already active.
 */
class VoiceRecorderEngine(private val context: Context) {

    companion object {
        const val SAMPLE_RATE = 44_100
        const val CHANNELS = 1
        const val BITS_PER_SAMPLE = 16
        const val BYTES_PER_SAMPLE = BITS_PER_SAMPLE / 8
        const val BYTES_PER_SECOND = SAMPLE_RATE * CHANNELS * BYTES_PER_SAMPLE
        private const val WAV_HEADER_SIZE = 44
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private var outputFile: File? = null
    private var randomAccessFile: RandomAccessFile? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null
    private var activeSessionId: Int = AudioManager.AUDIO_SESSION_ID_GENERATE

    private val accumulatedPeaks = mutableListOf<Float>()
    private var lastPeakMs: Long = 0L

    @Volatile
    private var isCapturing: Boolean = false

    @Volatile
    private var totalPcmBytesWritten: Long = 0L

    @Volatile
    private var interruptionCallback: ((String) -> Unit)? = null

    private val _liveAmplitude = MutableStateFlow(0f)
    val liveAmplitude: StateFlow<Float> = _liveAmplitude.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    private val _waveformPeaks = MutableStateFlow<List<Float>>(emptyList())
    val waveformPeaks: StateFlow<List<Float>> = _waveformPeaks.asStateFlow()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> {
                if (isCapturing) {
                    val cb = interruptionCallback
                    pauseRecording()
                    cb?.invoke("Recording paused so another call or app can use the microphone.")
                }
            }
        }
    }

    fun currentRecordedDurationMs(): Long = (totalPcmBytesWritten * 1000L) / BYTES_PER_SECOND

    fun getVoiceFile(): File? = outputFile?.takeIf { it.exists() && it.length() > WAV_HEADER_SIZE }

    fun isCallActive(): Boolean {
        val mode = audioManager.mode
        return mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
    }

    @SuppressLint("MissingPermission")
    fun startNewRecording(
        scope: CoroutineScope,
        maxDurationMs: Long,
        onMaxDurationReached: () -> Unit,
        onInterrupted: (String) -> Unit,
        onError: (String) -> Unit,
    ): Boolean {
        if (isCallActive()) {
            onError("A phone or VoIP call is active. Microphone stays free for your call.")
            return false
        }

        stopAndRelease(deleteFile = true)

        val wavFile = File(context.cacheDir, "voiceover_${System.currentTimeMillis()}.wav")
        val raf = try {
            RandomAccessFile(wavFile, "rw").apply {
                setLength(0L)
                write(ByteArray(WAV_HEADER_SIZE)) // placeholder header
            }
        } catch (_: Exception) {
            onError("Could not create temporary recording file.")
            return false
        }

        outputFile = wavFile
        randomAccessFile = raf
        totalPcmBytesWritten = 0L
        accumulatedPeaks.clear()
        lastPeakMs = 0L
        _elapsedMs.value = 0L
        _liveAmplitude.value = 0f
        _waveformPeaks.value = emptyList()

        val started = openMicAndStartCaptureLoop(
            scope = scope,
            maxDurationMs = maxDurationMs,
            onMaxDurationReached = onMaxDurationReached,
            onInterrupted = onInterrupted,
            onError = onError,
        )
        if (!started) {
            stopAndRelease(deleteFile = true)
        }
        return started
    }

    /**
     * Pauses recording and COMPLETELY releases AudioRecord hardware + audio focus so phone calls,
     * WhatsApp calls, and other apps have unobstructed access to the microphone.
     */
    fun pauseRecording() {
        releaseMicrophoneHardwareOnly()
        finalizeHeaderSafely()
    }

    /**
     * Re-opens AudioRecord hardware and seamlessly appends new PCM samples to the paused WAV file.
     */
    @SuppressLint("MissingPermission")
    fun resumeRecording(
        scope: CoroutineScope,
        maxDurationMs: Long,
        onMaxDurationReached: () -> Unit,
        onInterrupted: (String) -> Unit,
        onError: (String) -> Unit,
    ): Boolean {
        if (isCallActive()) {
            onError("A phone or VoIP call is active. Resume once your call ends.")
            return false
        }
        val raf = randomAccessFile ?: return false
        runCatching { raf.seek(WAV_HEADER_SIZE + totalPcmBytesWritten) }
        return openMicAndStartCaptureLoop(
            scope = scope,
            maxDurationMs = maxDurationMs,
            onMaxDurationReached = onMaxDurationReached,
            onInterrupted = onInterrupted,
            onError = onError,
        )
    }

    fun finishRecording(): File? {
        releaseMicrophoneHardwareOnly()
        finalizeHeaderSafely()
        runCatching { randomAccessFile?.close() }
        randomAccessFile = null
        return getVoiceFile()
    }

    fun stopAndRelease(deleteFile: Boolean = false) {
        releaseMicrophoneHardwareOnly()
        runCatching { randomAccessFile?.close() }
        randomAccessFile = null
        if (deleteFile) {
            outputFile?.let { runCatching { it.delete() } }
            outputFile = null
            totalPcmBytesWritten = 0L
            accumulatedPeaks.clear()
            lastPeakMs = 0L
            _elapsedMs.value = 0L
            _waveformPeaks.value = emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    private fun openMicAndStartCaptureLoop(
        scope: CoroutineScope,
        maxDurationMs: Long,
        onMaxDurationReached: () -> Unit,
        onInterrupted: (String) -> Unit,
        onError: (String) -> Unit,
    ): Boolean {
        releaseMicrophoneHardwareOnly()

        if (!requestAudioFocus()) {
            onError("Audio focus is currently held by another call or app.")
            return false
        }

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            abandonAudioFocus()
            onError("Microphone hardware is unavailable on this device.")
            return false
        }
        val bufferSize = (minBuf * 2).coerceAtLeast(4096)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        } catch (_: SecurityException) {
            abandonAudioFocus()
            onError("Microphone permission was not granted.")
            return false
        } catch (e: Exception) {
            abandonAudioFocus()
            onError("Failed to initialize microphone: ${e.message}")
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            abandonAudioFocus()
            onError("Could not start audio capture. Please try again.")
            return false
        }

        val raf = randomAccessFile
        if (raf == null) {
            recorder.release()
            abandonAudioFocus()
            return false
        }

        audioRecord = recorder
        activeSessionId = recorder.audioSessionId
        interruptionCallback = onInterrupted
        isCapturing = true
        registerSilencedCallback()

        try {
            recorder.startRecording()
        } catch (e: Exception) {
            releaseMicrophoneHardwareOnly()
            onError("Microphone start failed: ${e.message}")
            return false
        }

        recordingJob = scope.launch(Dispatchers.IO) {
            val shortBuf = ShortArray(2048)
            val byteBuf = ByteArray(shortBuf.size * 2)

            while (isActive && isCapturing) {
                // Proactively yield microphone if a phone or VoIP call enters active mode
                if (isCallActive()) {
                    val cb = interruptionCallback
                    releaseMicrophoneHardwareOnly()
                    finalizeHeaderSafely()
                    cb?.invoke("Recording paused automatically for your incoming call.")
                    break
                }

                val readCount = recorder.read(shortBuf, 0, shortBuf.size)
                if (readCount <= 0) continue

                var sumSq = 0.0
                for (i in 0 until readCount) {
                    val s = shortBuf[i].toDouble()
                    sumSq += s * s
                    byteBuf[i * 2] = (shortBuf[i].toInt() and 0xFF).toByte()
                    byteBuf[i * 2 + 1] = ((shortBuf[i].toInt() shr 8) and 0xFF).toByte()
                }
                val rms = sqrt(sumSq / readCount) / 32768.0
                val level = (rms * 3.4).toFloat().coerceIn(0f, 1f)
                _liveAmplitude.value = level

                val bytesToWrite = readCount * 2
                try {
                    raf.write(byteBuf, 0, bytesToWrite)
                    totalPcmBytesWritten += bytesToWrite
                } catch (_: Exception) {
                    break
                }

                val currentMs = currentRecordedDurationMs()
                _elapsedMs.value = currentMs

                if (currentMs - lastPeakMs >= 80L) {
                    lastPeakMs = currentMs
                    accumulatedPeaks.add(level)
                    if (accumulatedPeaks.size > 240) {
                        val compacted = ArrayList<Float>(120)
                        for (i in 0 until accumulatedPeaks.size step 2) {
                            val a = accumulatedPeaks[i]
                            val b = if (i + 1 < accumulatedPeaks.size) accumulatedPeaks[i + 1] else a
                            compacted.add(maxOf(a, b))
                        }
                        accumulatedPeaks.clear()
                        accumulatedPeaks.addAll(compacted)
                    }
                    _waveformPeaks.value = accumulatedPeaks.toList()
                }

                if (currentMs >= maxDurationMs) {
                    releaseMicrophoneHardwareOnly()
                    finalizeHeaderSafely()
                    onMaxDurationReached()
                    break
                }
            }
        }
        return true
    }

    private fun releaseMicrophoneHardwareOnly() {
        isCapturing = false
        interruptionCallback = null
        unregisterSilencedCallback()
        recordingJob?.cancel()
        recordingJob = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        activeSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE
        abandonAudioFocus()
        _liveAmplitude.value = 0f
    }

    private fun registerSilencedCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        unregisterSilencedCallback()
        val callback = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                if (!isCapturing) return
                val ourConfig = configs.firstOrNull { it.clientAudioSessionId == activeSessionId }
                if (ourConfig != null && ourConfig.isClientSilenced) {
                    val cb = interruptionCallback
                    pauseRecording()
                    cb?.invoke("Recording paused because another call or app requested the microphone.")
                }
            }
        }
        recordingCallback = callback
        runCatching { audioManager.registerAudioRecordingCallback(callback, null) }
    }

    private fun unregisterSilencedCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        recordingCallback?.let { cb ->
            runCatching { audioManager.unregisterAudioRecordingCallback(cb) }
        }
        recordingCallback = null
    }

    @Suppress("DEPRECATION")
    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
            audioFocusRequest = req
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            audioManager.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { req ->
                runCatching { audioManager.abandonAudioFocusRequest(req) }
            }
            audioFocusRequest = null
        } else {
            runCatching { audioManager.abandonAudioFocus(focusChangeListener) }
        }
    }

    private fun finalizeHeaderSafely() {
        val raf = randomAccessFile ?: return
        val dataSize = totalPcmBytesWritten
        runCatching {
            val currentPos = raf.filePointer
            raf.seek(0L)
            raf.write(createWavHeader(dataSize))
            raf.seek(currentPos)
        }
    }

    private fun createWavHeader(pcmDataSize: Long): ByteArray {
        val totalDataLen = pcmDataSize + 36
        val byteRate = BYTES_PER_SECOND
        val buffer = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(totalDataLen.toInt())
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1)
        buffer.putShort(CHANNELS.toShort())
        buffer.putInt(SAMPLE_RATE)
        buffer.putInt(byteRate)
        buffer.putShort((CHANNELS * BYTES_PER_SAMPLE).toShort())
        buffer.putShort(BITS_PER_SAMPLE.toShort())
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(pcmDataSize.toInt())
        return buffer.array()
    }
}
