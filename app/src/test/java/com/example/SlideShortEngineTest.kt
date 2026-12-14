package com.example

import com.example.engine.AudioMixMath
import com.example.engine.ExportRepository
import com.example.engine.MediaDocumentLoader
import com.example.model.AudioMixSettings
import com.example.model.PageCue
import com.example.model.PageTransition
import com.example.model.TimelineMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.abs

class SlideShortEngineTest {

    @Test
    fun resolvePageAt_tracksPdfPageTurnsAndTransitions() {
        val cues = listOf(
            PageCue(id = "c1", timestampMs = 0L, pageIndex = 0),
            PageCue(id = "c2", timestampMs = 4_000L, pageIndex = 1),
            PageCue(id = "c3", timestampMs = 9_500L, pageIndex = 2),
        )

        val beforeTurn = TimelineMath.resolvePageAt(cues, 2_500L, PageTransition.CROSSFADE)
        assertEquals(0, beforeTurn.currentPage)
        assertNull(beforeTurn.previousPage)

        val midTurn = TimelineMath.resolvePageAt(cues, 4_130L, PageTransition.CROSSFADE)
        assertEquals(1, midTurn.currentPage)
        assertEquals(0, midTurn.previousPage)
        assertTrue(midTurn.transitionProgress in 0.1f..0.9f)

        val afterTurn = TimelineMath.resolvePageAt(cues, 10_200L, PageTransition.CROSSFADE)
        assertEquals(2, afterTurn.currentPage)
        assertEquals(1f, afterTurn.transitionProgress, 0.001f)
    }

    @Test
    fun mixTracks_adjustsVoiceAndBackgroundScoreSeparately() {
        val voice = ShortArray(400) { 10_000 }
        val score = ShortArray(400) { 10_000 }

        val voiceOnly = AudioMixMath.mixTracks(
            voicePcm = voice,
            scorePcm = score,
            outputSampleCount = 400,
            mix = AudioMixSettings(voiceVolume = 1.0f, scoreVolume = 0.5f, scoreMuted = true),
            loopScore = true,
            fadeOutScore = false,
        )
        assertTrue(abs(voiceOnly[100] - 10_000) < 25)

        val scoreOnly = AudioMixMath.mixTracks(
            voicePcm = voice,
            scorePcm = score,
            outputSampleCount = 400,
            mix = AudioMixSettings(voiceVolume = 1.0f, voiceMuted = true, scoreVolume = 0.3f),
            loopScore = true,
            fadeOutScore = false,
        )
        assertTrue(abs(scoreOnly[100] - 3_000) < 25)

        val combined = AudioMixMath.mixTracks(
            voicePcm = voice,
            scorePcm = score,
            outputSampleCount = 400,
            mix = AudioMixSettings(voiceVolume = 1.5f, scoreVolume = 0.2f),
            loopScore = true,
            fadeOutScore = false,
        )
        assertTrue(abs(combined[100] - 17_000) < 50)
    }

    @Test
    fun mixTracks_loopsShortScoreTrackAndResamplesStereo() {
        val stereo = ShortArray(200) { idx -> if (idx % 2 == 0) 8_000 else 4_000 }
        val resampled = AudioMixMath.resampleToMono(
            interleavedPcm = stereo,
            sourceSampleRate = 22_050,
            sourceChannels = 2,
            targetSampleRate = 44_100,
        )
        assertEquals(200, resampled.size)
        assertTrue(abs(resampled[10] - 6_000) < 20)

        val shortScore = ShortArray(50) { 6_000 }
        val looped = AudioMixMath.mixTracks(
            voicePcm = null,
            scorePcm = shortScore,
            outputSampleCount = 200,
            mix = AudioMixSettings(scoreVolume = 1.0f),
            loopScore = true,
            fadeOutScore = false,
        )
        assertTrue(abs(looped[175] - 6_000) < 20)
    }

    @Test
    fun exportFilenameSanitization_blocksTraversalAndDotSegments() {
        val traversal = ExportRepository.sanitizeExportFilename("../../etc/passwd")
        assertFalse(traversal.contains(".."))
        assertFalse(traversal.contains("/"))
        assertTrue(traversal.endsWith(".mp4"))

        val dotOnly = ExportRepository.sanitizeExportFilename("....")
        assertTrue(dotOnly.startsWith("SlideShort_"))
        assertTrue(dotOnly.endsWith(".mp4"))

        val normal = ExportRepository.sanitizeExportFilename("My Lecture Notes!")
        assertEquals("My_Lecture_Notes.mp4", normal)
    }

    @Test(expected = IllegalArgumentException::class)
    fun resolveConfinedFile_rejectsPathEscape() {
        val tempDir = Files.createTempDirectory("slideshort_test_").toFile()
        try {
            ExportRepository.resolveConfinedFile(tempDir, "../escape.mp4")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun pdfHeaderValidation_acceptsPdfAndRejectsSpoofedFiles() {
        val valid = "%PDF-1.7\n".toByteArray(Charsets.US_ASCII)
        val html = "<html><body>not a pdf</body></html>".toByteArray(Charsets.US_ASCII)
        val shortBytes = "%PD".toByteArray(Charsets.US_ASCII)

        assertTrue(MediaDocumentLoader.hasValidPdfHeader(valid, valid.size))
        assertFalse(MediaDocumentLoader.hasValidPdfHeader(html, html.size))
        assertFalse(MediaDocumentLoader.hasValidPdfHeader(shortBytes, shortBytes.size))
    }

    @Test
    fun purgeTemporaryCacheFiles_removesOnlySlideShortTempFiles() {
        val tempDir = Files.createTempDirectory("slideshort_cache_").toFile()
        try {
            val tempPdf = File(tempDir, "slideshort_active_123.pdf").apply { writeText("pdf") }
            val tempWav = File(tempDir, "voiceover_456.wav").apply { writeText("wav") }
            val tempMp4 = File(tempDir, "export_789.mp4").apply { writeText("mp4") }
            val unrelated = File(tempDir, "other_file.txt").apply { writeText("keep") }

            MediaDocumentLoader.purgeTemporaryCacheFiles(tempDir)

            assertFalse(tempPdf.exists())
            assertFalse(tempWav.exists())
            assertFalse(tempMp4.exists())
            assertTrue(unrelated.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
