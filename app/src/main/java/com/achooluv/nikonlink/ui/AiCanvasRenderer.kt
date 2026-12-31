package com.achooluv.nikonlink.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import com.achooluv.nikonlink.editor.EditorState
import com.achooluv.nikonlink.editor.PhotoEngine
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import com.achooluv.nikonlink.editor.AiMask
import com.achooluv.nikonlink.editor.AiMaskShape
import com.achooluv.nikonlink.editor.MaskPurpose
import com.achooluv.nikonlink.editor.NormalizedMaskPoint
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class AiLayerRole {
    CANVAS,
    ATTACHMENT,
    GENERATED,
    COPY,
}

data class AiCanvasLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val bitmap: Bitmap,
    val role: AiLayerRole,
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val mask: AiMask? = null,
    val sourceOriginal: Boolean = role == AiLayerRole.CANVAS,
    val scale: Float = 1f,
    val angle: Float = 0f,
    val dx: Float = 0f,
    val dy: Float = 0f,
)

/** Composites AI layers with editable, softened masks for preview and export. */
object AiCanvasRenderer {
    // Owned by one serial preview renderer. Never recycle a bitmap handed to Compose.
    class Buffers {
        private var scratch: Bitmap? = null
        private var cachedMask: AiMask? = null
        private var adjustedSource: Bitmap? = null
        private var adjustedState: EditorState? = null
        private var adjustedImage: Bitmap? = null

        // Geometry and pen strokes only invalidate the alpha, not the expensive color pass.
        fun adjusted(source: Bitmap, state: EditorState): Bitmap {
            if (source === adjustedSource && state == adjustedState) return checkNotNull(adjustedImage)
            val result = PhotoEngine.render(source, state)
            adjustedSource = source
            adjustedState = state
            adjustedImage = result
            return result
        }

        fun mask(w: Int, h: Int, mask: AiMask): Bitmap {
            val old = scratch
            val bitmap = if (old != null && old.width == w && old.height == h) old else {
                old?.recycle()
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { scratch = it }
            }
            if (bitmap !== old || cachedMask?.sameCoverage(mask) != true) {
                rasterize(bitmap, mask)
                cachedMask = mask
            }
            return bitmap
        }
    }

