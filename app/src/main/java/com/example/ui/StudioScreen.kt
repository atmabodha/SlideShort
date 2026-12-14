package com.example.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BackdropStyle
import com.example.model.ExportResolution
import com.example.model.PageTransition
import com.example.model.ScaleMode
import com.example.model.StudioTab
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioInkMuted
import com.example.ui.theme.StudioInkSecondary
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceHigh
import com.example.viewmodel.StudioUiState
import kotlin.math.roundToInt

@Composable
fun StudioScreen(
    state: StudioUiState,
    defaultExportTitle: String,
    showMicRationale: Boolean,
    onDismissMicRationale: () -> Unit,
    onGrantMicPermission: () -> Unit,
    onBackToHome: () -> Unit,
    onSelectTab: (StudioTab) -> Unit,
    onRequestRecordStart: () -> Unit,
    onPauseRecord: () -> Unit,
    onResumeRecord: () -> Unit,
    onStopRecord: () -> Unit,
    onRetake: () -> Unit,
    onTogglePreview: () -> Unit,
    onSeekPreview: (Long) -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onToggleMaxDuration: () -> Unit,
    onToggleMonitorScore: () -> Unit,
    onTrimStartChange: (Long) -> Unit,
    onTrimEndChange: (Long) -> Unit,
    onNudgeCue: (String, Long) -> Unit,
    onDeleteCue: (String) -> Unit,
    onAddCueAtPlayhead: (Int) -> Unit,
    onBackdropChange: (BackdropStyle) -> Unit,
    onScaleModeChange: (ScaleMode) -> Unit,
    onZoomChange: (Float) -> Unit,
    onPanDelta: (Float, Float) -> Unit,
    onResetFraming: () -> Unit,
    onTransitionChange: (PageTransition) -> Unit,
    onToggleCaption: (Boolean) -> Unit,
    onCaptionTextChange: (String) -> Unit,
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
    onOpenExportDialog: () -> Unit,
    onStartExport: (String, ExportResolution) -> Unit,
    onCancelExport: () -> Unit,
    onDismissExportDialog: () -> Unit,
    onPlayExportedVideo: (Uri) -> Unit,
    onShareExportedVideo: (Uri, String) -> Unit,
) {
    BackHandler {
        onBackToHome()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioObsidian)
            .statusBarsPadding(),
    ) {
        // Top Studio Action Bar
        StudioTopBar(
            title = state.mediaSource?.displayName ?: "Studio",
            canExport = state.canExport,
            onBack = onBackToHome,
            onExportClick = onOpenExportDialog,
        )

        // Adaptive Main Workspace (Phone stacked, Tablet/Foldable side-by-side)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val isWide = maxWidth >= 700.dp
            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StagePreviewCard(
                        stageBitmap = state.stageBitmap,
                        previousBitmap = state.previousStageBitmap,
                        transitionProgress = state.transitionProgress,
                        editSettings = state.editSettings,
                        recordingPhase = state.recordingPhase,
                        recordedDurationMs = state.recordedDurationMs,
                        maxDurationMs = state.maxDurationMs,
                        isPdf = state.isPdf,
                        currentPage = state.currentPage,
                        pageCount = state.pageCount,
                        enableGestures = state.activeTab == StudioTab.EDIT,
                        onZoomChange = onZoomChange,
                        onPanDelta = onPanDelta,
                        modifier = Modifier
                            .weight(0.48f)
                            .fillMaxHeight()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Box(
                        modifier = Modifier
                            .weight(0.52f)
                            .fillMaxHeight()
                            .background(StudioSurface.copy(alpha = 0.45f)),
                    ) {
                        StudioTabContent(
                            state = state,
                            onRequestRecordStart = onRequestRecordStart,
                            onPauseRecord = onPauseRecord,
                            onResumeRecord = onResumeRecord,
                            onStopRecord = onStopRecord,
                            onRetake = onRetake,
                            onTogglePreview = onTogglePreview,
                            onSeekPreview = onSeekPreview,
                            onPrevPage = onPrevPage,
                            onNextPage = onNextPage,
                            onToggleMaxDuration = onToggleMaxDuration,
                            onToggleMonitorScore = onToggleMonitorScore,
                            onTrimStartChange = onTrimStartChange,
                            onTrimEndChange = onTrimEndChange,
                            onNudgeCue = onNudgeCue,
                            onDeleteCue = onDeleteCue,
                            onAddCueAtPlayhead = onAddCueAtPlayhead,
                            onBackdropChange = onBackdropChange,
                            onScaleModeChange = onScaleModeChange,
                            onZoomChange = onZoomChange,
                            onResetFraming = onResetFraming,
                            onTransitionChange = onTransitionChange,
                            onToggleCaption = onToggleCaption,
                            onCaptionTextChange = onCaptionTextChange,
                            onPickMusicFile = onPickMusicFile,
                            onRemoveMusicFile = onRemoveMusicFile,
                            onVoiceVolumeChange = onVoiceVolumeChange,
                            onToggleVoiceMute = onToggleVoiceMute,
                            onScoreVolumeChange = onScoreVolumeChange,
                            onToggleScoreMute = onToggleScoreMute,
                            onTrackOffsetChange = onTrackOffsetChange,
                            onToggleTrackLoop = onToggleTrackLoop,
                            onToggleTrackFadeOut = onToggleTrackFadeOut,
                            onToggleAutoDucking = onToggleAutoDucking,
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Upper 9:16 Stage (slightly taller in Record tab for clear slide reading)
                    val stageWeight = if (state.activeTab == StudioTab.RECORD) 0.50f else 0.40f
                    StagePreviewCard(
                        stageBitmap = state.stageBitmap,
                        previousBitmap = state.previousStageBitmap,
                        transitionProgress = state.transitionProgress,
                        editSettings = state.editSettings,
                        recordingPhase = state.recordingPhase,
                        recordedDurationMs = state.recordedDurationMs,
                        maxDurationMs = state.maxDurationMs,
                        isPdf = state.isPdf,
                        currentPage = state.currentPage,
                        pageCount = state.pageCount,
                        enableGestures = state.activeTab == StudioTab.EDIT,
                        onZoomChange = onZoomChange,
                        onPanDelta = onPanDelta,
                        modifier = Modifier
                            .weight(stageWeight)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    )

                    HorizontalDivider(color = StudioBorder.copy(alpha = 0.7f))

                    // Lower Tool Deck
                    Box(
                        modifier = Modifier
                            .weight(1f - stageWeight)
                            .fillMaxWidth()
                            .background(StudioObsidian),
                    ) {
                        StudioTabContent(
                            state = state,
                            onRequestRecordStart = onRequestRecordStart,
                            onPauseRecord = onPauseRecord,
                            onResumeRecord = onResumeRecord,
                            onStopRecord = onStopRecord,
                            onRetake = onRetake,
                            onTogglePreview = onTogglePreview,
                            onSeekPreview = onSeekPreview,
                            onPrevPage = onPrevPage,
                            onNextPage = onNextPage,
                            onToggleMaxDuration = onToggleMaxDuration,
                            onToggleMonitorScore = onToggleMonitorScore,
                            onTrimStartChange = onTrimStartChange,
                            onTrimEndChange = onTrimEndChange,
                            onNudgeCue = onNudgeCue,
                            onDeleteCue = onDeleteCue,
                            onAddCueAtPlayhead = onAddCueAtPlayhead,
                            onBackdropChange = onBackdropChange,
                            onScaleModeChange = onScaleModeChange,
                            onZoomChange = onZoomChange,
                            onResetFraming = onResetFraming,
                            onTransitionChange = onTransitionChange,
                            onToggleCaption = onToggleCaption,
                            onCaptionTextChange = onCaptionTextChange,
                            onPickMusicFile = onPickMusicFile,
                            onRemoveMusicFile = onRemoveMusicFile,
                            onVoiceVolumeChange = onVoiceVolumeChange,
                            onToggleVoiceMute = onToggleVoiceMute,
                            onScoreVolumeChange = onScoreVolumeChange,
                            onToggleScoreMute = onToggleScoreMute,
                            onTrackOffsetChange = onTrackOffsetChange,
                            onToggleTrackLoop = onToggleTrackLoop,
                            onToggleTrackFadeOut = onToggleTrackFadeOut,
                            onToggleAutoDucking = onToggleAutoDucking,
                        )
                    }
                }
            }
        }

        // Standard Material 3 Studio NavigationBar respecting navigation bar insets
        HorizontalDivider(color = StudioBorder)
        NavigationBar(
            containerColor = StudioSurface,
            tonalElevation = 0.dp,
            modifier = Modifier.navigationBarsPadding(),
        ) {
            NavigationBarItem(
                selected = state.activeTab == StudioTab.RECORD,
                onClick = { onSelectTab(StudioTab.RECORD) },
                icon = {
                    Icon(
                        imageVector = if (state.activeTab == StudioTab.RECORD) Icons.Filled.Mic else Icons.Outlined.MicNone,
                        contentDescription = stringResource(R.string.tab_record),
                    )
                },
                label = { Text(stringResource(R.string.tab_record)) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = StudioCrimson,
                    selectedTextColor = StudioCrimson,
                    indicatorColor = StudioCrimson.copy(alpha = 0.16f),
                    unselectedIconColor = StudioInkMuted,
                    unselectedTextColor = StudioInkMuted,
                ),
                modifier = Modifier.testTag("studio_tab_record"),
            )
            NavigationBarItem(
                selected = state.activeTab == StudioTab.EDIT,
                onClick = { onSelectTab(StudioTab.EDIT) },
                icon = {
                    Icon(
                        imageVector = if (state.activeTab == StudioTab.EDIT) Icons.Filled.Tune else Icons.Outlined.Tune,
                        contentDescription = stringResource(R.string.tab_edit),
                    )
                },
                label = { Text(stringResource(R.string.tab_edit)) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = StudioCyan,
                    selectedTextColor = StudioCyan,
                    indicatorColor = StudioCyan.copy(alpha = 0.16f),
                    unselectedIconColor = StudioInkMuted,
                    unselectedTextColor = StudioInkMuted,
                ),
                modifier = Modifier.testTag("studio_tab_edit"),
            )
            NavigationBarItem(
                selected = state.activeTab == StudioTab.MIXER,
                onClick = { onSelectTab(StudioTab.MIXER) },
                icon = {
                    Icon(
                        imageVector = if (state.activeTab == StudioTab.MIXER) Icons.Filled.GraphicEq else Icons.Outlined.GraphicEq,
                        contentDescription = stringResource(R.string.tab_mixer),
                    )
                },
                label = { Text(stringResource(R.string.tab_mixer)) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = StudioAmber,
                    selectedTextColor = StudioAmber,
                    indicatorColor = StudioAmber.copy(alpha = 0.16f),
                    unselectedIconColor = StudioInkMuted,
                    unselectedTextColor = StudioInkMuted,
                ),
                modifier = Modifier.testTag("studio_tab_mixer"),
            )
        }
    }

    if (showMicRationale) {
        AlertDialog(
            onDismissRequest = onDismissMicRationale,
            containerColor = StudioSurfaceHigh,
            title = { Text(stringResource(R.string.permission_mic_title)) },
            text = {
                Text(
                    text = stringResource(R.string.permission_mic_body),
                    color = StudioInkSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = onGrantMicPermission,
                    colors = ButtonDefaults.buttonColors(containerColor = StudioCrimson),
                ) {
                    Text(stringResource(R.string.permission_mic_grant))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissMicRationale) {
                    Text("Not Now", color = StudioInkSecondary)
                }
            },
        )
    }

    if (state.showExportDialog) {
        val trim = state.effectiveTrimRange
        val voicePct = if (state.mixSettings.voiceMuted) 0 else (state.mixSettings.voiceVolume * 100f).roundToInt()
        val scorePct = state.backgroundTrack?.let {
            if (state.mixSettings.scoreMuted) 0 else (state.mixSettings.scoreVolume * 100f).roundToInt()
        }
        ExportShortDialog(
            defaultTitle = defaultExportTitle,
            clipDurationMs = (trim.last - trim.first).coerceAtLeast(500L),
            voicePercent = voicePct,
            scorePercent = scorePct,
            exportState = state.exportState,
            onStartExport = onStartExport,
            onCancelExport = onCancelExport,
            onDismiss = onDismissExportDialog,
            onPlayVideo = onPlayExportedVideo,
            onShareVideo = onShareExportedVideo,
        )
    }
}

