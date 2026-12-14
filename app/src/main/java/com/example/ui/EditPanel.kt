package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BackdropStyle
import com.example.model.PageCue
import com.example.model.PageTransition
import com.example.model.ScaleMode
import com.example.model.TimelineMath
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioInkMuted
import com.example.ui.theme.StudioInkSecondary
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceHigh
import com.example.ui.theme.StudioSurfaceHighest
import com.example.viewmodel.StudioUiState

@Composable
fun EditPanel(
    state: StudioUiState,
    onTogglePreview: () -> Unit,
    onSeekPreview: (Long) -> Unit,
    onTrimStartChange: (Long) -> Unit,
    onTrimEndChange: (Long) -> Unit,
    onNudgeCue: (String, Long) -> Unit,
    onDeleteCue: (String) -> Unit,
    onAddCueAtPlayhead: (Int) -> Unit,
    onBackdropChange: (BackdropStyle) -> Unit,
    onScaleModeChange: (ScaleMode) -> Unit,
    onZoomChange: (Float) -> Unit,
    onResetFraming: () -> Unit,
    onTransitionChange: (PageTransition) -> Unit,
    onToggleCaption: (Boolean) -> Unit,
    onCaptionTextChange: (String) -> Unit,
) {
    val totalMs = state.effectiveTimelineDurationMs.coerceAtLeast(1000L)
    val trimRange = state.effectiveTrimRange

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Timeline Scrubber & Voiceover Trim
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IconButton(
                            onClick = onTogglePreview,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(StudioCyan.copy(alpha = 0.16f))
                                .testTag("edit_preview_play_button"),
                        ) {
                            Icon(
                                imageVector = if (state.isPreviewPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (state.isPreviewPlaying) {
                                    stringResource(R.string.cd_pause_preview)
                                } else {
                                    stringResource(R.string.cd_play_preview)
                                },
                                tint = StudioCyan,
                            )
                        }
                        Column {
                            Text(
                                text = "TIMELINE & TRIM",
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioCyan,
                            )
                            Text(
                                text = "${TimelineMath.formatTimecode(state.previewPositionMs)}  •  Clip ${TimelineMath.formatTimecode(trimRange.last - trimRange.first)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                // Waveform + Page Cue Marker Visualization
                TimelineWaveformBar(
                    peaks = state.waveformPeaks,
                    pageCues = state.pageCues,
                    totalMs = totalMs,
                    trimRange = trimRange,
                    playheadMs = state.previewPositionMs,
                )

                // Playhead Scrub Slider
                Slider(
                    value = state.previewPositionMs.toFloat().coerceIn(
                        trimRange.first.toFloat(),
                        trimRange.last.toFloat().coerceAtLeast(trimRange.first.toFloat() + 1f),
                    ),
                    onValueChange = { onSeekPreview(it.toLong()) },
                    valueRange = trimRange.first.toFloat()..trimRange.last.toFloat().coerceAtLeast(trimRange.first.toFloat() + 1f),
                    colors = SliderDefaults.colors(
                        thumbColor = StudioCyan,
                        activeTrackColor = StudioCyan,
                        inactiveTrackColor = StudioSurfaceHighest,
                    ),
                    modifier = Modifier.testTag("timeline_scrub_slider"),
                )

                // Voiceover Trim Range Slider (active once voice is recorded)
                if (state.recordedDurationMs > 1000L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Trim In: ${TimelineMath.formatTimecode(trimRange.first)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioAmber,
                        )
                        Text(
                            text = "Trim Out: ${TimelineMath.formatTimecode(trimRange.last)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioAmber,
                        )
                    }
                    RangeSlider(
                        value = trimRange.first.toFloat()..trimRange.last.toFloat(),
                        onValueChange = { range ->
                            onTrimStartChange(range.start.toLong())
                            onTrimEndChange(range.endInclusive.toLong())
                        },
                        valueRange = 0f..totalMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = StudioAmber,
                            activeTrackColor = StudioAmber,
                            inactiveTrackColor = StudioSurfaceHighest,
                        ),
                        modifier = Modifier.testTag("voice_trim_slider"),
                    )
                }
            }
        }

        // 2. PDF Page-Turn Cue Editor (only for PDFs)
        if (state.isPdf && state.pageCount > 1) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = StudioSurface,
                border = BorderStroke(1.dp, StudioBorder),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "PDF PAGE-TURN TIMING (${state.pageCues.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioAmber,
                        )
                        val nextSuggestedPage = ((state.currentPage + 1) % state.pageCount)
                        TextButton(
                            onClick = { onAddCueAtPlayhead(nextSuggestedPage) },
                            modifier = Modifier.testTag("add_page_cue_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null,
                                tint = StudioCyan,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Turn to P${nextSuggestedPage + 1} here",
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioCyan,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.pageCues.forEachIndexed { idx, cue ->
                            PageCueChip(
                                cue = cue,
                                canModify = idx > 0,
                                onNudgeBack = { onNudgeCue(cue.id, -500L) },
                                onNudgeForward = { onNudgeCue(cue.id, 500L) },
                                onDelete = { onDeleteCue(cue.id) },
                            )
                        }
                    }

                    // Page transition selector
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PageTransition.entries.forEach { transition ->
                            val selected = state.editSettings.transition == transition
                            FilterChip(
                                selected = selected,
                                onClick = { onTransitionChange(transition) },
                                label = { Text(transition.label, style = MaterialTheme.typography.bodySmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = StudioAmber.copy(alpha = 0.2f),
                                    selectedLabelColor = StudioAmber,
                                ),
                                modifier = Modifier.testTag("transition_${transition.name.lowercase()}"),
                            )
                        }
                    }
                }
            }
        }

        // 3. Framing, Zoom & Canvas Backdrop
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "9:16 CANVAS FRAMING",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioInkSecondary,
                    )
                    TextButton(
                        onClick = onResetFraming,
                        modifier = Modifier.testTag("reset_framing_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reset", style = MaterialTheme.typography.labelSmall)
                    }
                }

                // Fit vs Fill toggle
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScaleMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.editSettings.scaleMode == mode,
                            onClick = { onScaleModeChange(mode) },
                            label = { Text(mode.label, style = MaterialTheme.typography.bodySmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StudioCyan.copy(alpha = 0.2f),
                                selectedLabelColor = StudioCyan,
                            ),
                            modifier = Modifier.testTag("scale_mode_${mode.name.lowercase()}"),
                        )
                    }
                }

                // Zoom Slider (users can also pinch/drag directly on the stage!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Zoom",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioInkSecondary,
                    )
                    Slider(
                        value = state.editSettings.zoom,
                        onValueChange = onZoomChange,
                        valueRange = 1.0f..2.5f,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("canvas_zoom_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = StudioCyan,
                            activeTrackColor = StudioCyan,
                            inactiveTrackColor = StudioSurfaceHighest,
                        ),
                    )
                    Text(
                        text = String.format(java.util.Locale.US, "%.1fx", state.editSettings.zoom),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                // Backdrop Style Picker
                Text(
                    text = "Backdrop",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioInkSecondary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BackdropStyle.entries.forEach { style ->
                        FilterChip(
                            selected = state.editSettings.backdropStyle == style,
                            onClick = { onBackdropChange(style) },
                            label = { Text(style.label, style = MaterialTheme.typography.bodySmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StudioCrimson.copy(alpha = 0.22f),
                                selectedLabelColor = StudioCrimson,
                            ),
                            modifier = Modifier.testTag("backdrop_${style.name.lowercase()}"),
                        )
                    }
                }
            }
        }

        // 4. Optional Baked-In Title Caption Overlay
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "Title Banner Overlay",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Optional headline baked into the Short",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioInkMuted,
                        )
                    }
                    Switch(
                        checked = state.editSettings.showCaption,
                        onCheckedChange = onToggleCaption,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = StudioCrimson,
                        ),
                        modifier = Modifier.testTag("caption_toggle_switch"),
                    )
                }
                if (state.editSettings.showCaption) {
                    OutlinedTextField(
                        value = state.editSettings.captionText,
                        onValueChange = onCaptionTextChange,
                        placeholder = { Text("e.g. 5 Key Takeaways From This Page") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("caption_text_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = StudioCrimson,
                            unfocusedBorderColor = StudioBorder,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineWaveformBar(
    peaks: List<Float>,
    pageCues: List<PageCue>,
    totalMs: Long,
    trimRange: LongRange,
    playheadMs: Long,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(StudioSurfaceHigh),
    ) {
        val w = size.width
        val h = size.height
        val denom = totalMs.coerceAtLeast(1L).toFloat()

        // Dim trimmed-out regions
        val startFrac = (trimRange.first / denom).coerceIn(0f, 1f)
        val endFrac = (trimRange.last / denom).coerceIn(startFrac, 1f)
        if (startFrac > 0f) {
            drawRect(
                color = Color.Black.copy(alpha = 0.52f),
                topLeft = Offset.Zero,
                size = Size(w * startFrac, h),
            )
        }
        if (endFrac < 1f) {
            drawRect(
                color = Color.Black.copy(alpha = 0.52f),
                topLeft = Offset(w * endFrac, 0f),
                size = Size(w * (1f - endFrac), h),
            )
        }

        // Draw voiceover waveform bars
        val barCount = if (peaks.isNotEmpty()) peaks.size else 40
        val barSlot = w / barCount.coerceAtLeast(1)
        val barWidth = (barSlot * 0.62f).coerceAtLeast(2f)
        for (i in 0 until barCount) {
            val amp = if (peaks.isNotEmpty()) peaks[i].coerceIn(0.08f, 1f) else 0.14f
            val barH = h * 0.72f * amp
            val x = i * barSlot + (barSlot - barWidth) / 2f
            val frac = x / w.coerceAtLeast(1f)
            val inTrim = frac in startFrac..endFrac
            drawRoundRect(
                color = if (peaks.isNotEmpty() && inTrim) StudioCyan.copy(alpha = 0.85f) else StudioInkMuted.copy(alpha = 0.35f),
                topLeft = Offset(x, (h - barH) / 2f),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(2f, 2f),
            )
        }

        // Draw PDF page-turn vertical markers
        for (cue in pageCues) {
            val cx = ((cue.timestampMs / denom).coerceIn(0f, 1f)) * w
            drawLine(
                color = StudioAmber,
                start = Offset(cx, 0f),
                end = Offset(cx, h),
                strokeWidth = 3f,
            )
        }

        // Draw playhead line
        val px = ((playheadMs / denom).coerceIn(0f, 1f)) * w
        drawLine(
            color = Color.White,
            start = Offset(px, 0f),
            end = Offset(px, h),
            strokeWidth = 4f,
        )
    }
}

@Composable
private fun PageCueChip(
    cue: PageCue,
    canModify: Boolean,
    onNudgeBack: () -> Unit,
    onNudgeForward: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioSurfaceHigh,
        border = BorderStroke(1.dp, StudioAmber.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "P${cue.pageIndex + 1} @ ${TimelineMath.formatTimecode(cue.timestampMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (canModify) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(StudioSurfaceHighest)
                        .clickable(onClick = onNudgeBack)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("-0.5s", style = MaterialTheme.typography.labelSmall, color = StudioAmber)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(StudioSurfaceHighest)
                        .clickable(onClick = onNudgeForward)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("+0.5s", style = MaterialTheme.typography.labelSmall, color = StudioAmber)
                }
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Delete page cue",
                        tint = StudioInkMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}
