package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.engine.AudioTrackDecoder
import com.example.engine.DualTrackPreviewPlayer
import com.example.engine.ExportRepository
import com.example.engine.ExportRequest
import com.example.engine.MediaDocumentLoader
import com.example.engine.ShortsVideoExporter
import com.example.engine.VoiceRecorderEngine
import com.example.model.AudioMixSettings
import com.example.model.BackdropStyle
import com.example.model.BackgroundTrack
import com.example.model.ExportResolution
import com.example.model.ExportState
import com.example.model.ExportedShort
import com.example.model.MediaSource
import com.example.model.PageCue
import com.example.model.PageTransition
import com.example.model.RecordingPhase
import com.example.model.ScaleMode
import com.example.model.StudioTab
import com.example.model.TimelineMath
import com.example.model.VideoEditSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StudioUiState(
    val mediaSource: MediaSource? = null,
    val isLoadingMedia: Boolean = false,
    val currentPage: Int = 0,
    val stageBitmap: Bitmap? = null,
    val previousStageBitmap: Bitmap? = null,
    val transitionProgress: Float = 1f,
    val activeTab: StudioTab = StudioTab.RECORD,
    val recordingPhase: RecordingPhase = RecordingPhase.IDLE,
    val maxDurationMs: Long = 60_000L,
    val recordedDurationMs: Long = 0L,
    val liveAmplitude: Float = 0f,
    val waveformPeaks: List<Float> = emptyList(),
    val pageCues: List<PageCue> = emptyList(),
    val backgroundTrack: BackgroundTrack? = null,
    val mixSettings: AudioMixSettings = AudioMixSettings(),
    val editSettings: VideoEditSettings = VideoEditSettings(),
    val isPreviewPlaying: Boolean = false,
    val previewPositionMs: Long = 0L,
    val exportState: ExportState = ExportState.Idle,
    val showExportDialog: Boolean = false,
    val recentExports: List<ExportedShort> = emptyList(),
    val snackbarMessage: String? = null,
) {
    val pageCount: Int
        get() = when (val src = mediaSource) {
            is MediaSource.PdfSource -> src.pageCount
            is MediaSource.ImageSource -> 1
            null -> 0
        }

    val isPdf: Boolean
        get() = mediaSource is MediaSource.PdfSource

    val effectiveTimelineDurationMs: Long
        get() = when {
            recordedDurationMs > 200L -> recordedDurationMs
            backgroundTrack != null -> backgroundTrack.durationMs.coerceIn(5_000L, maxDurationMs)
            else -> 10_000L
        }

    val effectiveTrimRange: LongRange
        get() = TimelineMath.effectiveTrimRange(
            totalDurationMs = effectiveTimelineDurationMs,
            trimStartMs = editSettings.trimStartMs,
            trimEndMs = editSettings.trimEndMs,
        )

    val canExport: Boolean
        get() = mediaSource != null &&
            recordingPhase != RecordingPhase.RECORDING &&
            (recordedDurationMs > 200L || backgroundTrack != null)
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val mediaLoader = MediaDocumentLoader(application)
    private val recorder = VoiceRecorderEngine(application)
    private val audioDecoder = AudioTrackDecoder(application)
    private val previewPlayer = DualTrackPreviewPlayer(application)
    private val exportRepository = ExportRepository(application)
    private val exporter = ShortsVideoExporter(
        context = application,
        mediaLoader = mediaLoader,
        audioDecoder = audioDecoder,
        exportRepository = exportRepository,
    )

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var exportJob: Job? = null
    private var lastSyncedPage: Int = -1

    init {
        // Purge any orphaned temporary PDFs/WAVs/MP4s from prior sessions
        MediaDocumentLoader.purgeTemporaryCacheFiles(application.cacheDir)
        refreshRecentExports()

        viewModelScope.launch {
            recorder.liveAmplitude.collect { amp ->
                _uiState.update { it.copy(liveAmplitude = amp) }
            }
        }
        viewModelScope.launch {
            recorder.elapsedMs.collect { ms ->
                _uiState.update { it.copy(recordedDurationMs = ms) }
            }
        }
        viewModelScope.launch {
            recorder.waveformPeaks.collect { peaks ->
                _uiState.update { it.copy(waveformPeaks = peaks) }
            }
        }
        viewModelScope.launch {
            previewPlayer.isPlaying.collect { playing ->
                _uiState.update { it.copy(isPreviewPlaying = playing) }
            }
        }
        viewModelScope.launch {
            previewPlayer.positionMs.collect { posMs ->
                _uiState.update { it.copy(previewPositionMs = posMs) }
                syncStageToTimelinePosition(posMs)
            }
        }
    }

    fun refreshRecentExports() {
        viewModelScope.launch {
            val exports = exportRepository.listExportedShorts()
            _uiState.update { it.copy(recentExports = exports) }
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun openImage(uri: Uri) {
        viewModelScope.launch {
            stopAllAudio()
            _uiState.update { it.copy(isLoadingMedia = true) }
            mediaLoader.openImage(uri).onSuccess { src ->
                val bmp = mediaLoader.getBitmapForPage(0, targetWidth = 1080)
                resetSessionForSource(src, bmp)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingMedia = false,
                        snackbarMessage = err.message ?: "Failed to open image.",
                    )
                }
            }
        }
    }

    fun openPdf(uri: Uri) {
        viewModelScope.launch {
            stopAllAudio()
            _uiState.update { it.copy(isLoadingMedia = true) }
            mediaLoader.openPdf(uri).onSuccess { src ->
                val bmp = mediaLoader.getBitmapForPage(0, targetWidth = 1080)
                resetSessionForSource(src, bmp)
                mediaLoader.prefetchNeighbors(0, src.pageCount)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingMedia = false,
                        snackbarMessage = err.message ?: "Failed to open PDF document.",
                    )
                }
            }
        }
    }

    private fun resetSessionForSource(source: MediaSource, firstBitmap: Bitmap?) {
        recorder.stopAndRelease(deleteFile = true)
        lastSyncedPage = 0
        _uiState.update {
            it.copy(
                mediaSource = source,
                isLoadingMedia = false,
                currentPage = 0,
                stageBitmap = firstBitmap,
                previousStageBitmap = null,
                transitionProgress = 1f,
                activeTab = StudioTab.RECORD,
                recordingPhase = RecordingPhase.IDLE,
                recordedDurationMs = 0L,
                waveformPeaks = emptyList(),
                pageCues = listOf(PageCue(timestampMs = 0L, pageIndex = 0)),
                editSettings = VideoEditSettings(),
                previewPositionMs = 0L,
                exportState = ExportState.Idle,
                showExportDialog = false,
            )
        }
    }

    fun closeProject() {
        stopAllAudio()
        exportJob?.cancel()
        recorder.stopAndRelease(deleteFile = true)
        viewModelScope.launch {
            mediaLoader.closeCurrent()
        }
        _uiState.update {
            it.copy(
                mediaSource = null,
                stageBitmap = null,
                previousStageBitmap = null,
                recordingPhase = RecordingPhase.IDLE,
                recordedDurationMs = 0L,
                waveformPeaks = emptyList(),
                pageCues = emptyList(),
                exportState = ExportState.Idle,
                showExportDialog = false,
            )
        }
        refreshRecentExports()
    }

    fun selectTab(tab: StudioTab) {
        if (_uiState.value.recordingPhase == RecordingPhase.RECORDING && tab != StudioTab.RECORD) {
            _uiState.update { it.copy(snackbarMessage = "Stop or pause recording before switching tabs.") }
            return
        }
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun toggleMaxDuration() {
        _uiState.update { state ->
            val nextMax = if (state.maxDurationMs <= 60_000L) 180_000L else 60_000L
            state.copy(maxDurationMs = nextMax)
        }
    }

    fun goToNextPage() {
        val state = _uiState.value
        val count = state.pageCount
        if (count <= 1 || state.currentPage >= count - 1) return
        jumpToPage(state.currentPage + 1)
    }

    fun goToPreviousPage() {
        val state = _uiState.value
        if (state.pageCount <= 1 || state.currentPage <= 0) return
        jumpToPage(state.currentPage - 1)
    }

    fun jumpToPage(targetPage: Int) {
        val state = _uiState.value
        val count = state.pageCount
        if (count <= 0) return
        val clamped = targetPage.coerceIn(0, count - 1)
        if (clamped == state.currentPage && state.stageBitmap != null) return

        // Log timeline cue immediately if actively recording so exact millisecond timing is captured
        if (state.recordingPhase == RecordingPhase.RECORDING) {
            val cueTime = recorder.currentRecordedDurationMs()
            _uiState.update { current ->
                val updatedCues = current.pageCues.toMutableList()
                // Avoid duplicate cues at identical timestamp
                if (updatedCues.lastOrNull()?.timestampMs == cueTime) {
                    updatedCues[updatedCues.lastIndex] = PageCue(timestampMs = cueTime, pageIndex = clamped)
                } else {
                    updatedCues.add(PageCue(timestampMs = cueTime, pageIndex = clamped))
                }
                current.copy(currentPage = clamped, pageCues = updatedCues)
            }
        } else if (state.recordingPhase == RecordingPhase.IDLE) {
            // Update initial starting page before recording begins
            _uiState.update { current ->
                current.copy(
                    currentPage = clamped,
                    pageCues = listOf(PageCue(timestampMs = 0L, pageIndex = clamped)),
                )
            }
        } else {
            _uiState.update { it.copy(currentPage = clamped) }
        }

        viewModelScope.launch {
            val bmp = mediaLoader.getBitmapForPage(clamped, targetWidth = 1080)
            lastSyncedPage = clamped
            _uiState.update {
                it.copy(
                    stageBitmap = bmp ?: it.stageBitmap,
                    previousStageBitmap = null,
                    transitionProgress = 1f,
                )
            }
            mediaLoader.prefetchNeighbors(clamped, count)
        }
    }

    fun startRecording() {
        val state = _uiState.value
        if (state.mediaSource == null) return
        previewPlayer.stop()

        val startingPage = state.currentPage
        val started = recorder.startNewRecording(
            scope = viewModelScope,
            maxDurationMs = state.maxDurationMs,
            onMaxDurationReached = {
                viewModelScope.launch {
                    finishRecording()
                    _uiState.update {
                        it.copy(snackbarMessage = "Reached Shorts duration limit. Recording saved.")
                    }
                }
            },
            onInterrupted = { reason ->
                viewModelScope.launch {
                    previewPlayer.stopMonitoringScore()
                    _uiState.update {
                        it.copy(
                            recordingPhase = RecordingPhase.PAUSED,
                            snackbarMessage = reason,
                        )
                    }
                }
            },
            onError = { msg ->
                _uiState.update {
                    it.copy(
                        recordingPhase = RecordingPhase.IDLE,
                        snackbarMessage = msg,
                    )
                }
            },
        )
        if (!started) return

        // Optionally play background music while narrating if monitor is enabled
        if (state.mixSettings.monitorScoreWhileRecording && state.backgroundTrack != null) {
            previewPlayer.startMonitoringScoreOnly(state.backgroundTrack, state.mixSettings)
        }

        _uiState.update {
            it.copy(
                recordingPhase = RecordingPhase.RECORDING,
                pageCues = listOf(PageCue(timestampMs = 0L, pageIndex = startingPage)),
                editSettings = it.editSettings.copy(trimStartMs = 0L, trimEndMs = 0L),
                previewPositionMs = 0L,
            )
        }
    }

    fun pauseRecording() {
        if (_uiState.value.recordingPhase != RecordingPhase.RECORDING) return
        recorder.pauseRecording()
        previewPlayer.stopMonitoringScore()
        _uiState.update { it.copy(recordingPhase = RecordingPhase.PAUSED) }
    }

    fun resumeRecording() {
        val state = _uiState.value
        if (state.recordingPhase != RecordingPhase.PAUSED) return
        val resumed = recorder.resumeRecording(
            scope = viewModelScope,
            maxDurationMs = state.maxDurationMs,
            onMaxDurationReached = {
                viewModelScope.launch {
                    finishRecording()
                    _uiState.update {
                        it.copy(snackbarMessage = "Reached Shorts duration limit. Recording saved.")
                    }
                }
            },
            onInterrupted = { reason ->
                viewModelScope.launch {
                    previewPlayer.stopMonitoringScore()
                    _uiState.update {
                        it.copy(
                            recordingPhase = RecordingPhase.PAUSED,
                            snackbarMessage = reason,
                        )
                    }
                }
            },
            onError = { msg ->
                _uiState.update { it.copy(snackbarMessage = msg) }
            },
        )
        if (!resumed) return
        if (state.mixSettings.monitorScoreWhileRecording && state.backgroundTrack != null) {
            previewPlayer.startMonitoringScoreOnly(state.backgroundTrack, state.mixSettings)
        }
        _uiState.update { it.copy(recordingPhase = RecordingPhase.RECORDING) }
    }

    /**
     * Called when the activity enters ON_PAUSE (e.g., incoming phone/WhatsApp call or user switches apps).
     * Releases microphone hardware and audio focus immediately so other apps and calls are never blocked.
     */
    fun onAppBackgrounded() {
        val state = _uiState.value
        if (state.recordingPhase == RecordingPhase.RECORDING) {
            recorder.pauseRecording()
            previewPlayer.stopMonitoringScore()
            _uiState.update {
                it.copy(
                    recordingPhase = RecordingPhase.PAUSED,
                    snackbarMessage = "Recording paused while in background so calls and other apps keep mic access.",
                )
            }
        }
        if (state.isPreviewPlaying) {
            previewPlayer.stop()
        }
    }

    fun finishRecording() {
        previewPlayer.stopMonitoringScore()
        val file = recorder.finishRecording()
        val dur = recorder.currentRecordedDurationMs()
        if (file == null || dur < 200L) {
            recorder.stopAndRelease(deleteFile = true)
            _uiState.update {
                it.copy(
                    recordingPhase = RecordingPhase.IDLE,
                    recordedDurationMs = 0L,
                    snackbarMessage = "Recording was too short. Try recording again.",
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                recordingPhase = RecordingPhase.COMPLETED,
                recordedDurationMs = dur,
                editSettings = it.editSettings.copy(trimStartMs = 0L, trimEndMs = dur),
                previewPositionMs = 0L,
            )
        }
        syncStageToTimelinePosition(0L)
    }

    fun retakeRecording() {
        previewPlayer.stop()
        recorder.stopAndRelease(deleteFile = true)
        val startPage = 0
        _uiState.update {
            it.copy(
                recordingPhase = RecordingPhase.IDLE,
                recordedDurationMs = 0L,
                waveformPeaks = emptyList(),
                currentPage = startPage,
                pageCues = listOf(PageCue(timestampMs = 0L, pageIndex = startPage)),
                editSettings = it.editSettings.copy(trimStartMs = 0L, trimEndMs = 0L),
                previewPositionMs = 0L,
            )
        }
        jumpToPage(startPage)
    }

    // --- Background Score & Mixer ---

    fun selectBackgroundTrack(uri: Uri) {
        viewModelScope.launch {
            audioDecoder.loadTrackMetadata(uri).onSuccess { track ->
                _uiState.update {
                    it.copy(
                        backgroundTrack = track,
                        snackbarMessage = "Added score: ${track.displayName}",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(snackbarMessage = err.message ?: "Could not load selected audio file.")
                }
            }
        }
    }

    fun removeBackgroundTrack() {
        previewPlayer.stop()
        _uiState.update { it.copy(backgroundTrack = null) }
    }

    fun updateTrackStartOffset(offsetMs: Long) {
        _uiState.update { state ->
            val track = state.backgroundTrack ?: return@update state
            val maxOffset = (track.durationMs - 1000L).coerceAtLeast(0L)
            state.copy(backgroundTrack = track.copy(startOffsetMs = offsetMs.coerceIn(0L, maxOffset)))
        }
    }

    fun toggleTrackLoop() {
        _uiState.update { state ->
            val track = state.backgroundTrack ?: return@update state
            state.copy(backgroundTrack = track.copy(loop = !track.loop))
        }
    }

    fun toggleTrackFadeOut() {
        _uiState.update { state ->
            val track = state.backgroundTrack ?: return@update state
            state.copy(backgroundTrack = track.copy(fadeOut = !track.fadeOut))
        }
    }

    fun updateVoiceVolume(volume: Float) {
        updateMixSettings { it.copy(voiceVolume = volume.coerceIn(0f, 2f), voiceMuted = false) }
    }

    fun toggleVoiceMute() {
        updateMixSettings { it.copy(voiceMuted = !it.voiceMuted) }
    }

    fun updateScoreVolume(volume: Float) {
        updateMixSettings { it.copy(scoreVolume = volume.coerceIn(0f, 1.5f), scoreMuted = false) }
    }

    fun toggleScoreMute() {
        updateMixSettings { it.copy(scoreMuted = !it.scoreMuted) }
    }

    fun toggleAutoDucking() {
        updateMixSettings { it.copy(autoDucking = !it.autoDucking) }
    }

    fun toggleMonitorScoreWhileRecording() {
        updateMixSettings { it.copy(monitorScoreWhileRecording = !it.monitorScoreWhileRecording) }
    }

    private fun updateMixSettings(transform: (AudioMixSettings) -> AudioMixSettings) {
        _uiState.update { state ->
            val updated = transform(state.mixSettings)
            previewPlayer.updateMix(updated)
            state.copy(mixSettings = updated)
        }
    }

    // --- Editing Tools ---

    fun updateBackdrop(style: BackdropStyle) {
        _uiState.update { it.copy(editSettings = it.editSettings.copy(backdropStyle = style)) }
    }

    fun updateScaleMode(mode: ScaleMode) {
        _uiState.update { it.copy(editSettings = it.editSettings.copy(scaleMode = mode)) }
    }

    fun updateZoom(zoom: Float) {
        _uiState.update {
            it.copy(editSettings = it.editSettings.copy(zoom = zoom.coerceIn(1f, 2.5f)))
        }
    }

    fun updatePan(deltaX: Float, deltaY: Float) {
        _uiState.update { state ->
            val nextX = (state.editSettings.panX + deltaX).coerceIn(-1f, 1f)
            val nextY = (state.editSettings.panY + deltaY).coerceIn(-1f, 1f)
            state.copy(editSettings = state.editSettings.copy(panX = nextX, panY = nextY))
        }
    }

    fun resetFraming() {
        _uiState.update {
            it.copy(
                editSettings = it.editSettings.copy(
                    zoom = 1f,
                    panX = 0f,
                    panY = 0f,
                ),
            )
        }
    }

    fun updateTransition(transition: PageTransition) {
        _uiState.update { it.copy(editSettings = it.editSettings.copy(transition = transition)) }
    }

    fun toggleCaption(enabled: Boolean) {
        _uiState.update { it.copy(editSettings = it.editSettings.copy(showCaption = enabled)) }
    }

    fun updateCaptionText(text: String) {
        _uiState.update {
            it.copy(editSettings = it.editSettings.copy(captionText = text.take(80)))
        }
    }

    fun updateTrimStart(startMs: Long) {
        _uiState.update { state ->
            val total = state.effectiveTimelineDurationMs
            val currentEnd = state.effectiveTrimRange.last
            val clamped = startMs.coerceIn(0L, (currentEnd - 500L).coerceAtLeast(0L))
            state.copy(
                editSettings = state.editSettings.copy(trimStartMs = clamped),
                previewPositionMs = state.previewPositionMs.coerceIn(clamped, currentEnd.coerceAtLeast(clamped)),
            )
        }
    }

    fun updateTrimEnd(endMs: Long) {
        _uiState.update { state ->
            val total = state.effectiveTimelineDurationMs
            val currentStart = state.effectiveTrimRange.first
            val clamped = endMs.coerceIn((currentStart + 500L).coerceAtMost(total), total)
            state.copy(
                editSettings = state.editSettings.copy(trimEndMs = clamped),
                previewPositionMs = state.previewPositionMs.coerceIn(currentStart, clamped),
            )
        }
    }

    fun nudgePageCue(cueId: String, deltaMs: Long) {
        _uiState.update { state ->
            val total = state.effectiveTimelineDurationMs
            val updated = state.pageCues.map { cue ->
                if (cue.id == cueId) {
                    cue.copy(timestampMs = (cue.timestampMs + deltaMs).coerceIn(0L, total))
                } else {
                    cue
                }
            }.sortedBy { it.timestampMs }
            state.copy(pageCues = updated)
        }
        syncStageToTimelinePosition(_uiState.value.previewPositionMs)
    }

    fun deletePageCue(cueId: String) {
        _uiState.update { state ->
            if (state.pageCues.size <= 1) return@update state
            state.copy(pageCues = state.pageCues.filterNot { it.id == cueId })
        }
        syncStageToTimelinePosition(_uiState.value.previewPositionMs)
    }

    fun addPageCueAtPlayhead(pageIndex: Int) {
        val state = _uiState.value
        val clampedPage = pageIndex.coerceIn(0, (state.pageCount - 1).coerceAtLeast(0))
        val pos = state.previewPositionMs
        _uiState.update { current ->
            val filtered = current.pageCues.filterNot { kotlin.math.abs(it.timestampMs - pos) < 150L }
            val updated = (filtered + PageCue(timestampMs = pos, pageIndex = clampedPage))
                .sortedBy { it.timestampMs }
            current.copy(pageCues = updated)
        }
        syncStageToTimelinePosition(pos)
    }

    // --- Live Synchronized Preview ---

    fun togglePreviewPlayback() {
        val state = _uiState.value
        if (state.recordingPhase == RecordingPhase.RECORDING) return
        if (state.isPreviewPlaying) {
            previewPlayer.stop()
            return
        }
        val voiceFile = recorder.getVoiceFile()
        if (voiceFile == null && state.backgroundTrack == null) {
            _uiState.update {
                it.copy(snackbarMessage = "Record your voiceover or add a background score to preview.")
            }
            return
        }
        val range = state.effectiveTrimRange
        val startAt = if (state.previewPositionMs >= range.last - 150L || state.previewPositionMs < range.first) {
            range.first
        } else {
            state.previewPositionMs
        }
        previewPlayer.play(
            scope = viewModelScope,
            voiceFile = voiceFile,
            backgroundTrack = state.backgroundTrack,
            trimRange = range,
            startAtMs = startAt,
            mix = state.mixSettings,
        )
    }

    fun seekPreview(ms: Long) {
        val state = _uiState.value
        val range = state.effectiveTrimRange
        val clamped = ms.coerceIn(range.first, range.last)
        val wasPlaying = state.isPreviewPlaying
        if (wasPlaying) previewPlayer.stop()
        _uiState.update { it.copy(previewPositionMs = clamped) }
        syncStageToTimelinePosition(clamped)
        if (wasPlaying) {
            togglePreviewPlayback()
        }
    }

    private fun syncStageToTimelinePosition(posMs: Long) {
        val state = _uiState.value
        if (!state.isPdf || state.pageCues.isEmpty()) return
        val renderState = TimelineMath.resolvePageAt(
            cues = state.pageCues,
            timestampMs = posMs,
            transition = state.editSettings.transition,
            fallbackPage = state.currentPage,
        )
        viewModelScope.launch {
            val currBmp = if (renderState.currentPage != lastSyncedPage || state.stageBitmap == null) {
                mediaLoader.getBitmapForPage(renderState.currentPage, targetWidth = 1080)
            } else {
                state.stageBitmap
            }
            val prevBmp = renderState.previousPage?.let { p ->
                mediaLoader.getBitmapForPage(p, targetWidth = 1080)
            }
            lastSyncedPage = renderState.currentPage
            _uiState.update {
                it.copy(
                    currentPage = renderState.currentPage,
                    stageBitmap = currBmp ?: it.stageBitmap,
                    previousStageBitmap = prevBmp,
                    transitionProgress = renderState.transitionProgress,
                )
            }
        }
    }

    // --- Export ---

    fun openExportDialog() {
        val state = _uiState.value
        if (!state.canExport) {
            _uiState.update {
                it.copy(snackbarMessage = "Record your voiceover or add a background score first.")
            }
            return
        }
        previewPlayer.stop()
        _uiState.update {
            it.copy(
                showExportDialog = true,
                exportState = ExportState.Idle,
            )
        }
    }

    fun dismissExportDialog() {
        if (_uiState.value.exportState is ExportState.Exporting) return
        _uiState.update {
            it.copy(
                showExportDialog = false,
                exportState = ExportState.Idle,
            )
        }
    }

    fun startExport(title: String, resolution: ExportResolution) {
        val state = _uiState.value
        if (state.mediaSource == null) return
        previewPlayer.stop()

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(exportState = ExportState.Exporting(0.02f, "Starting export..."))
            }
            val request = ExportRequest(
                title = title.ifBlank { defaultExportTitle(state.mediaSource.displayName) },
                resolution = resolution,
                voiceFile = recorder.getVoiceFile(),
                voiceDurationMs = state.recordedDurationMs,
                backgroundTrack = state.backgroundTrack,
                mixSettings = state.mixSettings,
                editSettings = state.editSettings,
                pageCues = state.pageCues,
                fallbackPageIndex = state.currentPage,
            )

            exporter.export(
                request = request,
                onProgress = { progress, message ->
                    _uiState.update {
                        it.copy(exportState = ExportState.Exporting(progress, message))
                    }
                },
            ).onSuccess { result ->
                _uiState.update {
                    it.copy(
                        exportState = ExportState.Success(
                            uri = result.uri,
                            displayName = result.displayName,
                            durationMs = result.durationMs,
                        ),
                    )
                }
                refreshRecentExports()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        exportState = ExportState.Error(
                            err.message ?: "Export failed. Try 720p resolution or check free storage.",
                        ),
                    )
                }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _uiState.update {
            it.copy(
                exportState = ExportState.Idle,
                showExportDialog = false,
            )
        }
    }

    fun defaultExportTitle(sourceName: String): String {
        val base = sourceName.substringBeforeLast('.').take(24).ifBlank { "MyShort" }
        return "${base}_Short"
    }

    private fun stopAllAudio() {
        previewPlayer.stop()
        if (_uiState.value.recordingPhase == RecordingPhase.RECORDING ||
            _uiState.value.recordingPhase == RecordingPhase.PAUSED
        ) {
            recorder.finishRecording()
        }
    }

    override fun onCleared() {
        super.onCleared()
        exportJob?.cancel()
        previewPlayer.stop()
        recorder.stopAndRelease(deleteFile = true)
        MediaDocumentLoader.purgeTemporaryCacheFiles(getApplication<Application>().cacheDir)
    }
}
