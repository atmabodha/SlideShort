package com.example.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ExportResolution
import com.example.model.ExportState
import com.example.model.TimelineMath
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioInkSecondary
import com.example.ui.theme.StudioSurfaceHigh
import com.example.ui.theme.StudioSurfaceHighest

@Composable
fun ExportShortDialog(
    defaultTitle: String,
    clipDurationMs: Long,
    voicePercent: Int,
    scorePercent: Int?,
    exportState: ExportState,
    onStartExport: (String, ExportResolution) -> Unit,
    onCancelExport: () -> Unit,
    onDismiss: () -> Unit,
    onPlayVideo: (Uri) -> Unit,
    onShareVideo: (Uri, String) -> Unit,
) {
    var title by remember(defaultTitle) { mutableStateOf(defaultTitle) }
    var resolution by remember { mutableStateOf(ExportResolution.HD_720) }

    AlertDialog(
        onDismissRequest = {
            if (exportState !is ExportState.Exporting) onDismiss()
        },
        containerColor = StudioSurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = when (exportState) {
                    is ExportState.Success -> stringResource(R.string.export_success_title)
                    is ExportState.Exporting -> "Rendering 9:16 Short..."
                    else -> stringResource(R.string.export_dialog_title)
                },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            when (exportState) {
                ExportState.Idle -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it.take(40) },
                            label = { Text("Video filename") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("export_title_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = StudioCrimson,
                                unfocusedBorderColor = StudioBorder,
                            ),
                        )

                        Text(
                            text = "Resolution (9:16 Vertical • 30fps MP4)",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioInkSecondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ExportResolution.entries.forEach { res ->
                                FilterChip(
                                    selected = resolution == res,
                                    onClick = { resolution = res },
                                    label = { Text(res.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = StudioCrimson.copy(alpha = 0.22f),
                                        selectedLabelColor = StudioCrimson,
                                    ),
                                    modifier = Modifier.testTag("export_res_${res.name.lowercase()}"),
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = StudioSurfaceHighest,
                            border = BorderStroke(1.dp, StudioBorder),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "Duration: ${TimelineMath.formatTimecode(clipDurationMs)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = buildString {
                                        append("Voice: $voicePercent%")
                                        if (scorePercent != null) append("  •  Score: $scorePercent%")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StudioInkSecondary,
                                )
                                Text(
                                    text = "Clean video feed: on-screen PDF buttons are excluded.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StudioEmerald,
                                )
                            }
                        }
                    }
                }

                is ExportState.Exporting -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { exportState.progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                            color = StudioCrimson,
                            trackColor = StudioSurfaceHighest,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = exportState.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioInkSecondary,
                            )
                            Text(
                                text = "${(exportState.progress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioCyan,
                            )
                        }
                    }
                }

                is ExportState.Success -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = StudioEmerald,
                            modifier = Modifier.size(52.dp),
                        )
                        Text(
                            text = "${exportState.displayName}.mp4 (${TimelineMath.formatShortDuration(exportState.durationMs)}) saved to Movies/SlideShort.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StudioInkSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onPlayVideo(exportState.uri) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("export_watch_button"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.action_play_short))
                            }
                            Button(
                                onClick = { onShareVideo(exportState.uri, exportState.displayName) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("export_share_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = StudioCrimson,
                                    contentColor = Color.White,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Share")
                            }
                        }
                    }
                }

                is ExportState.Error -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = StudioCrimson,
                            )
                            Text(
                                text = "Export Failed",
                                style = MaterialTheme.typography.titleMedium,
                                color = StudioCrimson,
                            )
                        }
                        Text(
                            text = exportState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioInkSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            when (exportState) {
                ExportState.Idle -> {
                    Button(
                        onClick = { onStartExport(title, resolution) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StudioCrimson,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.testTag("export_confirm_button"),
                    ) {
                        Text("Render & Save MP4")
                    }
                }

                is ExportState.Exporting -> {
                    TextButton(
                        onClick = onCancelExport,
                        modifier = Modifier.testTag("export_cancel_button"),
                    ) {
                        Text("Cancel", color = StudioCrimson)
                    }
                }

                is ExportState.Success -> {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("export_done_button"),
                    ) {
                        Text(stringResource(R.string.action_done), color = StudioCyan)
                    }
                }

                is ExportState.Error -> {
                    Button(
                        onClick = { onStartExport(title, resolution) },
                        colors = ButtonDefaults.buttonColors(containerColor = StudioCrimson),
                    ) {
                        Text("Try Again")
                    }
                }
            }
        },
        dismissButton = {
            if (exportState is ExportState.Idle || exportState is ExportState.Error) {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = StudioInkSecondary)
                }
            }
        },
    )
}