@Composable
private fun StudioTopBar(
    title: String,
    canExport: Boolean,
    onBack: () -> Unit,
    onExportClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("studio_back_button"),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.cd_back_home),
                tint = MaterialTheme.colorScheme.onBackground,
            )
        }

        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Button(
            onClick = onExportClick,
            enabled = canExport,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = StudioCrimson,
                contentColor = Color.White,
                disabledContainerColor = StudioSurfaceHigh,
                disabledContentColor = StudioInkMuted,
            ),
            modifier = Modifier
                .height(42.dp)
                .testTag("studio_export_button"),
        ) {
            Icon(
                imageVector = Icons.Filled.MovieCreation,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.action_export),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun StudioTabContent(
    state: StudioUiState,
    onRequestRecordStart: () -> Unit,
    onPauseRecord: () -> Unit,
    onResumeRecord: () -> Unit,
    onStopRecord: () -> Unit,
    onRetake: () -> Unit,
    onTogglePreview: () -> Unit,
    onSeekPreview: (Long) -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onToggleMaxDuration: () -> Unit,
    onToggleMonitorScore: () -> Unit,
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
) {
    when (state.activeTab) {
        StudioTab.RECORD -> RecordPanel(
            state = state,
            onRequestRecordStart = onRequestRecordStart,
            onPauseRecord = onPauseRecord,
            onResumeRecord = onResumeRecord,
            onStopRecord = onStopRecord,
            onRetake = onRetake,
            onTogglePreview = onTogglePreview,
            onPrevPage = onPrevPage,
            onNextPage = onNextPage,
            onToggleMaxDuration = onToggleMaxDuration,
            onToggleMonitorScore = onToggleMonitorScore,
        )

        StudioTab.EDIT -> EditPanel(
            state = state,
            onTogglePreview = onTogglePreview,
            onSeekPreview = onSeekPreview,
            onTrimStartChange = onTrimStartChange,
            onTrimEndChange = onTrimEndChange,
            onNudgeCue = onNudgeCue,
            onDeleteCue = onDeleteCue,
            onAddCueAtPlayhead = onAddCueAtPlayhead,
            onBackdropChange = onBackdropChange,
            onScaleModeChange = onScaleModeChange,
            onZoomChange = onZoomChange,
            onResetFraming = onResetFraming,
            onTransitionChange = onTransitionChange,
            onToggleCaption = onToggleCaption,
            onCaptionTextChange = onCaptionTextChange,
        )

        StudioTab.MIXER -> AudioMixerPanel(
            state = state,
            onPickMusicFile = onPickMusicFile,
            onRemoveMusicFile = onRemoveMusicFile,
            onVoiceVolumeChange = onVoiceVolumeChange,
            onToggleVoiceMute = onToggleVoiceMute,
            onScoreVolumeChange = onScoreVolumeChange,
            onToggleScoreMute = onToggleScoreMute,
            onTrackOffsetChange = onTrackOffsetChange,
            onToggleTrackLoop = onToggleTrackLoop,
            onToggleTrackFadeOut = onToggleTrackFadeOut,
            onToggleAutoDucking = onToggleAutoDucking,
            onTogglePreview = onTogglePreview,
        )
    }
}
