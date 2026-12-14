package com.example

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.HomeScreen
import com.example.ui.StudioScreen
import com.example.ui.theme.SlideShortTheme
import com.example.viewmodel.StudioViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            SlideShortTheme {
                SlideShortApp()
            }
        }
    }
}

@Composable
fun SlideShortApp(
    viewModel: StudioViewModel = viewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showMicRationale by remember { mutableStateOf(false) }

    // Zero-permission Android Photo Picker for images (Google Play Policy compliant)
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.openImage(uri)
        }
    }

    // Zero-permission Storage Access Framework picker for PDFs
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.openPdf(uri)
        }
    }

    // Zero-permission Storage Access Framework picker for local phone music files
    val musicPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.selectBackgroundTrack(uri)
        }
    }

    // Runtime Microphone permission request for voiceover recording
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted: Boolean ->
        if (granted) {
            showMicRationale = false
            viewModel.startRecording()
        } else {
            showMicRationale = true
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                viewModel.onAppBackgrounded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    fun launchVideoViewer(uri: Uri) {
        if (uri.scheme != "content") return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "Watch Short")) }
    }

    fun launchVideoShare(uri: Uri, title: String) {
        if (uri.scheme != "content") return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title.take(60))
            clipData = ClipData.newRawUri(title.take(60), uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "Share YouTube Short")) }
    }

    fun requestRecordWithPermissionCheck() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            viewModel.startRecording()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (uiState.mediaSource == null) {
            HomeScreen(
                recentExports = uiState.recentExports,
                isLoadingMedia = uiState.isLoadingMedia,
                onPickPdf = { pdfPickerLauncher.launch(arrayOf("application/pdf")) },
                onPickImage = {
                    imagePickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onPlayExport = { item -> launchVideoViewer(item.uri) },
                onShareExport = { item -> launchVideoShare(item.uri, item.displayName) },
            )
        } else {
            StudioScreen(
                state = uiState,
                defaultExportTitle = viewModel.defaultExportTitle(
                    uiState.mediaSource?.displayName ?: "SlideShort",
                ),
                showMicRationale = showMicRationale,
                onDismissMicRationale = { showMicRationale = false },
                onGrantMicPermission = {
                    showMicRationale = false
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onBackToHome = viewModel::closeProject,
                onSelectTab = viewModel::selectTab,
                onRequestRecordStart = ::requestRecordWithPermissionCheck,
                onPauseRecord = viewModel::pauseRecording,
                onResumeRecord = viewModel::resumeRecording,
                onStopRecord = viewModel::finishRecording,
                onRetake = viewModel::retakeRecording,
                onTogglePreview = viewModel::togglePreviewPlayback,
                onSeekPreview = viewModel::seekPreview,
                onPrevPage = viewModel::goToPreviousPage,
                onNextPage = viewModel::goToNextPage,
                onToggleMaxDuration = viewModel::toggleMaxDuration,
                onToggleMonitorScore = viewModel::toggleMonitorScoreWhileRecording,
                onTrimStartChange = viewModel::updateTrimStart,
                onTrimEndChange = viewModel::updateTrimEnd,
                onNudgeCue = viewModel::nudgePageCue,
                onDeleteCue = viewModel::deletePageCue,
                onAddCueAtPlayhead = viewModel::addPageCueAtPlayhead,
                onBackdropChange = viewModel::updateBackdrop,
                onScaleModeChange = viewModel::updateScaleMode,
                onZoomChange = viewModel::updateZoom,
                onPanDelta = viewModel::updatePan,
                onResetFraming = viewModel::resetFraming,
                onTransitionChange = viewModel::updateTransition,
                onToggleCaption = viewModel::toggleCaption,
                onCaptionTextChange = viewModel::updateCaptionText,
                onPickMusicFile = { musicPickerLauncher.launch(arrayOf("audio/*")) },
                onRemoveMusicFile = viewModel::removeBackgroundTrack,
                onVoiceVolumeChange = viewModel::updateVoiceVolume,
                onToggleVoiceMute = viewModel::toggleVoiceMute,
                onScoreVolumeChange = viewModel::updateScoreVolume,
                onToggleScoreMute = viewModel::toggleScoreMute,
                onTrackOffsetChange = viewModel::updateTrackStartOffset,
                onToggleTrackLoop = viewModel::toggleTrackLoop,
                onToggleTrackFadeOut = viewModel::toggleTrackFadeOut,
                onToggleAutoDucking = viewModel::toggleAutoDucking,
                onOpenExportDialog = viewModel::openExportDialog,
                onStartExport = viewModel::startExport,
                onCancelExport = viewModel::cancelExport,
                onDismissExportDialog = viewModel::dismissExportDialog,
                onPlayExportedVideo = ::launchVideoViewer,
                onShareExportedVideo = ::launchVideoShare,
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 72.dp, start = 16.dp, end = 16.dp),
        )
    }
}
