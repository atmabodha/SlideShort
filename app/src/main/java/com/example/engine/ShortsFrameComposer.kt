package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.model.BackdropStyle
import com.example.model.PageTransition
import com.example.model.ScaleMode
import com.example.model.VideoEditSettings
import kotlin.math.max
import kotlin.math.min

/**
 * Shared 9:16 frame composer used identically by the live studio preview and the H.264 MP4 exporter.
 * Renders ONLY the clean visual content (image or PDF page + chosen backdrop + optional caption),
 * ensuring on-screen navigation buttons and recording controls are never recorded into the video.
 */
object ShortsFrameComposer {

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(115, 0, 0, 0)
    }

    fun drawFrame(
        canvas: Canvas,
        width: Int,
        height: Int,
        currentBitmap: Bitmap,
        previousBitmap: Bitmap? = null,
        transitionProgress: Float = 1f,
        settings: VideoEditSettings,
    ) {
        val w = width.toFloat()
        val h = height.toFloat()

        // 1. Draw chosen 9:16 studio backdrop
        drawBackdrop(canvas, w, h, currentBitmap, settings.backdropStyle)

        // 2. Draw content layer(s) with optional transition
        val clampedProgress = transitionProgress.coerceIn(0f, 1f)
        if (previousBitmap != null && clampedProgress < 0.999f && settings.transition != PageTransition.CUT) {
            when (settings.transition) {
                PageTransition.CROSSFADE -> {
                    drawMediaBitmap(
                        canvas = canvas,
                        canvasW = w,
                        canvasH = h,
                        bitmap = previousBitmap,
                        settings = settings,
                        alpha = ((1f - clampedProgress) * 255f).toInt().coerceIn(0, 255),
                        offsetX = 0f,
                    )
                    drawMediaBitmap(
                        canvas = canvas,
                        canvasW = w,
                        canvasH = h,
                        bitmap = currentBitmap,
                        settings = settings,
                        alpha = (clampedProgress * 255f).toInt().coerceIn(0, 255),
                        offsetX = 0f,
                    )
                }

                PageTransition.SLIDE -> {
                    val prevOffset = -w * clampedProgress
                    val currOffset = w * (1f - clampedProgress)
                    drawMediaBitmap(
                        canvas = canvas,
                        canvasW = w,
                        canvasH = h,
                        bitmap = previousBitmap,
                        settings = settings,
                        alpha = 255,
                        offsetX = prevOffset,
                    )
                    drawMediaBitmap(
                        canvas = canvas,
                        canvasW = w,
                        canvasH = h,
                        bitmap = currentBitmap,
                        settings = settings,
                        alpha = 255,
                        offsetX = currOffset,
                    )
                }

                PageTransition.CUT -> {
                    drawMediaBitmap(canvas, w, h, currentBitmap, settings, 255, 0f)
                }
            }
        } else {
            drawMediaBitmap(canvas, w, h, currentBitmap, settings, 255, 0f)
        }

        // 3. Optional user caption overlay (strictly opt-in, positioned inside YouTube Shorts safe zone)
        if (settings.showCaption && settings.captionText.isNotBlank()) {
            drawCaptionOverlay(canvas, w, h, settings.captionText.trim())
        }
    }

    private fun drawBackdrop(
        canvas: Canvas,
        w: Float,
        h: Float,
        sourceBitmap: Bitmap,
        style: BackdropStyle,
    ) {
        when (style) {
            BackdropStyle.OBSIDIAN -> {
                canvas.drawColor(Color.rgb(11, 13, 18))
            }

            BackdropStyle.WARM_PAPER -> {
                canvas.drawColor(Color.rgb(244, 239, 230))
            }

            BackdropStyle.MIDNIGHT_GRADIENT -> {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f,
                        0f,
                        w,
                        h,
                        intArrayOf(
                            Color.rgb(15, 23, 42),
                            Color.rgb(24, 18, 43),
                            Color.rgb(36, 16, 36),
                        ),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, w, h, paint)
            }

            BackdropStyle.AMBIENT_BLUR -> {
                canvas.drawColor(Color.rgb(11, 13, 18))
                // Fast, smooth ambient blur via downscale + bilinear upscale + dark vignette scrim
                val tiny = createSoftBlurThumbnail(sourceBitmap)
                val destRect = computeFillRect(tiny.width.toFloat(), tiny.height.toFloat(), w, h)
                canvas.drawBitmap(tiny, null, destRect, blurPaint)
                if (tiny != sourceBitmap) tiny.recycle()

                val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f,
                        0f,
                        0f,
                        h,
                        intArrayOf(
                            Color.argb(145, 10, 12, 18),
                            Color.argb(95, 10, 12, 18),
                            Color.argb(165, 10, 12, 18),
                        ),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, w, h, scrimPaint)
            }
        }
    }

    private fun drawMediaBitmap(
        canvas: Canvas,
        canvasW: Float,
        canvasH: Float,
        bitmap: Bitmap,
        settings: VideoEditSettings,
        alpha: Int,
        offsetX: Float,
    ) {
        val bw = bitmap.width.toFloat().coerceAtLeast(1f)
        val bh = bitmap.height.toFloat().coerceAtLeast(1f)

        val baseScale = when (settings.scaleMode) {
            ScaleMode.FIT -> {
                val margin = if (settings.backdropStyle == BackdropStyle.OBSIDIAN) 0.96f else 0.92f
                min((canvasW * margin) / bw, (canvasH * margin) / bh)
            }

            ScaleMode.FILL -> max(canvasW / bw, canvasH / bh)
        }

        val scale = baseScale * settings.zoom.coerceIn(1.0f, 2.5f)
        val drawW = bw * scale
        val drawH = bh * scale

        val maxPanX = ((drawW - canvasW).coerceAtLeast(0f) / 2f) + canvasW * 0.15f
        val maxPanY = ((drawH - canvasH).coerceAtLeast(0f) / 2f) + canvasH * 0.15f

        val centerX = (canvasW / 2f) + (settings.panX.coerceIn(-1f, 1f) * maxPanX) + offsetX
        val centerY = (canvasH / 2f) + (settings.panY.coerceIn(-1f, 1f) * maxPanY)

        val dest = RectF(
            centerX - drawW / 2f,
            centerY - drawH / 2f,
            centerX + drawW / 2f,
            centerY + drawH / 2f,
        )

        if (settings.scaleMode == ScaleMode.FIT && alpha > 200) {
            val shadowRect = RectF(dest).apply { offset(0f, canvasH * 0.008f) }
            val corner = canvasW * 0.018f
            canvas.drawRoundRect(shadowRect, corner, corner, shadowPaint)
        }

        bitmapPaint.alpha = alpha
        canvas.drawBitmap(bitmap, null, dest, bitmapPaint)
        bitmapPaint.alpha = 255
    }

    private fun drawCaptionOverlay(
        canvas: Canvas,
        w: Float,
        h: Float,
        text: String,
    ) {
        val textSizePx = w * 0.044f
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = textSizePx
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val maxWidth = w * 0.82f
        val lines = wrapText(text, textPaint, maxWidth).take(2)
        if (lines.isEmpty()) return

        val lineHeight = textSizePx * 1.3f
        val padH = w * 0.045f
        val padV = h * 0.015f
        val widest = lines.maxOf { textPaint.measureText(it) }
        val boxW = (widest + padH * 2f).coerceAtMost(w * 0.90f)
        val boxH = (lines.size * lineHeight) + padV * 2f

        // Placed in upper-safe band (below status bar, above YouTube Shorts right/bottom chrome)
        val boxTop = h * 0.085f
        val boxLeft = (w - boxW) / 2f
        val boxRect = RectF(boxLeft, boxTop, boxLeft + boxW, boxTop + boxH)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(195, 14, 17, 25)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = (w * 0.003f).coerceAtLeast(2f)
        }
        val radius = w * 0.03f
        canvas.drawRoundRect(boxRect, radius, radius, bgPaint)
        canvas.drawRoundRect(boxRect, radius, radius, borderPaint)

        val fm = textPaint.fontMetrics
        var baseline = boxTop + padV - fm.top
        for (line in lines) {
            canvas.drawText(line, w / 2f, baseline, textPaint)
            baseline += lineHeight
        }
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = candidate
            } else {
                lines.add(current)
                current = word
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        return lines
    }

    private fun computeFillRect(srcW: Float, srcH: Float, dstW: Float, dstH: Float): RectF {
        val scale = max(dstW / srcW.coerceAtLeast(1f), dstH / srcH.coerceAtLeast(1f))
        val drawW = srcW * scale
        val drawH = srcH * scale
        return RectF(
            (dstW - drawW) / 2f,
            (dstH - drawH) / 2f,
            (dstW + drawW) / 2f,
            (dstH + drawH) / 2f,
        )
    }

    private fun createSoftBlurThumbnail(source: Bitmap): Bitmap {
        // Double downscale gives a silky ambient glow without RS/native dependencies
        val step1 = Bitmap.createScaledBitmap(source, 64, 64, true)
        val step2 = Bitmap.createScaledBitmap(step1, 18, 18, true)
        if (step1 != source) step1.recycle()
        val rect = Rect(0, 0, 18, 18)
        // Slight contrast softening via 2nd pass
        val smooth = Bitmap.createBitmap(18, 18, Bitmap.Config.ARGB_8888)
        val c = Canvas(smooth)
        c.drawBitmap(step2, rect, rect, blurPaint)
        step2.recycle()
        return smooth
    }
}
