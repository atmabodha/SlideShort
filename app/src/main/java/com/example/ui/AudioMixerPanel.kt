package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.TimelineMath
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioInkMuted
import com.example.ui.theme.StudioInkSecondary
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceHighest
import com.example.viewmodel.StudioUiState
import kotlin.math.roundToInt

/**
 * Dual-track studio audio mixer with separate volume controls for the user's voiceover recording
 * and their chosen background music file from phone storage.
 */
@Composable
fun AudioMixerPanel(
    state: StudioUiState,
    onPickMusicFile: () -> Unit,
    onRemoveMusicFile: () -> Unit,
    onVoiceVolumeChange: (Float) -> Unit,
    onToggleVoiceMute: () -> Unit,
    onScoreVolumeChange: (Float) -> Unit,
    onToggleScoreMute: () -> Unit,
    onTrackOffsetChange: (Long) -> Unit,
    onToggleTrackLoop: () -> Unit,
    onToggleTrackFadeOut: () -> Unit,
    onToggleAutoDucking: () -> Unit,
    onTogglePreview: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Live Mix Preview Bar so users hear volume balance adjustments immediately
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(StudioEmerald.copy(alpha = 0.16f))
                            .testTag("mixer_preview_play_button"),
                    ) {
                        Icon(
                            imageVector = if (state.isPreviewPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPreviewPlaying) {
                                stringResource(R.string.cd_pause_preview)
                            } else {
                                stringResource(R.string.cd_play_preview)
                            },
                            tint = StudioEmerald,
                        )
                    }
                    Column {
                        Text(
                            text = if (state.isPreviewPlaying) "Playing Live Mix" else "Preview Audio Balance",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Adjust either volume slider live while listening",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioInkMuted,
                        )
                    }
                }
            }
        }

        // TRACK 1: Voiceover Recording Volume Control
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.4f)),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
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
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(StudioCyan.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Mic,
                                contentDescription = null,
                                tint = StudioCyan,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.mixer_voice_label),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (state.recordedDurationMs > 200L) {
                                    "Recorded • ${TimelineMath.formatTimecode(state.recordedDurationMs)}"
                                } else {
                                    "No recording yet — record in the Record tab"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioInkMuted,
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val voicePct = if (state.mixSettings.voiceMuted) 0 else (state.mixSettings.voiceVolume * 100f).roundToInt()
                        Text(
                            text = "$voicePct%",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.mixSettings.voiceMuted) StudioInkMuted else StudioCyan,
                        )
                        IconButton(
                            onClick = onToggleVoiceMute,
                            modifier = Modifier.testTag("voice_mute_button"),
                        ) {
                            Icon(
                                imageVector = if (state.mixSettings.voiceMuted) {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                },
                                contentDescription = stringResource(R.string.cd_mute_voice),
                                tint = if (state.mixSettings.voiceMuted) StudioCrimson else StudioCyan,
                            )
                        }
                    }
                }

                Slider(
                    value = if (state.mixSettings.voiceMuted) 0f else state.mixSettings.voiceVolume,
                    onValueChange = onVoiceVolumeChange,
                    valueRange = 0f..2.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = StudioCyan,
                        activeTrackColor = StudioCyan,
                        inactiveTrackColor = StudioSurfaceHighest,
                    ),
                    modifier = Modifier.testTag("voice_volume_slider"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("0%", style = MaterialTheme.typography.labelSmall, color = StudioInkMuted)
                    Text("100% Normal", style = MaterialTheme.typography.labelSmall, color = StudioInkMuted)
                    Text("200% Boost", style = MaterialTheme.typography.labelSmall, color = StudioCyan)
                }
            }
        }

        // TRACK 2: Background Score (Music File From Phone) + Separate Volume Control
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioAmber.copy(alpha = 0.45f)),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(StudioAmber.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MusicNote,
                                contentDescription = null,
                                tint = StudioAmber,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.mixer_score_label),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = state.backgroundTrack?.let {
                                    "${it.displayName} • ${TimelineMath.formatShortDuration(it.durationMs)}"
                                } ?: "Add MP3, M4A, WAV or audio from your phone",
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioInkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (state.backgroundTrack != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val scorePct = if (state.mixSettings.scoreMuted) 0 else (state.mixSettings.scoreVolume * 100f).roundToInt()
                            Text(
                                text = "$scorePct%",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (state.mixSettings.scoreMuted) StudioInkMuted else StudioAmber,
                            )
                            IconButton(
                                onClick = onToggleScoreMute,
                                modifier = Modifier.testTag("score_mute_button"),
                            ) {
                                Icon(
                                    imageVector = if (state.mixSettings.scoreMuted) {
                                        Icons.AutoMirrored.Filled.VolumeOff
                                    } else {
                                        Icons.AutoMirrored.Filled.VolumeUp
                                    },
                                    contentDescription = stringResource(R.string.cd_mute_score),
                                    tint = if (state.mixSettings.scoreMuted) StudioCrimson else StudioAmber,
                                )
                            }
                        }
                    }
                }

                if (state.backgroundTrack == null) {
                    Button(
                        onClick = onPickMusicFile,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pick_music_file_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StudioAmber,
                            contentColor = Color.Black,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LibraryMusic,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_add_score),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                } else {
                    // Separate Background Score Volume Slider
                    Slider(
                        value = if (state.mixSettings.scoreMuted) 0f else state.mixSettings.scoreVolume,
                        onValueChange = onScoreVolumeChange,
                        valueRange = 0f..1.5f,
                        colors = SliderDefaults.colors(
                            thumbColor = StudioAmber,
                            activeTrackColor = StudioAmber,
                            inactiveTrackColor = StudioSurfaceHighest,
                        ),
                        modifier = Modifier.testTag("score_volume_slider"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("0%", style = MaterialTheme.typography.labelSmall, color = StudioInkMuted)
                        Text("25% Subtle Bed", style = MaterialTheme.typography.labelSmall, color = StudioInkMuted)
                        Text("150%", style = MaterialTheme.typography.labelSmall, color = StudioAmber)
                    }

                    // Music Start Offset Selector
                    val maxOffset = (state.backgroundTrack.durationMs - 1000L).coerceAtLeast(1000L)
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Start Music At",
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioInkSecondary,
                            )
                            Text(
                                text = TimelineMath.formatShortDuration(state.backgroundTrack.startOffsetMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioAmber,
                            )
                        }
                        Slider(
                            value = state.backgroundTrack.startOffsetMs.toFloat().coerceIn(0f, maxOffset.toFloat()),
                            onValueChange = { onTrackOffsetChange(it.toLong()) },
                            valueRange = 0f..maxOffset.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = StudioAmber,
                                activeTrackColor = StudioAmber.copy(alpha = 0.7f),
                                inactiveTrackColor = StudioSurfaceHighest,
                            ),
                            modifier = Modifier.testTag("score_offset_slider"),
                        )
                    }

                    // Audio Processing Chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = state.backgroundTrack.loop,
                            onClick = onToggleTrackLoop,
                            label = { Text("Loop", style = MaterialTheme.typography.bodySmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StudioAmber.copy(alpha = 0.2f),
                                selectedLabelColor = StudioAmber,
                            ),
                            modifier = Modifier.testTag("score_loop_chip"),
                        )
                        FilterChip(
                            selected = state.backgroundTrack.fadeOut,
                            onClick = onToggleTrackFadeOut,
                            label = { Text("Fade Out", style = MaterialTheme.typography.bodySmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StudioAmber.copy(alpha = 0.2f),
                                selectedLabelColor = StudioAmber,
                            ),
                            modifier = Modifier.testTag("score_fade_chip"),
                        )
                        FilterChip(
                            selected = state.mixSettings.autoDucking,
                            onClick = onToggleAutoDucking,
                            label = { Text("Auto-Duck", style = MaterialTheme.typography.bodySmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StudioCyan.copy(alpha = 0.2f),
                                selectedLabelColor = StudioCyan,
                            ),
                            modifier = Modifier.testTag("score_ducking_chip"),
                        )
                    }

                    // Change or Remove Track Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onPickMusicFile,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("change_music_file_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StudioBorder),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LibraryMusic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_change_score))
                        }

                        OutlinedButton(
                            onClick = onRemoveMusicFile,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("remove_music_file_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StudioCrimson.copy(alpha = 0.5f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = StudioCrimson),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = stringResource(R.string.action_remove_score),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
