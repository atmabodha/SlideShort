package com.example.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.BackgroundTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder

/**
 * Reads audio metadata from user-selected music files and decodes them to mono 44.1 kHz PCM-16
 * for sample-accurate mixing with voiceover recordings during MP4 export.
 */
class AudioTrackDecoder(private val context: Context) {

    suspend fun loadTrackMetadata(uri: Uri): Result<BackgroundTrack> = withContext(Dispatchers.IO) {
        runCatching {
            val name = queryDisplayName(uri) ?: "Background Score"
            val retriever = MediaMetadataRetriever()
            val durationMs = try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()
                    ?.coerceAtLeast(1000L)
                    ?: 60_000L
            } finally {
                runCatching { retriever.release() }
            }
            BackgroundTrack(
                uri = uri,
                displayName = name,
                durationMs = durationMs,
            )
        }
    }

    /**
     * Reads trimmed voiceover PCM from the recorded 44.1 kHz mono WAV file.
     */
    suspend fun readVoiceWavSegment(
        wavFile: File,
        trimStartMs: Long,
        trimEndMs: Long,
    ): ShortArray = withContext(Dispatchers.IO) {
        if (!wavFile.exists() || wavFile.length() <= 44L) return@withContext ShortArray(0)
        val bytesPerSec = VoiceRecorderEngine.BYTES_PER_SECOND
        val dataLen = (wavFile.length() - 44L).coerceAtLeast(0L)
        val startByte = ((trimStartMs * bytesPerSec) / 1000L).and(1L.inv()).coerceIn(0L, dataLen)
        val endByte = ((trimEndMs * bytesPerSec) / 1000L).and(1L.inv()).coerceIn(startByte, dataLen)
        val segmentBytes = (endByte - startByte).toInt()
        if (segmentBytes <= 0) return@withContext ShortArray(0)

        val raw = ByteArray(segmentBytes)
        RandomAccessFile(wavFile, "r").use { raf ->
            raf.seek(44L + startByte)
            raf.readFully(raw)
        }
        val shorts = ShortArray(segmentBytes / 2)
        java.nio.ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        shorts
    }

    /**
     * Decodes a user-selected audio URI (MP3/M4A/AAC/WAV/OGG/FLAC) from [startOffsetMs] up to
     * [maxDurationMs] into mono 44.1 kHz PCM-16 samples.
     */
    suspend fun decodeToMono44100(
        uri: Uri,
        startOffsetMs: Long,
        maxDurationMs: Long,
    ): ShortArray = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) return@withContext ShortArray(0)

            extractor.selectTrack(audioTrackIndex)
            val startUs = startOffsetMs.coerceAtLeast(0L) * 1000L
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
            var sampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            val pcmOut = ByteArrayOutputStream()
            val bufferInfo = MediaCodec.BufferInfo()
            val endUs = startUs + (maxDurationMs.coerceAtLeast(500L) * 1000L)
            var inputDone = false
            var outputDone = false
            // Hard byte ceiling to prevent OOM on malformed files (max ~4 minutes stereo 48kHz)
            val maxRawBytes = 48_000 * 2 * 2 * 210

            while (!outputDone && pcmOut.size() < maxRawBytes) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000L)
                    if (inIndex >= 0) {
                        val inBuf = codec.getInputBuffer(inIndex)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        val sampleTime = extractor.sampleTime
                        if (sampleSize < 0 || sampleTime > endUs + 500_000L) {
                            codec.queueInputBuffer(
                                inIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, sampleSize, sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }

                    outIndex >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIndex)
                        if (outBuf != null && bufferInfo.size > 0) {
                            if (bufferInfo.presentationTimeUs >= startUs - 50_000L) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val chunk = ByteArray(bufferInfo.size)
                                outBuf.get(chunk)
                                pcmOut.write(chunk)
                            }
                        }
                        val eos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIndex, false)
                        if (eos || bufferInfo.presentationTimeUs >= endUs) {
                            outputDone = true
                        }
                    }
                }
            }

            val rawBytes = pcmOut.toByteArray()
            if (rawBytes.size < 2) return@withContext ShortArray(0)
            val shortCount = rawBytes.size / 2
            val interleaved = ShortArray(shortCount)
            java.nio.ByteBuffer.wrap(rawBytes, 0, shortCount * 2)
                .order(ByteOrder.LITTLE_ENDIAN)
                .asShortBuffer()
                .get(interleaved)

            AudioMixMath.resampleToMono(
                interleavedPcm = interleaved,
                sourceSampleRate = sampleRate,
                sourceChannels = channelCount,
                targetSampleRate = AudioMixMath.TARGET_SAMPLE_RATE,
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}