    fun composite(
        layers: List<AiCanvasLayer>, maxSide: Int = 1440,
        buffers: Buffers = Buffers(), overlayId: String? = null, alphaOnly: Boolean = false,
    ): Bitmap? {
        val visible = layers.filter { it.visible && it.opacity > 0f }
        if (visible.isEmpty()) return null
        val anchor = (layers.firstOrNull { it.role == AiLayerRole.CANVAS }
            ?: layers.firstOrNull { it.role == AiLayerRole.ATTACHMENT } ?: layers.first()).bitmap
        if (layers.size == 1 && layers.first().role == AiLayerRole.CANVAS && overlayId == null &&
            max(anchor.width, anchor.height) <= maxSide && layers.first().let {
                it.mask == null && it.opacity == 1f && it.angle == 0f && it.scale == 1f && it.dx == 0f && it.dy == 0f
            }) return anchor
        val scale = min(1f, maxSide.toFloat() / max(anchor.width, anchor.height))
        val width = (anchor.width * scale).roundToInt().coerceAtLeast(1)
        val height = (anchor.height * scale).roundToInt().coerceAtLeast(1)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val overlay = layers.firstOrNull { it.id == overlayId }?.mask
        if (alphaOnly && overlay != null) {
            canvas.drawColor(Color.BLACK)
            canvas.drawBitmap(buffers.mask(width, height, overlay), 0f, 0f, null)
            return output
        }
        val clip = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        for (layer in visible) {
            val dst = fitCenterRect(layer.bitmap.width, layer.bitmap.height, width, height)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (255 * layer.opacity).roundToInt() }
            val mask = layer.mask?.takeUnless { !it.enabled || it.emptyBrush || it.density <= 0f || it.purpose == MaskPurpose.INPAINT }
            fun draw(image: Bitmap = layer.bitmap) {
                canvas.save()
                canvas.translate(layer.dx * width, layer.dy * height)
                canvas.rotate(layer.angle, width / 2f, height / 2f)
                canvas.scale(layer.scale, layer.scale, width / 2f, height / 2f)
                canvas.drawBitmap(image, null, dst, paint)
                canvas.restore()
            }
            val local = mask?.takeIf { it.purpose == MaskPurpose.LOCAL }?.adjustments
            if (mask == null || local?.isIdentity() == true) {
                draw()
                continue
            }
            val alpha = buffers.mask(width, height, mask)
            if (local != null) {
                // Apply opacity to the finished layer once. SRC_ATOP preserves source transparency.
                canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { this.alpha = paint.alpha })
                paint.alpha = 255
                draw()
            }
            val blend = if (local != null) Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) } else null
            canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), blend)
            draw(if (local != null) buffers.adjusted(layer.bitmap, local) else layer.bitmap)
            canvas.drawBitmap(alpha, 0f, 0f, clip)
            canvas.restore()
            if (local != null) canvas.restore()
        }
        if (overlay != null && !overlay.emptyBrush) {
            val alpha = buffers.mask(width, height, overlay)
            canvas.drawBitmap(alpha, 0f, 0f, Paint().apply {
                colorFilter = android.graphics.PorterDuffColorFilter(0x77ff3854, PorterDuff.Mode.SRC_IN)
            })
        }
        return output
    }

    /** Destination rectangle that contains the whole layer without cropping or distortion. */
    private fun fitCenterRect(sourceWidth: Int, sourceHeight: Int, targetWidth: Int, targetHeight: Int): RectF {
        val safeSourceWidth = sourceWidth.coerceAtLeast(1).toFloat()
        val safeSourceHeight = sourceHeight.coerceAtLeast(1).toFloat()
        val scale = min(
            targetWidth.coerceAtLeast(1) / safeSourceWidth,
            targetHeight.coerceAtLeast(1) / safeSourceHeight,
        )
        val drawnWidth = safeSourceWidth * scale
        val drawnHeight = safeSourceHeight * scale
        val left = (targetWidth - drawnWidth) / 2f
        val top = (targetHeight - drawnHeight) / 2f
        return RectF(left, top, left + drawnWidth, top + drawnHeight)
    }

    /** White alpha means selected. Image-edit APIs use the opposite convention. */
    fun rasterize(target: Bitmap, mask: AiMask, transparentSelection: Boolean = false) {
        target.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(target)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val radius = mask.feather * 0.105f * min(target.width, target.height)
        if (radius > .8f) paint.maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
        drawMaskShape(canvas, mask, paint, target.width, target.height)
        if (mask.inverted != transparentSelection) canvas.drawColor(Color.WHITE, PorterDuff.Mode.SRC_OUT)
        if (mask.density < 1f && mask.purpose != MaskPurpose.INPAINT) {
            // Lower density restores hidden pixels on a reveal mask and fades a local adjustment.
            val opacity = (mask.density.coerceIn(0f, 1f) * 255).roundToInt()
            if (mask.purpose == MaskPurpose.REVEAL) {
                canvas.drawColor(Color.argb(255 - opacity, 255, 255, 255), PorterDuff.Mode.DST_OVER)
            } else {
                canvas.drawColor(Color.argb(opacity, 255, 255, 255), PorterDuff.Mode.DST_IN)
            }
        }
    }

    private fun drawMaskShape(canvas: Canvas, mask: AiMask, paint: Paint, width: Int, height: Int) {
        val bounds = mask.bounds()
        val rect = RectF(
            bounds.left * width,
            bounds.top * height,
            bounds.right * width,
            bounds.bottom * height,
        )
        if (rect.width() < 1f || rect.height() < 1f) return
        when (mask.shape) {
            AiMaskShape.ELLIPSE -> canvas.drawOval(rect, paint)
            AiMaskShape.RECTANGLE -> {
                val radius = min(rect.width(), rect.height()) * 0.07f
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
            AiMaskShape.LINEAR -> {
                paint.shader = LinearGradient(
                    rect.left,
                    rect.centerY(),
                    rect.right,
                    rect.centerY(),
                    intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                    floatArrayOf(0f, 0.32f, 0.68f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(rect, paint)
                paint.shader = null
            }
            AiMaskShape.BRUSH -> {
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                for (stroke in mask.strokes) {
                    paint.strokeWidth = max(1f, stroke.width * min(width, height))
                    val blur = (1f - stroke.hardness + mask.feather) * paint.strokeWidth * .45f
                    paint.maskFilter = if (blur > .8f) BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) else null
                    paint.xfermode = if (stroke.erase) PorterDuffXfermode(PorterDuff.Mode.DST_OUT) else null
                    canvas.drawPath(brushPath(stroke.points, mask.smooth, width.toFloat(), height.toFloat()), paint)
                }
            }
        }
    }

    private fun brushPath(points: List<NormalizedMaskPoint>, smooth: Float, width: Float, height: Float): Path {
        val path = Path()
        if (points.isEmpty()) return path
        val first = points.first()
        path.moveTo(first.x * width, first.y * height)
        if (points.size == 1) {
            path.lineTo(first.x * width + 0.1f, first.y * height)
            return path
        }
        for (index in 1 until points.size) {
            val previous = points[index - 1]
            val current = points[index]
            val x = current.x * width
            val y = current.y * height
            if (smooth > 0.08f) {
                val midX = (previous.x + current.x) * 0.5f * width
                val midY = (previous.y + current.y) * 0.5f * height
                path.quadTo(midX + (previous.x * width - midX) * smooth, midY + (previous.y * height - midY) * smooth, midX, midY)
                if (index == points.lastIndex) path.lineTo(x, y)
            } else {
                path.lineTo(x, y)
            }
        }
        return path
    }
}
