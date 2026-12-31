package com.achooluv.nikonlink.editor

import kotlin.math.abs
import kotlin.math.roundToInt

enum class HueBand(val label: String, val degrees: Int) {
    RED("红", 0), ORANGE("橙", 30), YELLOW("黄", 60), GREEN("绿", 120),
    CYAN("青", 180), BLUE("蓝", 240), PURPLE("紫", 275), MAGENTA("洋红", 315),
}

data class HslDelta(val hue: Float = 0f, val saturation: Float = 0f, val light: Float = 0f)

val neutralCurve = listOf(0f, .25f, .5f, .75f, 1f)

data class ColorGrading(
    val bands: Map<HueBand, HslDelta> = emptyMap(),
    val curves: List<List<Float>> = List(4) { neutralCurve },
) {
    val isIdentity get() = bands.values.all { it == HslDelta() } && curves.all { it == neutralCurve }
}

/** Precompute hue weights and RGB curves once per render, never allocate per pixel. */
internal class ColorTransform(grading: ColorGrading) {
    private val shifts = Array(360) { degree ->
        var h = 0f
        var s = 0f
        var l = 0f
        for ((band, value) in grading.bands) {
            val distance = abs(band.degrees - degree)
            val weight = (1f - minOf(distance, 360 - distance) / 42f).coerceAtLeast(0f)
            h += weight * value.hue * .45f
            s += weight * value.saturation * .01f
            l += weight * value.light * .005f
        }
        HslDelta(h, s, l)
    }
    private val adjustHsl = grading.bands.isNotEmpty()
    private fun sample(points: List<Float>, x: Float): Float {
        val i = (x * 4).toInt().coerceIn(0, 3)
        return points[i] + (points[i + 1] - points[i]) * (x * 4 - i)
    }
    private val channels = Array(3) { channel -> IntArray(256) { i ->
        val y = sample(grading.curves[0], i / 255f)
        (sample(grading.curves[channel + 1], y) * 255f).roundToInt().coerceIn(0, 255)
    } }
    private fun pack(r: Int, g: Int, b: Int) = (channels[0][r] shl 16) or (channels[1][g] shl 8) or channels[2][b]
    private fun component(n: Float, hue: Float, l: Float, a: Float): Int {
        val k = (n + hue / 30f) % 12f
        val result = l - a * minOf(k - 3f, 9f - k, 1f).coerceAtLeast(-1f)
        return (255 * result).roundToInt().coerceIn(0, 255)
    }
    fun rgb(r: Int, g: Int, b: Int): Int {
        if (!adjustHsl) return pack(r, g, b)
        val high = maxOf(r, g, b)
        val low = minOf(r, g, b)
        val delta = (high - low).toFloat()
        if (delta == 0f) return pack(r, g, b)
        val hue = (360f + 60f * when (high) {
            r -> (g - b) / delta
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }) % 360f
        val shift = shifts[hue.toInt()]
        val l = (high + low) / 510f
        val saturation = delta / 255f / (1f - abs(2f * l - 1f))
        val nextL = (l + shift.light * saturation).coerceIn(0f, 1f)
        val nextH = (360f + hue + shift.hue) % 360f
        val a = (saturation * (1f + shift.saturation)).coerceIn(0f, 1f) * minOf(nextL, 1f - nextL)
        return pack(component(0f, nextH, nextL, a), component(8f, nextH, nextL, a), component(4f, nextH, nextL, a))
    }
}
