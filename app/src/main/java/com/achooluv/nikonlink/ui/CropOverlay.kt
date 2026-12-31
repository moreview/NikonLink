package com.achooluv.nikonlink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.achooluv.nikonlink.editor.NormalizedBounds
import kotlin.math.abs
import kotlin.math.min

@Composable
internal fun CropOverlay(session: PhotoEditorSession, width: Int, height: Int) {
    fun bounds(): NormalizedBounds {
        val crop = session.state.crop
        val rect = crop.rectangle(width, height)
        return crop.frame ?: NormalizedBounds(rect.left.toFloat() / width, rect.top.toFloat() / height,
            rect.right.toFloat() / width, rect.bottom.toFloat() / height)
    }
    val frame = bounds()
    Canvas(Modifier.fillMaxSize().pointerInput(width, height) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val before = session.state
            val initial = bounds()
            val w = size.width.toFloat()
            val h = size.height.toFloat()
            val x = down.position.x / w
            val y = down.position.y / h
            val left = x < (initial.left + initial.right) / 2
            val top = y < (initial.top + initial.bottom) / 2
            val corner = abs(x - (if (left) initial.left else initial.right)) * w < 30.dp.toPx() &&
                abs(y - (if (top) initial.top else initial.bottom)) * h < 30.dp.toPx()
            val anchorX = if (left) initial.right else initial.left
            val anchorY = if (top) initial.bottom else initial.top
            var multi = false
            var box = initial
            do {
                val event = awaitPointerEvent()
                val change = event.changes.first()
                if (event.changes.none { it.pressed }) break
                if (event.changes.size > 1) multi = true
                if (multi || !corner) {
                    val factor = (1f / event.calculateZoom()).coerceIn(min(1f, .05f / min(box.width, box.height)),
                        maxOf(1f, min(1f / box.width, 1f / box.height)))
                    val nw = (box.width * factor).coerceAtMost(1f)
                    val nh = (box.height * factor).coerceAtMost(1f)
                    val delta = event.calculatePan()
                    val l = (box.left + delta.x / w + (box.width - nw) / 2f).coerceIn(0f, 1f - nw)
                    val t = (box.top + delta.y / h + (box.height - nh) / 2f).coerceIn(0f, 1f - nh)
                    box = NormalizedBounds(l, t, l + nw, t + nh)
                } else {
                    val maxW = if (left) anchorX else 1f - anchorX
                    val maxH = if (top) anchorY else 1f - anchorY
                    var nw = ((anchorX - change.position.x / w) * (if (left) 1 else -1)).coerceIn(min(.05f, maxW), maxW)
                    var nh = ((anchorY - change.position.y / h) * (if (top) 1 else -1)).coerceIn(min(.05f, maxH), maxH)
                    before.crop.aspect.ratio?.let { ratio ->
                        val r = ratio * height / width
                        nw = min(min(maxW, maxH * r), (nw + nh * r) / 2f)
                        nh = nw / r
                    }
                    box = NormalizedBounds(if (left) anchorX - nw else anchorX, if (top) anchorY - nh else anchorY,
                        if (left) anchorX else anchorX + nw, if (top) anchorY else anchorY + nh)
                }
                session.previewState(before.copy(crop = before.crop.copy(frame = box)))
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
            session.recordLiveUndo(before)
        }
    }) {
        val l = frame.left * size.width
        val t = frame.top * size.height
        val r = frame.right * size.width
        val b = frame.bottom * size.height
        val shade = Color.Black.copy(alpha = .62f)
        drawRect(shade, Offset.Zero, Size(size.width, t))
        drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
        drawRect(shade, Offset(0f, t), Size(l, b - t))
        drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
        drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(1.dp.toPx()))
        for (i in 1..2) {
            val x = l + (r - l) * i / 3
            val y = t + (b - t) * i / 3
            drawLine(Color.White.copy(alpha = .55f), Offset(x, t), Offset(x, b))
            drawLine(Color.White.copy(alpha = .55f), Offset(l, y), Offset(r, y))
        }
        for (x in listOf(l, r)) for (y in listOf(t, b)) {
            val start = Offset(x, y)
            drawLine(NikonYellow, start, Offset(x + (if (x == l) 1 else -1) * 15.dp.toPx(), y), 3.dp.toPx())
            drawLine(NikonYellow, start, Offset(x, y + (if (y == t) 1 else -1) * 15.dp.toPx()), 3.dp.toPx())
        }
    }
}
