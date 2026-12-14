package com.example.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import com.example.model.AudioMixSettings
import com.example.model.BackgroundTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.tanh

/**
 * Synchronized real-time preview player for voiceover WAV + background music file.
 * Properly requests and abandons Android audio focus so incoming phone calls, WhatsApp calls,
 * or other media apps immediately take priority without interference.
 */
class DualTrackPreviewPlayer(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    @Volatile
    private var currentMix: AudioMixSettings = AudioMixSettings()

    private var playbackJob: Job? = null
    private var voiceTrack: AudioTrack? = null
    private var scorePlayer: MediaPlayer? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            -> stop()
        }
    }

    fun updateMix(mix: AudioMixSettings) {
        currentMix = mix
        applyScoreVolume(scorePlayer, mix)
    }

    fun startMonitoringScoreOnly(track: BackgroundTrack, mix: AudioMixSettings) {
        stop()
        currentMix = mix
        scorePlayer = createScorePlayer(track, offsetMs = track.startOffsetMs, mix = mix)?.apply {
            start()
        }
    }

    fun stopMonitoringScore() {
        releaseScorePlayer()
    }

    fun play(
        scope: CoroutineScope,
        voiceFile: File?,
        backgroundTrack: BackgroundTrack?,
        trimRange: LongRange,
        startAtMs: Long,
        mix: AudioMixSettings,
        onFinished: () -> Unit = {},
    ) {
        stop()
        if (!requestAudioFocus()) return
        currentMix = mix

        val rangeStart = trimRange.first.coerceAtLeast(0L)
        val rangeEnd = trimRange.last.coerceAtLeast(rangeStart + 100L)
        val initialPos = startAtMs.coerceIn(rangeStart, rangeEnd - 50L)
        _positionMs.value = initialPos
        _isPlaying.value = true

        if (backgroundTrack != null) {
            val relativeOffset = (initialPos - rangeStart).coerceAtLeast(0L)
            val musicSeek = computeMusicPosition(
                relativeMs = relativeOffset,
                track = backgroundTrack,
            )
            if (musicSeek >= 0L) {
                scorePlayer = createScorePlayer(backgroundTrack, offsetMs = musicSeek, mix = mix)
            }
        }

        if (voiceFile != null && voiceFile.exists() && voiceFile.length() > 44L) {
            playbackJob = scope.launch(Dispatchers.IO) {
                streamVoiceWithGain(
                    voiceFile = voiceFile,
                    rangeStart = rangeStart,
                    rangeEnd = rangeEnd,
                    initialPos = initialPos,
                    backgroundTrack = backgroundTrack,
                )
                _isPlaying.value = false
                releaseScorePlayer()
                abandonAudioFocus()
                onFinished()
            }
        } else if (backgroundTrack != null) {
            playbackJob = scope.launch(Dispatchers.IO) {
                scorePlayer?.start()
                val startClock = System.currentTimeMillis()
                while (isActive && _isPlaying.value) {
                    val elapsed = System.currentTimeMillis() - startClock
                    val pos = initialPos + elapsed
                    if (pos >= rangeEnd) {
                        _positionMs.value = rangeStart
                        break
                    }
                    _positionMs.value = pos
                    delay(32L)
                }
                _isPlaying.value = false
                releaseScorePlayer()
                abandonAudioFocus()
                onFinished()
            }
        } else {
            _isPlaying.value = false
            abandonAudioFocus()
        }
    }

    fun stop() {
        _isPlaying.value = false
        playbackJob?.cancel()
        playbackJob = null
        runCatching { voiceTrack?.pause() }
        runCatching { voiceTrack?.flush() }
        runCatching { voiceTrack?.release() }
        voiceTrack = null
        releaseScorePlayer()
        abandonAudioFocus()
    }

    private fun streamVoiceWithGain(
        voiceFile: File,
        rangeStart: Long,
        rangeEnd: Long,
        initialPos: Long,
        backgroundTrack: BackgroundTrack?,
    ) {
        val sampleRate = VoiceRecorderEngine.SAMPLE_RATE
        val bytesPerSec = VoiceRecorderEngine.BYTES_PER_SECOND
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        voiceTrack = track

        try {
            RandomAccessFile(voiceFile, "r").use { raf ->
                val dataLen = (voiceFile.length() - 44L).coerceAtLeast(0L)
                val startByte = ((initialPos * bytesPerSec) / 1000L).alignEven().coerceIn(0L, dataLen)
                val endByte = ((rangeEnd * bytesPerSec) / 1000L).alignEven().coerceIn(startByte, dataLen)

                raf.seek(44L + startByte)
                track.play()
                scorePlayer?.start()

                val readBuf = ByteArray(2048)
                val outBuf = ByteArray(2048)
                var bytesPlayed = startByte

                while (_isPlaying.value && bytesPlayed < endByte) {
                    val remaining = (endByte - bytesPlayed).toInt().coerceAtMost(readBuf.size)
                    val read = raf.read(readBuf, 0, remaining)
                    if (read <= 0) break

                    val mix = currentMix
                    val voiceGain = mix.effectiveVoiceGain

                    var rmsAccum = 0.0
                    var i = 0
                    while (i + 1 < read) {
                        val sample = ((readBuf[i + 1].toInt() shl 8) or (readBuf[i].toInt() and 0xFF)).toShort()
                        val norm = sample / 32768.0
                        rmsAccum += norm * norm
                        val scaled = softClip(norm * voiceGain)
                        val outSample = (scaled * 32767.0).toInt().coerceIn(-32768, 32767)
                        outBuf[i] = (outSample and 0xFF).toByte()
                        outBuf[i + 1] = ((outSample shr 8) and 0xFF).toByte()
                        i += 2
                    }

                    if (mix.autoDucking && backgroundTrack != null) {
                        val rms = kotlin.math.sqrt(rmsAccum / (read / 2).coerceAtLeast(1))
                        val duckFactor = if (rms > 0.045) 0.40f else 1.0f
                        applyScoreVolume(scorePlayer, mix, duckMultiplier = duckFactor)
                    }

                    val written = track.write(outBuf, 0, read)
                    if (written <= 0) break
                    bytesPlayed += written
                    _positionMs.value = ((bytesPlayed * 1000L) / bytesPerSec).coerceAtMost(rangeEnd)
                }

                if (_isPlaying.value) {
                    _positionMs.value = rangeStart
                }
            }
        } catch (_: Exception) {
            // Clean exit on stop/cancel
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
            if (voiceTrack === track) voiceTrack = null
        }
    }

    private fun createScorePlayer(
        track: BackgroundTrack,
        offsetMs: Long,
        mix: AudioMixSettings,
    ): MediaPlayer? {
        return runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                setDataSource(context, track.uri)
                isLooping = track.loop
                prepare()
                val safeSeek = offsetMs.toInt().coerceIn(0, (duration - 100).coerceAtLeast(0))
                if (safeSeek > 0) seekTo(safeSeek)
                applyScoreVolume(this, mix)
            }
        }.getOrNull()
    }

    private fun applyScoreVolume(
        player: MediaPlayer?,
        mix: AudioMixSettings,
        duckMultiplier: Float = 1f,
    ) {
        if (player == null) return
        val gain = (mix.effectiveScoreGain * duckMultiplier).coerceIn(0f, 1f)
        runCatching { player.setVolume(gain, gain) }
    }

    private fun releaseScorePlayer() {
        runCatching { scorePlayer?.stop() }
        runCatching { scorePlayer?.release() }
        scorePlayer = null
    }

    @Suppress("DEPRECATION")
    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
            audioFocusRequest = req
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            audioManager.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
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

    private fun computeMusicPosition(relativeMs: Long, track: BackgroundTrack): Long {
        if (track.durationMs <= 0L) return track.startOffsetMs
        val target = track.startOffsetMs + relativeMs
        return if (track.loop) {
            target % track.durationMs
        } else if (target < track.durationMs) {
            target
        } else {
            -1L
        }
    }

    private fun Long.alignEven(): Long = this and 1L.inv()

    private fun softClip(x: Double): Double = if (x > -0.95 && x < 0.95) x else tanh(x)
}
