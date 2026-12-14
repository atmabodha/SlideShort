package com.example.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.ShortsFrameComposer
import com.example.model.RecordingPhase
import com.example.model.TimelineMath
import com.example.model.VideoEditSettings
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioInkMuted
import com.example.ui.theme.StudioInkSecondary
import com.example.ui.theme.StudioSurface

/**
 * Displays the true 9:16 YouTube Shorts vertical frame using the exact same ShortsFrameComposer
 * used during H.264 MP4 export. All UI controls stay OUTSIDE the recorded frame boundary.
 */
@Composable
fun StagePreviewCard(
    stageBitmap: Bitmap?,
    previousBitmap: Bitmap?,
    transitionProgress: Float,
    editSettings: VideoEditSettings,
    recordingPhase: RecordingPhase,
    recordedDurationMs: Long,
    maxDurationMs: Long,
    isPdf: Boolean,
    currentPage: Int,
    pageCount: Int,
    enableGestures: Boolean,
    onZoomChange: (Float) -> Unit,
    onPanDelta: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pulseTransition = rememberInfiniteTransition(label = "recPulse")
    val recDotAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(550),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "recDotAlpha",
    )

    val stageCd = stringResource(R.string.cd_stage_preview)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Telemetry strip OUTSIDE the 9:16 recorded canvas
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                color = StudioSurface,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, StudioBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.VisibilityOff,
                        contentDescription = null,
                        tint = StudioEmerald,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = stringResource(R.string.clean_feed_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioInkSecondary,
                    )
                }
            }

            if (isPdf) {
                Surface(
                    color = StudioSurface,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, StudioBorder),
                ) {
                    Text(
                        text = "PG ${currentPage + 1} / $pageCount",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // True 9:16 vertical Shorts stage canvas
        val frameBorderColor = when (recordingPhase) {
            RecordingPhase.RECORDING -> StudioCrimson
            RecordingPhase.PAUSED -> MaterialTheme.colorScheme.secondary
            else -> StudioBorder
        }

        Box(
            modifier = Modifier
                .weight(1f, fill = true)
                .aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
                .border(
                    width = if (recordingPhase == RecordingPhase.RECORDING) 2.5.dp else 1.5.dp,
                    color = frameBorderColor,
                    shape = RoundedCornerShape(18.dp),
                )
                .semantics { contentDescription = stageCd }
                .testTag("shorts_9_16_stage")
                .then(
                    if (enableGestures) {
                        Modifier.pointerInput(editSettings.zoom) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                if (zoom != 1f) {
                                    onZoomChange(editSettings.zoom * zoom)
                                }
                                if (pan.x != 0f || pan.y != 0f) {
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    onPanDelta(pan.x / (w * 0.5f), pan.y / (h * 0.5f))
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (stageBitmap != null && !stageBitmap.isRecycled) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width.toInt().coerceAtLeast(1)
                    val h = size.height.toInt().coerceAtLeast(1)
                    ShortsFrameComposer.drawFrame(
                        canvas = drawContext.canvas.nativeCanvas,
                        width = w,
                        height = h,
                        currentBitmap = stageBitmap,
                        previousBitmap = previousBitmap?.takeIf { !it.isRecycled },
                        transitionProgress = transitionProgress,
                        settings = editSettings,
                    )
                }
            } else {
                Text(
                    text = "Loading preview...",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioInkMuted,
                )
            }
        }

        // Live REC timecode readout BELOW the 9:16 frame (never inside the recorded frame)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (recordingPhase == RecordingPhase.RECORDING) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .alpha(recDotAlpha)
                        .clip(CircleShape)
                        .background(StudioCrimson),
                )
                Text(
                    text = "REC",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioCrimson,
                )
            } else if (recordingPhase == RecordingPhase.PAUSED) {
                Icon(
                    imageVector = Icons.Filled.FiberManualRecord,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(10.dp),
                )
                Text(
                    text = "PAUSED",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
            Text(
                text = "${TimelineMath.formatTimecode(recordedDurationMs)} / ${TimelineMath.formatShortDuration(maxDurationMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
