package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.RecordingPhase
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioInkMuted
import com.example.ui.theme.StudioInkSecondary
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceHigh
import com.example.ui.theme.StudioSurfaceHighest
import com.example.viewmodel.StudioUiState

@Composable
fun RecordPanel(
    state: StudioUiState,
    onRequestRecordStart: () -> Unit,
    onPauseRecord: () -> Unit,
    onResumeRecord: () -> Unit,
    onStopRecord: () -> Unit,
    onRetake: () -> Unit,
    onTogglePreview: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onToggleMaxDuration: () -> Unit,
    onToggleMonitorScore: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Dedicated PDF page-turn buttons — explicitly outside the recorded 9:16 frame
        if (state.isPdf && state.pageCount > 1) {
            PdfPageDeckControls(
                currentPage = state.currentPage,
                pageCount = state.pageCount,
                cuesRecorded = state.pageCues.size,
                isRecording = state.recordingPhase == RecordingPhase.RECORDING,
                onPrevPage = onPrevPage,
                onNextPage = onNextPage,
            )
        }

        // Studio VU Meter + Shorts Duration Cap toggle
        StudioVuMeterBar(
            amplitude = state.liveAmplitude,
            isRecording = state.recordingPhase == RecordingPhase.RECORDING,
            maxDurationMs = state.maxDurationMs,
            canToggleMax = state.recordingPhase == RecordingPhase.IDLE,
            onToggleMaxDuration = onToggleMaxDuration,
        )

        // Primary Transport Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            when (state.recordingPhase) {
                RecordingPhase.IDLE -> {
                    Spacer(modifier = Modifier.width(64.dp))
                    RecordShutterButton(
                        isRecording = false,
                        onClick = onRequestRecordStart,
                        modifier = Modifier.testTag("record_start_button"),
                    )
                    Spacer(modifier = Modifier.width(64.dp))
                }

                RecordingPhase.RECORDING -> {
                    StudioRoundActionButton(
                        icon = Icons.Filled.Pause,
                        label = "Pause",
                        tint = StudioAmber,
                        onClick = onPauseRecord,
                        modifier = Modifier.testTag("record_pause_button"),
                    )
                    RecordShutterButton(
                        isRecording = true,
                        onClick = onStopRecord,
                        modifier = Modifier.testTag("record_stop_button"),
                    )
                    Spacer(modifier = Modifier.width(64.dp))
                }

                RecordingPhase.PAUSED -> {
                    StudioRoundActionButton(
                        icon = Icons.Filled.Mic,
                        label = "Resume",
                        tint = StudioCrimson,
                        onClick = onResumeRecord,
                        modifier = Modifier.testTag("record_resume_button"),
                    )
                    RecordShutterButton(
                        isRecording = true,
                        onClick = onStopRecord,
                        modifier = Modifier.testTag("record_stop_button"),
                    )
                    StudioRoundActionButton(
                        icon = Icons.Filled.Replay,
                        label = "Retake",
                        tint = StudioInkSecondary,
                        onClick = onRetake,
                        modifier = Modifier.testTag("record_retake_button"),
                    )
                }

                RecordingPhase.COMPLETED -> {
                    StudioRoundActionButton(
                        icon = if (state.isPreviewPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        label = if (state.isPreviewPlaying) "Pause" else "Preview",
                        tint = StudioCyan,
                        onClick = onTogglePreview,
                        modifier = Modifier.testTag("record_preview_button"),
                    )
                    StudioRoundActionButton(
                        icon = Icons.Filled.Replay,
                        label = "Retake",
                        tint = StudioCrimson,
                        onClick = onRetake,
                        modifier = Modifier.testTag("record_retake_button"),
                    )
                }
            }
        }

        // Optional: monitor background score while narrating
        if (state.backgroundTrack != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = StudioSurface,
                border = BorderStroke(1.dp, StudioBorder.copy(alpha = 0.7f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Headphones,
                            contentDescription = null,
                            tint = StudioAmber,
                            modifier = Modifier.size(18.dp),
                        )
                        Column {
                            Text(
                                text = "Hear score while recording",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = state.backgroundTrack.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioInkMuted,
                                maxLines = 1,
                            )
                        }
                    }
                    Switch(
                        checked = state.mixSettings.monitorScoreWhileRecording,
                        onCheckedChange = { onToggleMonitorScore() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = StudioAmber,
                        ),
                        modifier = Modifier.testTag("monitor_score_switch"),
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfPageDeckControls(
    currentPage: Int,
    pageCount: Int,
    cuesRecorded: Int,
    isRecording: Boolean,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = StudioSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isRecording) StudioCyan.copy(alpha = 0.55f) else StudioBorder,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "PDF PAGE CONTROLS (OFF-CAMERA)",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioCyan,
                )
                Text(
                    text = if (isRecording) "$cuesRecorded turns logged" else "Page ${currentPage + 1} of $pageCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioInkSecondary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onPrevPage,
                    enabled = currentPage > 0,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("pdf_prev_page_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (currentPage > 0) StudioCyan.copy(alpha = 0.6f) else StudioBorder,
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        disabledContentColor = StudioInkMuted,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.NavigateBefore,
                        contentDescription = stringResource(R.string.action_prev_page),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Prev Page",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                Button(
                    onClick = onNextPage,
                    enabled = currentPage < pageCount - 1,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("pdf_next_page_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioSurfaceHighest,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        disabledContainerColor = StudioSurfaceHigh.copy(alpha = 0.5f),
                        disabledContentColor = StudioInkMuted,
                    ),
                ) {
                    Text(
                        text = "Next Page",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.NavigateNext,
                        contentDescription = stringResource(R.string.action_next_page),
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioVuMeterBar(
    amplitude: Float,
    isRecording: Boolean,
    maxDurationMs: Long,
    canToggleMax: Boolean,
    onToggleMaxDuration: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 18-segment studio LED VU bar
        Row(
            modifier = Modifier
                .weight(1f)
                .height(22.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(StudioSurface)
                .border(1.dp, StudioBorder, RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val segments = 18
            val activeSegments = if (isRecording) (amplitude * segments).toInt().coerceIn(0, segments) else 0
            for (i in 0 until segments) {
                val active = i < activeSegments
                val segColor = when {
                    !active -> StudioSurfaceHighest
                    i >= 15 -> StudioCrimson
                    i >= 11 -> StudioAmber
                    else -> StudioEmerald
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(segColor),
                )
            }
        }

        // 60s / 3m Shorts Limit Pill
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = canToggleMax, onClick = onToggleMaxDuration)
                .testTag("shorts_limit_toggle"),
            shape = RoundedCornerShape(10.dp),
            color = StudioSurfaceHigh,
            border = BorderStroke(1.dp, StudioBorder),
        ) {
            Text(
                text = if (maxDurationMs <= 60_000L) "60s MAX" else "3m MAX",
                style = MaterialTheme.typography.labelSmall,
                color = if (canToggleMax) StudioAmber else StudioInkMuted,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun RecordShutterButton(
    isRecording: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(68.dp)
            .clip(CircleShape)
            .border(3.dp, Color.White.copy(alpha = 0.9f), CircleShape)
            .padding(6.dp)
            .clip(CircleShape)
            .background(StudioCrimson)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (isRecording) {
            Icon(
                imageVector = Icons.Filled.Stop,
                contentDescription = stringResource(R.string.action_record_stop),
                tint = Color.White,
                modifier = Modifier.size(28.dp),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Mic,
                contentDescription = stringResource(R.string.action_record_start),
                tint = Color.White,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun StudioRoundActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(StudioSurfaceHigh)
                .border(1.dp, tint.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = StudioInkSecondary,
        )
    }
}
