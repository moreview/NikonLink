package com.achooluv.nikonlink.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import com.achooluv.nikonlink.util.BitmapDecoding
import kotlin.math.sqrt

/** Local, dependency-free photo pipeline used for both live preview and export. */
object PhotoEngine {

    suspend fun decode(context: Context, uri: Uri, maxSide: Int): Bitmap? =
        BitmapDecoding.fromUri(context, uri, maxSide)

    /**
     * Applies geometry, colour, beauty and text layers. Returns [source] itself
     * when the state is an exact no-op; otherwise returns a newly allocated bitmap.
     */
    fun render(source: Bitmap, state: EditorState, includeText: Boolean = true): Bitmap {
        var current: Bitmap = source
        var owned = false

        val geometry = applyGeometry(source, state.crop)
        if (geometry !== source) {
            current = geometry
            owned = true
        }

        if (state.cloud.isNotEmpty()) {
            val filtered = com.achooluv.nikonlink.cloud.RecipeFilter.apply(current, state.cloud)
            if (owned && filtered !== current) current.recycle()
            current = filtered
            owned = true
        }
        val tone = state.combinedTone
        if (!tone.isIdentity() || !state.beauty.isIdentity() || !state.grading.isIdentity) {
            val processed = applyToneAndBeauty(current, tone, state.beauty, state.grading)
            if (owned) current.recycle()
            current = processed
            owned = true
        }

        if (includeText && state.textLayers.isNotEmpty()) {
            val withText = current.copy(Bitmap.Config.ARGB_8888, true)
            drawTextLayers(withText, state.textLayers)
            if (owned) current.recycle()
            current = withText
            owned = true
        }

        return if (owned) current else source
    }

    fun applyToneOnly(source: Bitmap, adjustments: ToneAdjustments): Bitmap =
        applyToneAndBeauty(source, adjustments, BeautySettings())

