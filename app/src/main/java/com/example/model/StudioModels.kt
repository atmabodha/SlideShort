package com.example.model

import android.net.Uri
import java.util.UUID

sealed interface MediaSource {
    val uri: Uri
    val displayName: String

    data class ImageSource(
        override val uri: Uri,
        override val displayName: String,
    ) : MediaSource

    data class PdfSource(
        override val uri: Uri,
        override val displayName: String,
        val pageCount: Int,
    ) : MediaSource
}

data class PageCue(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long,
    val pageIndex: Int,
)

enum class BackdropStyle(val label: String) {
    AMBIENT_BLUR("Ambient Blur"),
    OBSIDIAN("Matte Black"),
    WARM_PAPER("Warm Paper"),
    MIDNIGHT_GRADIENT("Midnight"),
}

enum class ScaleMode(val label: String) {
    FIT("Fit Full"),
    FILL("Fill 9:16"),
}

enum class PageTransition(val label: String, val durationMs: Long) {
    CUT("Instant Cut", 0L),
    CROSSFADE("Crossfade", 260L),
    SLIDE("Slide Left", 280L),
}

enum class ExportResolution(val label: String, val width: Int, val height: Int, val videoBitrate: Int) {
    HD_720("720p Fast", 720, 1280, 4_500_000),
    FHD_1080("1080p Full HD", 1080, 1920, 8_000_000),
}

data class BackgroundTrack(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val startOffsetMs: Long = 0L,
    val loop: Boolean = true,
    val fadeOut: Boolean = true,
)

data class AudioMixSettings(
    val voiceVolume: Float = 1.0f, // 0f..2f (0%..200%)
    val voiceMuted: Boolean = false,
    val scoreVolume: Float = 0.28f, // 0f..1.5f (0%..150%)
    val scoreMuted: Boolean = false,
    val autoDucking: Boolean = false,
    val monitorScoreWhileRecording: Boolean = false,
) {
    val effectiveVoiceGain: Float
        get() = if (voiceMuted) 0f else voiceVolume.coerceIn(0f, 2.0f)

    val effectiveScoreGain: Float
        get() = if (scoreMuted) 0f else scoreVolume.coerceIn(0f, 1.5f)
}

data class VideoEditSettings(
    val backdropStyle: BackdropStyle = BackdropStyle.AMBIENT_BLUR,
    val scaleMode: ScaleMode = ScaleMode.FIT,
    val zoom: Float = 1.0f,
    val panX: Float = 0f, // normalized -1f..1f
    val panY: Float = 0f, // normalized -1f..1f
    val transition: PageTransition = PageTransition.CROSSFADE,
    val captionText: String = "",
    val showCaption: Boolean = false,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L, // 0 means untrimmed (use full voice duration)
)

enum class RecordingPhase {
    IDLE,
    RECORDING,
    PAUSED,
    COMPLETED,
}

enum class StudioTab {
    RECORD,
    EDIT,
    MIXER,
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(val progress: Float, val statusMessage: String) : ExportState
    data class Success(val uri: Uri, val displayName: String, val durationMs: Long) : ExportState
    data class Error(val message: String) : ExportState
}

data class ExportedShort(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val dateAddedSec: Long,
    val sizeBytes: Long,
)

/**
 * Resolves which PDF page (and transition blend factor) should be displayed at a given timeline timestamp.
 */
data class PageRenderState(
    val currentPage: Int,
    val previousPage: Int? = null,
    val transitionProgress: Float = 1f, // 0f = fully previousPage, 1f = fully currentPage
)

object TimelineMath {
    fun resolvePageAt(
        cues: List<PageCue>,
        timestampMs: Long,
        transition: PageTransition,
        fallbackPage: Int = 0,
    ): PageRenderState {
        if (cues.isEmpty()) return PageRenderState(currentPage = fallbackPage)
        val sorted = cues.sortedBy { it.timestampMs }
        var activeIdx = 0
        for (i in sorted.indices) {
            if (sorted[i].timestampMs <= timestampMs) {
                activeIdx = i
            } else {
                break
            }
        }
        val activeCue = sorted[activeIdx]
        if (activeIdx == 0 || transition == PageTransition.CUT || transition.durationMs <= 0L) {
            return PageRenderState(currentPage = activeCue.pageIndex)
        }
        val elapsedSinceSwitch = timestampMs - activeCue.timestampMs
        if (elapsedSinceSwitch in 0 until transition.durationMs) {
            val prevCue = sorted[activeIdx - 1]
            if (prevCue.pageIndex != activeCue.pageIndex) {
                val t = (elapsedSinceSwitch.toFloat() / transition.durationMs.toFloat()).coerceIn(0f, 1f)
                // Smoothstep easing for natural visual transition
                val eased = t * t * (3f - 2f * t)
                return PageRenderState(
                    currentPage = activeCue.pageIndex,
                    previousPage = prevCue.pageIndex,
                    transitionProgress = eased,
                )
            }
        }
        return PageRenderState(currentPage = activeCue.pageIndex)
    }

    fun effectiveTrimRange(totalDurationMs: Long, trimStartMs: Long, trimEndMs: Long): LongRange {
        if (totalDurationMs <= 0L) return 0L..0L
        val safeStart = trimStartMs.coerceIn(0L, (totalDurationMs - 200L).coerceAtLeast(0L))
        val rawEnd = if (trimEndMs <= 0L || trimEndMs > totalDurationMs) totalDurationMs else trimEndMs
        val safeEnd = rawEnd.coerceAtLeast((safeStart + 200L).coerceAtMost(totalDurationMs))
        return safeStart..safeEnd
    }

    fun formatTimecode(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val tenths = (clamped % 1000L) / 100L
        return String.format(java.util.Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
    }

    fun formatShortDuration(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(java.util.Locale.US, "%d:%02d", minutes, seconds)
    }
}
