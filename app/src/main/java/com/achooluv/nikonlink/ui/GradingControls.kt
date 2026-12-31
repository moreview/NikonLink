package com.achooluv.nikonlink.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.achooluv.nikonlink.editor.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Composable
internal fun GradingControls(session: PhotoEditorSession, tool: String) {
    val grade = session.adjustmentState.grading
    var channel by remember { mutableIntStateOf(0) }
    var band by remember { mutableStateOf(HueBand.RED) }
    var field by remember { mutableIntStateOf(0) }
    var before by remember { mutableStateOf<EditorState?>(null) }
    if (tool == "HSL") {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            HueBand.entries.forEach { option ->
                val selected = option == band
                Text(option.label, color = if (selected) NikonYellow else Paper,
                    modifier = Modifier.clickable { band = option }.padding(horizontal = 13.dp, vertical = 8.dp), fontSize = 13.sp)
            }
        }
        val delta = grade.bands[band] ?: HslDelta()
        val value = listOf(delta.hue, delta.saturation, delta.light)[field]
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf("色相", "饱和度", "明度").forEachIndexed { i, label ->
                TextButton({ field = i }) { Text(label, color = if (field == i) NikonYellow else PaperDim, fontSize = 12.sp) }
            }
            Spacer(Modifier.weight(1f))
            Text(value.roundToInt().toString(), color = Paper, fontSize = 12.sp)
            TextButton({ session.updateAdjustment(session.adjustmentState.copy(grading = grade.copy(bands = grade.bands - band))) }) { Text("重置") }
        }
        Slider(value, { v ->
            if (before == null) before = session.adjustmentState
            val next = when (field) {
                0 -> delta.copy(hue = v)
                1 -> delta.copy(saturation = v)
                else -> delta.copy(light = v)
            }
            session.previewAdjustment(session.adjustmentState.copy(grading = grade.copy(bands = grade.bands + (band to next))))
        }, valueRange = -100f..100f, onValueChangeFinished = { before?.let(session::recordAdjustment); before = null })
    } else {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            listOf("RGB", "红", "绿", "蓝").forEachIndexed { i, label ->
                TextButton({ channel = i }) { Text(label, color = if (channel == i) NikonYellow else PaperDim) }
            }
            TextButton({ session.updateAdjustment(session.adjustmentState.copy(grading = grade.copy(
                curves = grade.curves.toMutableList().apply { set(channel, neutralCurve) }))) }) { Text("重置") }
        }
        Canvas(Modifier.fillMaxWidth().height(94.dp).background(Ink, RoundedCornerShape(8.dp))
            .padding(7.dp).pointerInput(channel) {
                awaitEachGesture {
                    val start = awaitFirstDown()
                    val initial = session.adjustmentState
                    val target = (4f * start.position.x / size.width).roundToInt().coerceIn(0, 4)
                    do {
                        val change = awaitPointerEvent().changes.first()
                        val y = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                        val curves = initial.grading.curves.toMutableList()
                        curves[channel] = curves[channel].toMutableList().apply { set(target, y) }
                        session.previewAdjustment(initial.copy(grading = initial.grading.copy(curves = curves)))
                        change.consume()
                    } while (change.pressed)
                    session.recordAdjustment(initial)
                }
            }) {
            val points = grade.curves[channel].mapIndexed { i, y -> Offset(i * size.width / 4f, size.height * (1f - y)) }
            for (i in 1..3) {
                drawLine(InkLine, Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height))
                drawLine(InkLine, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4))
            }
            points.zipWithNext().forEach { (a, b) -> drawLine(Paper, a, b, 2.dp.toPx()) }
            points.forEach { drawCircle(NikonYellow, 5.dp.toPx(), it) }
        }
    }
}

@Composable
internal fun Histogram(bitmap: Bitmap, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    var bins by remember { mutableStateOf(IntArray(64)) }
    LaunchedEffect(bitmap, open) {
        if (open) bins = withContext(Dispatchers.Default) {
            val values = IntArray(64)
            val row = IntArray(bitmap.width)
            val step = (maxOf(bitmap.width, bitmap.height) / 256).coerceAtLeast(1)
            for (y in 0 until bitmap.height step step) {
                bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                for (x in row.indices step step) {
                    val c = row[x]
                    if (c ushr 24 != 0) values[((c shr 16 and 255) * 54 + (c shr 8 and 255) * 183 + (c and 255) * 19) shr 10]++
                }
            }
            values
        }
    }
    Box(modifier.background(Color(0x99000000), RoundedCornerShape(9.dp)).clickable { open = !open }.padding(8.dp)) {
        if (!open) Text("直方图", color = Paper, fontSize = 11.sp)
        else Canvas(Modifier.size(132.dp, 62.dp)) {
            val peak = sqrt((bins.maxOrNull() ?: 1).coerceAtLeast(1).toFloat())
            bins.forEachIndexed { i, n ->
                val x = (i + .5f) * size.width / 64f
                drawLine(if (i == 0 || i == 63) Ember else Paper, Offset(x, size.height),
                    Offset(x, size.height * (1f - sqrt(n.toFloat()) / peak)), size.width / 64f)
            }
        }
    }
}
