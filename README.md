# SlideShort

[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Language](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

**SlideShort** is an offline Android studio app for creating **9:16 YouTube Shorts (MP4)** directly from images and multi-page PDF documents stored on your phone. Open a slide deck, document, or photo, narrate over it while flipping pages with off-camera controls, layer a background music score from your device, adjust both audio volumes independently, and render a ready-to-share vertical video.

---

## Features

- **Image & Multi-Page PDF Support**
  - Pick images using Android's zero-permission Photo Picker (`PickVisualMedia`) with automatic EXIF orientation handling.
  - Open multi-page PDFs via the Storage Access Framework (`OpenDocument`) with fast page rendering and pre-fetched neighbor caching.
- **Clean 9:16 Feed (Off-Camera PDF Controls)**
  - Dedicated **Previous Page** and **Next Page** buttons let you flip PDF slides effortlessly while recording.
  - Instead of screen recording, SlideShort logs exact millisecond page-turn cues and composites only the clean 9:16 frames during export—so buttons, timers, and studio UI never appear in the final video.
- **Call-Safe Voiceover Recording**
  - Records 44.1 kHz 16-bit PCM audio with **Start, Pause, Resume, Stop, and Retake**, live LED VU meter, and toggleable **60s / 3m** Shorts duration caps.
  - Automatically pauses and fully releases microphone hardware and audio focus whenever you pause, switch apps, or receive a phone/WhatsApp/VoIP call—and never requests or touches the camera.
- **Editing Tools**
  - Synchronized timeline scrubber with voiceover waveform and draggable **Trim In / Trim Out** handles.
  - Edit recorded PDF page-turn timing (`-0.5s` / `+0.5s` nudge, add cue at playhead, delete accidental turns) and choose transitions (**Instant Cut**, **Crossfade**, **Slide Left**).
  - Customize 9:16 framing (**Fit Full** vs **Fill 9:16**, pinch/slider zoom & pan), studio backdrops (**Ambient Blur**, **Matte Black**, **Warm Paper**, **Midnight**), and an optional top safe-zone title banner.
- **Dual-Track Audio Mixer**
  - Add any local audio file (MP3, M4A, AAC, WAV, OGG, FLAC) from your phone as a background score.
  - **Independent volume sliders and mute toggles** for Voiceover (`0%–200%` with soft-clipping limiter) and Background Score (`0%–150%`), plus music start-offset selection, looping, fade-out, optional auto-ducking, and live preview playback.
- **On-Device MP4 Export**
  - Hardware-accelerated 9:16 H.264 + AAC-LC `.mp4` encoding (`720×1280` Fast HD or `1080×1920` Full HD, 30 fps) saved directly to `Movies/SlideShort` in your device gallery for instant viewing and sharing.

---

## Permissions & Privacy

SlideShort is designed to run **100% offline** with least-privilege permissions:

| Permission | Purpose |
|---|---|
| `RECORD_AUDIO` | Requested at runtime only when tapping Record to capture voiceover audio. |

- **No `CAMERA` permission** — camera hardware is never opened or blocked.
- **No `INTERNET` permission** — your documents, recordings, and videos never leave your device.
- **No broad storage permissions** — media selection uses Android Photo Picker & SAF, and exports use `MediaStore`.

---

## Requirements & Building

- **Android Studio** (Ladybug or newer recommended)
- **JDK 11+**
- **Android SDK** (`compileSdk 36`, `minSdk 24`, `targetSdk 36`)

### Build & Run via Gradle

```bash
# Assemble debug APK
./gradlew :app:assembleDebug

# Run unit tests
./gradlew :app:testDebugUnitTest --tests com.example.SlideShortEngineTest
```

---

## Project Structure

```text
app/src/main/java/com/example/
├── MainActivity.kt                  # Edge-to-edge root, media pickers, lifecycle mic release
├── model/
│   └── StudioModels.kt              # Media sources, page cues, mix/edit settings, timeline math
├── engine/
│   ├── MediaDocumentLoader.kt       # EXIF-aware image loader & validated PdfRenderer cache
│   ├── ShortsFrameComposer.kt       # Shared 9:16 WYSIWYG canvas renderer (preview + export)
│   ├── VoiceRecorderEngine.kt       # Call-safe 44.1 kHz WAV recorder with audio focus handling
│   ├── DualTrackPreviewPlayer.kt    # Synced live voiceover + background score preview player
│   ├── AudioMixMath.kt              # PCM resampling, dual-track gain mixing, ducking & limiting
│   ├── AudioTrackDecoder.kt         # MediaExtractor/MediaCodec phone music file decoder
│   ├── EglBitmapSurfaceRenderer.kt  # EGL14/GLES2 MediaCodec input surface frame uploader
│   ├── ShortsVideoExporter.kt       # H.264 + AAC-LC 9:16 MP4 video encoder & muxer
│   └── ExportRepository.kt          # MediaStore gallery writer & exported Shorts listing
├── viewmodel/
│   └── StudioViewModel.kt           # Studio state machine & coroutine orchestration
└── ui/
    ├── HomeScreen.kt                # Source picker & Exported Shorts gallery
    ├── StudioScreen.kt              # Adaptive 9:16 workspace & studio navigation bar
    ├── StagePreviewCard.kt          # Live 9:16 canvas preview (clean feed)
    ├── RecordPanel.kt               # Off-camera PDF page deck, VU meter & transport controls
    ├── EditPanel.kt                 # Waveform timeline, trim, page cue editor & framing tools
    ├── AudioMixerPanel.kt           # Separate voiceover & background score volume controls
    └── ExportSheet.kt               # MP4 export configuration, progress & share dialog
```

---

## License

This project is licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see the [LICENSE](LICENSE) file for details.