    private fun applyGeometry(source: Bitmap, crop: CropSettings): Bitmap {
        val rotation = ((crop.rotation % 360) + 360) % 360
        var transformed: Bitmap = source
        if (rotation != 0 || crop.flipHorizontal || crop.flipVertical) {
            val matrix = Matrix()
            if (crop.flipHorizontal) matrix.postScale(-1f, 1f)
            if (crop.flipVertical) matrix.postScale(1f, -1f)
            if (rotation != 0) matrix.postRotate(rotation.toFloat())
            transformed = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        }
        if (crop.straighten != 0f) {
            val w = transformed.width
            val h = transformed.height
            val radians = Math.toRadians(kotlin.math.abs(crop.straighten.toDouble()))
            val zoom = (kotlin.math.cos(radians) + kotlin.math.sin(radians) * maxOf(w, h) / minOf(w, h)).toFloat()
            val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(result).apply {
                rotate(crop.straighten, w / 2f, h / 2f)
                scale(zoom, zoom, w / 2f, h / 2f)
                drawBitmap(transformed, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            if (transformed !== source) transformed.recycle()
            transformed = result
        }
        val rect = crop.rectangle(transformed.width, transformed.height)
        if (rect.left == 0 && rect.top == 0 && rect.width == transformed.width && rect.height == transformed.height) {
            return transformed
        }
        val cropped = Bitmap.createBitmap(transformed, rect.left, rect.top, rect.width, rect.height)
        if (transformed !== source) transformed.recycle()
        return cropped
    }

    private fun applyToneAndBeauty(
        source: Bitmap,
        tone: ToneAdjustments,
        beauty: BeautySettings,
        grading: ColorGrading = ColorGrading(),
    ): Bitmap {
        val width = source.width
        val height = source.height
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        val brightness = (tone.brightness.coerceIn(-100f, 100f) / 100f) * 0.16f
        val contrast = (tone.contrast.coerceIn(-100f, 100f) / 100f) * 0.82f
        val highlights = (tone.highlights.coerceIn(-100f, 100f) / 100f) * 0.20f
        val shadows = (tone.shadows.coerceIn(-100f, 100f) / 100f) * 0.22f
        val whites = (tone.whites.coerceIn(-100f, 100f) / 100f) * 0.16f
        val blacks = (tone.blacks.coerceIn(-100f, 100f) / 100f) * 0.16f
        val saturation = (1f + tone.saturation.coerceIn(-100f, 100f) / 100f).coerceIn(0f, 2f)
        val warmth = tone.warmth.coerceIn(-100f, 100f) / 100f
        val tint = tone.tint.coerceIn(-100f, 100f) / 100f
        val fade = tone.fade.coerceIn(0f, 100f) / 100f
        val vignette = tone.vignette.coerceIn(0f, 100f) / 100f
        val rGain = 1f + warmth * 0.13f + tint * 0.035f
        val gGain = 1f - kotlin.math.abs(tint) * 0.045f
        val bGain = 1f - warmth * 0.13f + tint * 0.045f
        val rAdd = tint * 0.035f
        val bAdd = tint * 0.025f
        val fadeLift = fade * 0.20f
        val fadeScale = 1f - fade * 0.16f
        val highPass = (tone.sharpness.coerceIn(0f, 100f) / 100f * 0.72f +
            tone.clarity.coerceIn(-100f, 100f) / 100f * 0.42f).coerceIn(-0.45f, 0.85f)
        val vignetteStrength = vignette * 0.58f

        fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun toneChannel(value: Float, lowMask: Float, highMask: Float, whiteMask: Float, blackMask: Float): Float {
            var x = value
            x += brightness
            x += shadows * lowMask
            x += highlights * highMask
            x += whites * whiteMask
            x += blacks * blackMask
            x = 0.5f + (x - 0.5f) * (1f + contrast)
            if (fade > 0f) x = fadeLift + x * fadeScale
            return x.coerceIn(0f, 1f)
        }

        val grade = if (grading.isIdentity) null else ColorTransform(grading)
        fun transformRow(y: Int, row: IntArray) {
            source.getPixels(row, 0, width, 0, y, width, 1)
            val ny = if (height <= 1) 0f else (y.toFloat() / (height - 1) * 2f - 1f)
            for (x in row.indices) {
                val c = row[x]
                val alpha = c and -0x1000000
                var r = ((c shr 16) and 0xFF) / 255f
                var g = ((c shr 8) and 0xFF) / 255f
                var b = (c and 0xFF) / 255f

                if (saturation != 1f) {
                    val lum = r * 0.2126f + g * 0.7152f + b * 0.0722f
                    r = (lum + (r - lum) * saturation).coerceIn(0f, 1f)
                    g = (lum + (g - lum) * saturation).coerceIn(0f, 1f)
                    b = (lum + (b - lum) * saturation).coerceIn(0f, 1f)
                }

                val luma = r * 0.2126f + g * 0.7152f + b * 0.0722f
                val lowMask = 1f - smoothstep(0f, 0.68f, luma)
                val highMask = smoothstep(0.32f, 1f, luma)
                val whiteMask = smoothstep(0.62f, 1f, luma)
                val blackMask = 1f - smoothstep(0f, 0.38f, luma)

                r = (toneChannel(r, lowMask, highMask, whiteMask, blackMask) * rGain + rAdd).coerceIn(0f, 1f)
                g = (toneChannel(g, lowMask, highMask, whiteMask, blackMask) * gGain).coerceIn(0f, 1f)
                b = (toneChannel(b, lowMask, highMask, whiteMask, blackMask) * bGain + bAdd).coerceIn(0f, 1f)

                if (vignetteStrength > 0f) {
                    val nx = if (width <= 1) 0f else (x.toFloat() / (width - 1) * 2f - 1f)
                    val dist = sqrt((nx * nx + ny * ny) * 0.5f).coerceIn(0f, 1f)
                    val edge = smoothstep(0.28f, 1f, dist)
                    val factor = 1f - vignetteStrength * edge
                    r *= factor
                    g *= factor
                    b *= factor
                }

                val rr = (r * 255f + 0.5f).toInt().coerceIn(0, 255)
                val gg = (g * 255f + 0.5f).toInt().coerceIn(0, 255)
                val bb = (b * 255f + 0.5f).toInt().coerceIn(0, 255)
                row[x] = alpha or (grade?.rgb(rr, gg, bb) ?: ((rr shl 16) or (gg shl 8) or bb))
            }
        }

        var prev = IntArray(width)
        var cur = IntArray(width)
        var next = IntArray(width)
        val outRow = IntArray(width)
        transformRow(0, prev)
        transformRow(0, cur)
        transformRow(if (height > 1) 1 else 0, next)

        for (y in 0 until height) {
            if (highPass > 0.005f || highPass < -0.005f) {
                for (x in 0 until width) {
                    val x0 = if (x > 0) x - 1 else 0
                    val x1 = if (x < width - 1) x + 1 else width - 1
                    var rr = 0
                    var gg = 0
                    var bb = 0
                    var count = 0
                    for (xx in x0..x1) {
                        var c = prev[xx]
                        rr += (c shr 16) and 0xFF; gg += (c shr 8) and 0xFF; bb += c and 0xFF
                        c = cur[xx]
                        rr += (c shr 16) and 0xFF; gg += (c shr 8) and 0xFF; bb += c and 0xFF
                        c = next[xx]
                        rr += (c shr 16) and 0xFF; gg += (c shr 8) and 0xFF; bb += c and 0xFF
                        count += 3
                    }
                    val c = cur[x]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val nr = (r + (r - rr.toFloat() / count) * highPass).toInt().coerceIn(0, 255)
                    val ng = (g + (g - gg.toFloat() / count) * highPass).toInt().coerceIn(0, 255)
                    val nb = (b + (b - bb.toFloat() / count) * highPass).toInt().coerceIn(0, 255)
                    outRow[x] = (c and -0x1000000) or (nr shl 16) or (ng shl 8) or nb
                }
            } else {
                System.arraycopy(cur, 0, outRow, 0, width)
            }
            out.setPixels(outRow, 0, width, 0, y, width, 1)
            if (y + 1 < height) {
                val temp = prev
                transformRow((y + 2).coerceAtMost(height - 1), temp)
                prev = cur
                cur = next
                next = temp
            }
        }

        if (beauty.isIdentity()) return out
        return applyBeauty(out, beauty)
    }

    private fun applyBeauty(source: Bitmap, beauty: BeautySettings): Bitmap {
        val width = source.width
        val height = source.height
        val smooth = beauty.smooth.coerceIn(0f, 100f) / 100f
        val whiten = beauty.whiten.coerceIn(0f, 100f) / 100f
        val rosy = beauty.rosy.coerceIn(0f, 100f) / 100f
        val glow = beauty.glow.coerceIn(0f, 100f) / 100f
        val needsBlur = smooth > 0.002f || glow > 0.002f

        var small: Bitmap? = null
        if (needsBlur) {
            val maxSide = 900
            val scale = minOf(1f, maxSide.toFloat() / maxOf(width, height).coerceAtLeast(1))
            val smallWidth = (width * scale).toInt().coerceAtLeast(1)
            val smallHeight = (height * scale).toInt().coerceAtLeast(1)
            small = if (smallWidth == width && smallHeight == height) {
                source.copy(Bitmap.Config.ARGB_8888, true)
            } else {
                Bitmap.createScaledBitmap(source, smallWidth, smallHeight, true)
            }
            val radius = (1 + smooth * 4f + glow * 2f).toInt().coerceIn(1, 8)
            boxBlurInPlace(small, radius)
            if (radius >= 4) boxBlurInPlace(small, (radius - 1).coerceAtLeast(1))
        }

        val blurSmall = small
        val smoothAlpha = (smooth * 0.72f + glow * 0.12f).coerceIn(0f, 0.86f)
        val glowLift = glow * 0.20f
        val whitenAdd = whiten * 32f
        val rosyAdd = rosy * 26f
        val row = IntArray(width)
        val blurRow = if (blurSmall != null) IntArray(blurSmall.width) else IntArray(0)
        for (y in 0 until height) {
            source.getPixels(row, 0, width, 0, y, width, 1)
            if (blurSmall != null) {
                val by = ((y.toLong() * blurSmall.height) / height).toInt().coerceIn(0, blurSmall.height - 1)
                blurSmall.getPixels(blurRow, 0, blurSmall.width, 0, by, blurSmall.width, 1)
            }
            for (x in 0 until width) {
                val c = row[x]
                val alpha = c and -0x1000000
                var r = ((c shr 16) and 0xFF).toFloat()
                var g = ((c shr 8) and 0xFF).toFloat()
                var b = (c and 0xFF).toFloat()

                if (blurSmall != null) {
                    val bx = ((x.toLong() * blurSmall.width) / width).toInt()
                        .coerceIn(0, blurSmall.width - 1)
                    val bc = blurRow[bx]
                    val br = ((bc shr 16) and 0xFF).toFloat()
                    val bg = ((bc shr 8) and 0xFF).toFloat()
                    val bb = (bc and 0xFF).toFloat()
                    r = r * (1f - smoothAlpha) + br * smoothAlpha
                    g = g * (1f - smoothAlpha) + bg * smoothAlpha
                    b = b * (1f - smoothAlpha) + bb * smoothAlpha
                    if (glowLift > 0f) {
                        r += br * glowLift
                        g += bg * glowLift
                        b += bb * glowLift
                    }
                }

                r += whitenAdd + rosyAdd * 0.68f
                g += whitenAdd * 0.58f - rosyAdd * 0.20f
                b += whitenAdd * 0.46f + rosyAdd * 0.12f
                val rr = r.toInt().coerceIn(0, 255)
                val gg = g.toInt().coerceIn(0, 255)
                val bb = b.toInt().coerceIn(0, 255)
                row[x] = alpha or (rr shl 16) or (gg shl 8) or bb
            }
            source.setPixels(row, 0, width, 0, y, width, 1)
        }
        if (blurSmall != null) blurSmall.recycle()
        return source
    }

    private fun boxBlurInPlace(bitmap: Bitmap, radius: Int) {
        val width = bitmap.width
        val height = bitmap.height
        val r = radius.coerceIn(1, 16)
        val row = IntArray(width)
        val blurred = IntArray(width)

        for (y in 0 until height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                val left = (x - r).coerceAtLeast(0)
                val right = (x + r).coerceAtMost(width - 1)
                var a = 0; var rr = 0; var gg = 0; var bb = 0
                for (xx in left..right) {
                    val c = row[xx]
                    a += (c ushr 24) and 0xFF
                    rr += (c shr 16) and 0xFF
                    gg += (c shr 8) and 0xFF
                    bb += c and 0xFF
                }
                val count = right - left + 1
                blurred[x] = ((a / count) shl 24) or ((rr / count) shl 16) or ((gg / count) shl 8) or (bb / count)
            }
            bitmap.setPixels(blurred, 0, width, 0, y, width, 1)
        }

        val column = IntArray(height)
        val blurredColumn = IntArray(height)
        for (x in 0 until width) {
            bitmap.getPixels(column, 0, 1, x, 0, 1, height)
            for (y in 0 until height) {
                val top = (y - r).coerceAtLeast(0)
                val bottom = (y + r).coerceAtMost(height - 1)
                var a = 0; var rr = 0; var gg = 0; var bb = 0
                for (yy in top..bottom) {
                    val c = column[yy]
                    a += (c ushr 24) and 0xFF
                    rr += (c shr 16) and 0xFF
                    gg += (c shr 8) and 0xFF
                    bb += c and 0xFF
                }
                val count = bottom - top + 1
                blurredColumn[y] = ((a / count) shl 24) or ((rr / count) shl 16) or ((gg / count) shl 8) or (bb / count)
            }
            bitmap.setPixels(blurredColumn, 0, 1, x, 0, 1, height)
        }
    }

    fun drawTextLayers(bitmap: Bitmap, layers: List<TextLayer>) {
        if (layers.isEmpty()) return
        val canvas = Canvas(bitmap)
        val width = bitmap.width.toFloat()
        val height = bitmap.height.toFloat()
        val minSide = minOf(width, height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
        }
        for (layer in layers) {
            val text = layer.text
            if (text.isBlank()) continue
            val family = when (layer.font) {
                TextFont.SANS -> Typeface.DEFAULT
                TextFont.SERIF -> Typeface.SERIF
                TextFont.MONO -> Typeface.MONOSPACE
            }
            paint.typeface = if (layer.bold) Typeface.create(family, Typeface.BOLD) else family
            paint.textSize = minSide * layer.size.coerceIn(0.025f, 0.32f)
            paint.color = layer.color.toInt()
            if (layer.shadow) {
                paint.setShadowLayer(paint.textSize * 0.075f, 0f, paint.textSize * 0.035f, 0xAA000000.toInt())
            } else {
                paint.clearShadowLayer()
            }
            val metrics = paint.fontMetrics
            val lineHeight = (metrics.descent - metrics.ascent) * 1.14f
            val lines = text.split('\n')
            val centerAdjust = -(metrics.ascent + metrics.descent) / 2f
            var baseline = layer.y.coerceIn(0f, 1f) * height + centerAdjust -
                (lines.size - 1) * lineHeight / 2f
            val centerX = layer.x.coerceIn(0f, 1f) * width
            canvas.save()
            canvas.rotate(layer.angle, centerX, layer.y * height)
            for (line in lines) {
                canvas.drawText(line, centerX, baseline, paint)
                baseline += lineHeight
            }
            canvas.restore()
        }
    }
}
