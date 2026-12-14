package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.example.model.AudioMixSettings
import com.example.model.BackgroundTrack
import com.example.model.ExportResolution
import com.example.model.PageCue
import com.example.model.TimelineMath
import com.example.model.VideoEditSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class ExportRequest(
    val title: String,
    val resolution: ExportResolution,
    val voiceFile: File?,
    val voiceDurationMs: Long,
    val backgroundTrack: BackgroundTrack?,
    val mixSettings: AudioMixSettings,
    val editSettings: VideoEditSettings,
    val pageCues: List<PageCue>,
    val fallbackPageIndex: Int,
)

data class ExportResult(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
)

/**
 * Full on-device YouTube Shorts 9:16 MP4 video + mixed audio encoder.
 * Encodes mixed voiceover + background score PCM to AAC-LC and renders clean 9:16 frames
 * via ShortsFrameComposer + EGL14 -> H.264 MediaCodec -> MediaMuxer.
 */
class ShortsVideoExporter(
    private val context: Context,
    private val mediaLoader: MediaDocumentLoader,
    private val audioDecoder: AudioTrackDecoder,
    private val exportRepository: ExportRepository,
) {

    private data class EncodedAudioPacket(
        val data: ByteArray,
        val presentationTimeUs: Long,
        val flags: Int,
    )

    private data class EncodedAudioTrack(
        val format: MediaFormat,
        val packets: List<EncodedAudioPacket>,
    )

    suspend fun export(
        request: ExportRequest,
        onProgress: (Float, String) -> Unit,
    ): Result<ExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val fps = 30
            val width = request.resolution.width
            val height = request.resolution.height

            val hasVoice = request.voiceFile != null &&
                request.voiceFile.exists() &&
                request.voiceFile.length() > 44L &&
                request.voiceDurationMs > 200L

            val trimRange = if (hasVoice) {
                TimelineMath.effectiveTrimRange(
                    totalDurationMs = request.voiceDurationMs,
                    trimStartMs = request.editSettings.trimStartMs,
                    trimEndMs = request.editSettings.trimEndMs,
                )
            } else {
                val defaultDur = request.backgroundTrack?.durationMs?.coerceIn(3_000L, 15_000L) ?: 8_000L
                0L..defaultDur
            }

            val outputDurationMs = (trimRange.last - trimRange.first).coerceAtLeast(500L)
            val totalSamples = ((outputDurationMs * AudioMixMath.TARGET_SAMPLE_RATE) / 1000L).toInt()

            onProgress(0.05f, "Preparing audio tracks...")
            currentCoroutineContext().ensureActive()

            // 1. Read voiceover PCM
            val voicePcm = if (hasVoice && request.voiceFile != null) {
                audioDecoder.readVoiceWavSegment(
                    wavFile = request.voiceFile,
                    trimStartMs = trimRange.first,
                    trimEndMs = trimRange.last,
                )
            } else {
                null
            }

            // 2. Decode background music file if selected
            val scorePcm = if (request.backgroundTrack != null && request.mixSettings.effectiveScoreGain > 0.001f) {
                onProgress(0.14f, "Decoding background score...")
                audioDecoder.decodeToMono44100(
                    uri = request.backgroundTrack.uri,
                    startOffsetMs = request.backgroundTrack.startOffsetMs,
                    maxDurationMs = outputDurationMs + 1000L,
                )
            } else {
                null
            }

            currentCoroutineContext().ensureActive()
            onProgress(0.22f, "Mixing voice & score...")

            // 3. Mix both audio tracks with independent volumes
            val mixedPcm = AudioMixMath.mixTracks(
                voicePcm = voicePcm,
                scorePcm = scorePcm,
                outputSampleCount = totalSamples,
                mix = request.mixSettings,
                loopScore = request.backgroundTrack?.loop ?: true,
                fadeOutScore = request.backgroundTrack?.fadeOut ?: true,
            )

            // 4. Encode mixed PCM to AAC packets first so MediaFormat is ready before muxer starts
            onProgress(0.30f, "Encoding AAC audio...")
            val encodedAudio = encodePcmToAac(mixedPcm)

            currentCoroutineContext().ensureActive()
            onProgress(0.36f, "Rendering 9:16 video frames...")

            // 5. Encode H.264 9:16 video frames and mux with AAC track into MP4
            val tempMp4 = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")
            try {
                encodeVideoAndMux(
                    outputFile = tempMp4,
                    width = width,
                    height = height,
                    fps = fps,
                    bitrate = request.resolution.videoBitrate,
                    trimStartMs = trimRange.first,
                    outputDurationMs = outputDurationMs,
                    request = request,
                    encodedAudio = encodedAudio,
                    onVideoProgress = { fraction ->
                        onProgress(0.36f + fraction * 0.56f, "Rendering 9:16 video (${(fraction * 100).toInt()}%)...")
                    },
                )

                currentCoroutineContext().ensureActive()
                onProgress(0.95f, "Saving Short to Gallery...")
                val savedUri = exportRepository.saveMp4ToGallery(
                    sourceFile = tempMp4,
                    title = request.title,
                    durationMs = outputDurationMs,
                ).getOrThrow()

                onProgress(1f, "Done!")
                ExportResult(
                    uri = savedUri,
                    displayName = request.title,
                    durationMs = outputDurationMs,
                )
            } finally {
                runCatching { tempMp4.delete() }
            }
        }
    }

    private suspend fun encodeVideoAndMux(
        outputFile: File,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int,
        trimStartMs: Long,
        outputDurationMs: Long,
        request: ExportRequest,
        encodedAudio: EncodedAudioTrack,
        onVideoProgress: (Float) -> Unit,
    ) {
        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = encoder.createInputSurface()
        encoder.start()

        val eglRenderer = EglBitmapSurfaceRenderer(inputSurface, width, height)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        val frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val frameCanvas = Canvas(frameBitmap)

        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var muxerStarted = false

        val totalFrames = ((outputDurationMs * fps) / 1000L).toInt().coerceAtLeast(1)
        val frameDurationNs = 1_000_000_000L / fps
        val bufferInfo = MediaCodec.BufferInfo()

        // Cache key to skip redundant Canvas redraws on static frames
        var lastRenderedKey: String? = null
        val pageBitmaps = HashMap<Int, Bitmap>()

        try {
            for (frameIdx in 0 until totalFrames) {
                currentCoroutineContext().ensureActive()

                val timelineMs = trimStartMs + ((frameIdx * 1000L) / fps)
                val renderState = TimelineMath.resolvePageAt(
                    cues = request.pageCues,
                    timestampMs = timelineMs,
                    transition = request.editSettings.transition,
                    fallbackPage = request.fallbackPageIndex,
                )

                val quantizedProgress = (renderState.transitionProgress * 100f).toInt()
                val frameKey = "${renderState.currentPage}_${renderState.previousPage}_$quantizedProgress"

                if (frameKey != lastRenderedKey) {
                    val currBmp = pageBitmaps.getOrPut(renderState.currentPage) {
                        mediaLoader.getBitmapForPage(renderState.currentPage, targetWidth = width)
                            ?: error("Could not load page ${renderState.currentPage + 1} for export.")
                    }
                    val prevBmp = renderState.previousPage?.let { prevIdx ->
                        pageBitmaps.getOrPut(prevIdx) {
                            mediaLoader.getBitmapForPage(prevIdx, targetWidth = width) ?: currBmp
                        }
                    }

                    ShortsFrameComposer.drawFrame(
                        canvas = frameCanvas,
                        width = width,
                        height = height,
                        currentBitmap = currBmp,
                        previousBitmap = prevBmp,
                        transitionProgress = renderState.transitionProgress,
                        settings = request.editSettings,
                    )
                    eglRenderer.uploadBitmap(frameBitmap)
                    lastRenderedKey = frameKey
                }

                eglRenderer.drawCurrentTexture(frameIdx * frameDurationNs)

                // Drain available video encoder outputs
                drainVideoEncoder(
                    encoder = encoder,
                    bufferInfo = bufferInfo,
                    endOfStream = false,
                    onFormatReady = { fmt ->
                        videoTrackIndex = muxer.addTrack(fmt)
                        audioTrackIndex = muxer.addTrack(encodedAudio.format)
                        muxer.start()
                        muxerStarted = true
                    },
                    onSample = { buf, info ->
                        if (muxerStarted && videoTrackIndex >= 0) {
                            muxer.writeSampleData(videoTrackIndex, buf, info)
                        }
                    },
                )

                if (frameIdx % 5 == 0 || frameIdx == totalFrames - 1) {
                    onVideoProgress((frameIdx + 1).toFloat() / totalFrames.toFloat())
                }
            }

            // Signal end of video frames and drain remaining H.264 packets
            encoder.signalEndOfInputStream()
            drainVideoEncoder(
                encoder = encoder,
                bufferInfo = bufferInfo,
                endOfStream = true,
                onFormatReady = { fmt ->
                    if (!muxerStarted) {
                        videoTrackIndex = muxer.addTrack(fmt)
                        audioTrackIndex = muxer.addTrack(encodedAudio.format)
                        muxer.start()
                        muxerStarted = true
                    }
                },
                onSample = { buf, info ->
                    if (muxerStarted && videoTrackIndex >= 0) {
                        muxer.writeSampleData(videoTrackIndex, buf, info)
                    }
                },
            )

            // Write pre-encoded AAC audio track packets cleanly to muxer
            if (muxerStarted && audioTrackIndex >= 0) {
                val audioInfo = MediaCodec.BufferInfo()
                for (pkt in encodedAudio.packets) {
                    audioInfo.set(0, pkt.data.size, pkt.presentationTimeUs, pkt.flags)
                    muxer.writeSampleData(audioTrackIndex, ByteBuffer.wrap(pkt.data), audioInfo)
                }
            }
        } finally {
            frameBitmap.recycle()
            eglRenderer.release()
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { inputSurface.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    private fun drainVideoEncoder(
        encoder: MediaCodec,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        onFormatReady: (MediaFormat) -> Unit,
        onSample: (ByteBuffer, MediaCodec.BufferInfo) -> Unit,
    ) {
        val timeoutUs = if (endOfStream) 10_000L else 0L
        while (true) {
            val outIndex = encoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }

                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    onFormatReady(encoder.outputFormat)
                }

                outIndex >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(outIndex)
                    if (encodedData != null &&
                        bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        onSample(encodedData, bufferInfo)
                    }
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    encoder.releaseOutputBuffer(outIndex, false)
                    if (isEos) break
                }
            }
        }
    }

    private fun encodePcmToAac(pcmSamples: ShortArray): EncodedAudioTrack {
        val sampleRate = AudioMixMath.TARGET_SAMPLE_RATE
        val channelCount = 1
        val audioFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRate,
            channelCount,
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        val packets = mutableListOf<EncodedAudioPacket>()
        var outputFormat: MediaFormat = audioFormat
        val bufferInfo = MediaCodec.BufferInfo()
        val totalBytes = pcmSamples.size * 2
        val rawBytes = ByteArray(totalBytes)
        ByteBuffer.wrap(rawBytes)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
            .put(pcmSamples)

        var offsetBytes = 0
        var inputDone = false
        var outputDone = false
        var samplesFed = 0L

        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        if (offsetBytes >= totalBytes) {
                            codec.queueInputBuffer(
                                inIdx,
                                0,
                                0,
                                (samplesFed * 1_000_000L) / sampleRate,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            val chunkSize = (totalBytes - offsetBytes)
                                .coerceAtMost(inBuf.capacity())
                                .and(1.inv())
                            inBuf.put(rawBytes, offsetBytes, chunkSize)
                            val ptsUs = (samplesFed * 1_000_000L) / sampleRate
                            codec.queueInputBuffer(inIdx, 0, chunkSize, ptsUs, 0)
                            offsetBytes += chunkSize
                            samplesFed += (chunkSize / 2)
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        outputFormat = codec.outputFormat
                    }

                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null &&
                            bufferInfo.size > 0 &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val data = ByteArray(bufferInfo.size)
                            outBuf.get(data)
                            packets.add(
                                EncodedAudioPacket(
                                    data = data,
                                    presentationTimeUs = bufferInfo.presentationTimeUs,
                                    flags = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv(),
                                ),
                            )
                        }
                        val eos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIdx, false)
                        if (eos) outputDone = true
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }

        return EncodedAudioTrack(format = outputFormat, packets = packets)
    }
}
