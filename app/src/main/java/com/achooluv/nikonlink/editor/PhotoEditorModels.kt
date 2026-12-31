package com.achooluv.nikonlink.editor

import java.util.UUID
import kotlin.math.roundToInt

enum class EditorTab(val label: String) {
    ADJUST("调整"),
    FILTER("滤镜"),
    BEAUTY("美颜"),
    CROP("构图"),
    TEXT("文字"),
    AI("AI 创作"),
}

enum class ToneGroup(val label: String) {
    LIGHT("光影"),
    COLOR("色彩"),
    DETAIL("细节"),
    EFFECT("效果"),
}

data class ToneAdjustments(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val clarity: Float = 0f,
    val sharpness: Float = 0f,
    val fade: Float = 0f,
    val vignette: Float = 0f,
) {
    operator fun plus(other: ToneAdjustments): ToneAdjustments = ToneAdjustments(
        brightness = brightness + other.brightness,
        contrast = contrast + other.contrast,
        highlights = highlights + other.highlights,
        shadows = shadows + other.shadows,
        whites = whites + other.whites,
        blacks = blacks + other.blacks,
        saturation = saturation + other.saturation,
        warmth = warmth + other.warmth,
        tint = tint + other.tint,
        clarity = clarity + other.clarity,
        sharpness = sharpness + other.sharpness,
        fade = fade + other.fade,
        vignette = vignette + other.vignette,
    )

    fun scaled(factor: Float): ToneAdjustments = ToneAdjustments(
        brightness = brightness * factor,
        contrast = contrast * factor,
        highlights = highlights * factor,
        shadows = shadows * factor,
        whites = whites * factor,
        blacks = blacks * factor,
        saturation = saturation * factor,
        warmth = warmth * factor,
        tint = tint * factor,
        clarity = clarity * factor,
        sharpness = sharpness * factor,
        fade = fade * factor,
        vignette = vignette * factor,
    )

    fun isIdentity(): Boolean =
        brightness == 0f && contrast == 0f && highlights == 0f && shadows == 0f &&
            whites == 0f && blacks == 0f && saturation == 0f && warmth == 0f && tint == 0f &&
            clarity == 0f && sharpness == 0f && fade == 0f && vignette == 0f
}

enum class ToneParam(
    val label: String,
    val group: ToneGroup,
    val min: Float,
    val max: Float,
    val getter: (ToneAdjustments) -> Float,
    val setter: (ToneAdjustments, Float) -> ToneAdjustments,
) {
    BRIGHTNESS("亮度", ToneGroup.LIGHT, -100f, 100f, { it.brightness }, { a, v -> a.copy(brightness = v) }),
    CONTRAST("对比度", ToneGroup.LIGHT, -100f, 100f, { it.contrast }, { a, v -> a.copy(contrast = v) }),
    HIGHLIGHTS("高光", ToneGroup.LIGHT, -100f, 100f, { it.highlights }, { a, v -> a.copy(highlights = v) }),
    SHADOWS("阴影", ToneGroup.LIGHT, -100f, 100f, { it.shadows }, { a, v -> a.copy(shadows = v) }),
    WHITES("白色色阶", ToneGroup.LIGHT, -100f, 100f, { it.whites }, { a, v -> a.copy(whites = v) }),
    BLACKS("黑色色阶", ToneGroup.LIGHT, -100f, 100f, { it.blacks }, { a, v -> a.copy(blacks = v) }),
    SATURATION("饱和度", ToneGroup.COLOR, -100f, 100f, { it.saturation }, { a, v -> a.copy(saturation = v) }),
    WARMTH("色温", ToneGroup.COLOR, -100f, 100f, { it.warmth }, { a, v -> a.copy(warmth = v) }),
    TINT("色调", ToneGroup.COLOR, -100f, 100f, { it.tint }, { a, v -> a.copy(tint = v) }),
    CLARITY("清晰度", ToneGroup.DETAIL, -100f, 100f, { it.clarity }, { a, v -> a.copy(clarity = v) }),
    SHARPNESS("锐化", ToneGroup.DETAIL, 0f, 100f, { it.sharpness }, { a, v -> a.copy(sharpness = v) }),
    FADE("褪色", ToneGroup.EFFECT, 0f, 100f, { it.fade }, { a, v -> a.copy(fade = v) }),
    VIGNETTE("暗角", ToneGroup.EFFECT, 0f, 100f, { it.vignette }, { a, v -> a.copy(vignette = v) }),
}

data class FilterPreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val adjustments: ToneAdjustments = ToneAdjustments(),
)

val FILTER_PRESETS = listOf(
    FilterPreset("none", "原图", "自然还原"),
    FilterPreset(
        "clear", "清透", "通透 · 轻锐",
        ToneAdjustments(contrast = 8f, shadows = 12f, saturation = 8f, clarity = 6f, sharpness = 10f, warmth = -3f, highlights = -5f),
    ),
    FilterPreset(
        "film", "胶片", "颗粒感 · 柔高光",
        ToneAdjustments(contrast = -6f, shadows = 10f, highlights = -12f, fade = 20f, saturation = -8f, warmth = 8f, tint = 3f, vignette = 10f, clarity = -4f),
    ),
    FilterPreset(
        "sun", "暖阳", "金调 · 逆光",
        ToneAdjustments(warmth = 22f, tint = 4f, brightness = 5f, saturation = 12f, highlights = -8f, vignette = 6f),
    ),
    FilterPreset(
        "cool", "冷境", "清冷 · 蓝调",
        ToneAdjustments(warmth = -18f, tint = -3f, contrast = 8f, saturation = -6f, highlights = -8f, clarity = 4f),
    ),
    FilterPreset(
        "gold", "黑金", "高反差 · 城市",
        ToneAdjustments(saturation = -25f, contrast = 22f, clarity = 12f, warmth = 12f, blacks = -15f, vignette = 20f),
    ),
    FilterPreset(
        "forest", "森系", "低饱和 · 呼吸感",
        ToneAdjustments(warmth = -5f, saturation = -12f, tint = -4f, shadows = 14f, highlights = -10f, fade = 8f),
    ),
    FilterPreset(
        "cream", "奶油", "柔光 · 低对比",
        ToneAdjustments(brightness = 8f, contrast = -10f, saturation = -6f, warmth = 12f, fade = 18f, highlights = -12f, shadows = 12f),
    ),
    FilterPreset(
        "hk", "港风", "浓郁 · 霓虹",
        ToneAdjustments(contrast = 15f, saturation = 12f, warmth = 8f, tint = -4f, shadows = 6f, fade = 8f, vignette = 16f),
    ),
    FilterPreset(
        "sakura", "樱花", "粉调 · 柔肤",
        ToneAdjustments(warmth = 10f, tint = 12f, brightness = 6f, saturation = 6f, contrast = -6f, fade = 10f),
    ),
    FilterPreset(
        "cyber", "赛博", "高饱和 · 蓝紫",
        ToneAdjustments(saturation = 22f, warmth = -10f, tint = 16f, contrast = 18f, shadows = 18f, highlights = -20f),
    ),
    FilterPreset(
        "mono", "黑白", "纯粹 · 高反差",
        ToneAdjustments(saturation = -100f, contrast = 16f, clarity = 10f, fade = 4f, vignette = 12f),
    ),
    FilterPreset(
        "silver", "银盐", "克制 · 冷灰",
        ToneAdjustments(saturation = -75f, contrast = 10f, clarity = 12f, fade = 14f, warmth = -4f, vignette = 16f),
    ),
)

fun presetById(id: String): FilterPreset = FILTER_PRESETS.firstOrNull { it.id == id } ?: FILTER_PRESETS.first()

data class BeautySettings(
    val smooth: Float = 0f,
    val whiten: Float = 0f,
    val rosy: Float = 0f,
    val glow: Float = 0f,
) {
    fun isIdentity(): Boolean = smooth == 0f && whiten == 0f && rosy == 0f && glow == 0f
}

enum class AspectPreset(val label: String, val ratio: Float?) {
    FREE("自由", null),
    SQUARE("1:1", 1f),
    PORTRAIT_3_4("3:4", 3f / 4f),
    PORTRAIT_4_5("4:5", 4f / 5f),
    LANDSCAPE_4_3("4:3", 4f / 3f),
    LANDSCAPE_3_2("3:2", 3f / 2f),
    WIDE_16_9("16:9", 16f / 9f),
    TALL_9_16("9:16", 9f / 16f),
}

data class CropSettings(
    val aspect: AspectPreset = AspectPreset.FREE,
    val rotation: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val frame: NormalizedBounds? = null,
    val straighten: Float = 0f,
) {
    fun isIdentity(): Boolean =
        aspect == AspectPreset.FREE && rotation == 0 && !flipHorizontal && !flipVertical &&
            offsetX == 0f && offsetY == 0f && frame == null && straighten == 0f

    fun rectangle(width: Int, height: Int): IntegerRect {
        val box = frame ?: return cropRectFor(width, height, aspect.ratio, offsetX, offsetY)
        val left = (box.left * width).roundToInt().coerceIn(0, width - 1)
        val top = (box.top * height).roundToInt().coerceIn(0, height - 1)
        return IntegerRect(left, top, (box.right * width).roundToInt().coerceIn(left + 1, width),
            (box.bottom * height).roundToInt().coerceIn(top + 1, height))
    }
}

enum class TextFont(val label: String) {
    SANS("黑体"),
    SERIF("宋体"),
    MONO("等宽"),
}

data class TextLayer(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "双击这里编辑",
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val size: Float = 0.09f,
    val color: Long = 0xFFFFFFFF,
    val font: TextFont = TextFont.SANS,
    val bold: Boolean = true,
    val shadow: Boolean = true,
    val angle: Float = 0f,
)

enum class AiMaskShape(val label: String) {
    ELLIPSE("椭圆"),
    RECTANGLE("矩形"),
    LINEAR("渐变"),
    BRUSH("手绘"),
}

data class NormalizedMaskPoint(
    val x: Float,
    val y: Float,
)

data class NormalizedBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

enum class MaskPurpose(val label: String) {
    REVEAL("图层"), LOCAL("局部调色"), INPAINT("AI 重绘"),
}

data class BrushStroke(
    val points: List<NormalizedMaskPoint>,
    val width: Float,
    val erase: Boolean,
    val hardness: Float,
)

data class AiMask(
    val id: String = UUID.randomUUID().toString(),
    val shape: AiMaskShape = AiMaskShape.ELLIPSE,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val width: Float = 0.58f,
    val height: Float = 0.58f,
    val feather: Float = 0.18f,
    val smooth: Float = 0.12f,
    val inverted: Boolean = false,
    val strokeWidth: Float = 0.12f,
    val hardness: Float = 0.85f,
    val strokes: List<BrushStroke> = emptyList(),
    val purpose: MaskPurpose = MaskPurpose.REVEAL,
    val localTone: ToneAdjustments = ToneAdjustments(),
    val localBeauty: BeautySettings = BeautySettings(),
    val enabled: Boolean = true,
    val density: Float = 1f,
    val localGrading: ColorGrading = ColorGrading(),
) {
    val adjustments get() = EditorState(tone = localTone, beauty = localBeauty, grading = localGrading)

    fun withAdjustments(state: EditorState) = copy(
        localTone = state.tone, localBeauty = state.beauty, localGrading = state.grading,
    )

    // Only fields used by rasterization. Slider changes do not invalidate a complex brush path.
    internal fun sameCoverage(other: AiMask): Boolean = this === other || (
        shape == other.shape && centerX == other.centerX && centerY == other.centerY &&
            width == other.width && height == other.height && feather == other.feather &&
            inverted == other.inverted && density == other.density && purpose == other.purpose &&
            (shape != AiMaskShape.BRUSH || smooth == other.smooth && strokes == other.strokes)
        )

    fun bounds(): NormalizedBounds {
        val halfWidth = width.coerceIn(0.06f, 1.2f) / 2f
        val halfHeight = height.coerceIn(0.06f, 1.2f) / 2f
        val cx = centerX.coerceIn(0f, 1f)
        val cy = centerY.coerceIn(0f, 1f)
        return NormalizedBounds(
            left = (cx - halfWidth).coerceIn(0f, 1f),
            top = (cy - halfHeight).coerceIn(0f, 1f),
            right = (cx + halfWidth).coerceIn(0f, 1f),
            bottom = (cy + halfHeight).coerceIn(0f, 1f),
        )
    }

    val emptyBrush: Boolean get() = shape == AiMaskShape.BRUSH && strokes.isEmpty()

    fun mapBrushPoints(transform: (NormalizedMaskPoint) -> NormalizedMaskPoint) =
        strokes.map { it.copy(points = it.points.map(transform)) }

    fun addBrushPoint(x: Float, y: Float, start: Boolean = false, erase: Boolean = false): AiMask {
        val point = NormalizedMaskPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
        val active = strokes.lastOrNull()?.takeUnless { start }
        val previous = active?.points?.lastOrNull()
        if (previous != null) {
            val dx = point.x - previous.x
            val dy = point.y - previous.y
            if (dx * dx + dy * dy < 0.0015f * 0.0015f) return this
        }
        // Bound the cost of immutable snapshots without throwing away earlier paint.
        val next = when {
            active == null -> strokes + BrushStroke(listOf(point), strokeWidth, erase, hardness)
            active.points.size >= 512 -> strokes + active.copy(points = listOf(active.points.last(), point))
            else -> strokes.dropLast(1) + active.copy(points = active.points + point)
        }
        val pad = (active?.width ?: strokeWidth) / 2f
        val old = if (strokes.isEmpty()) null else bounds()
        val left = minOf(old?.left ?: 1f, point.x - pad).coerceAtLeast(0f)
        val right = maxOf(old?.right ?: 0f, point.x + pad).coerceAtMost(1f)
        val top = minOf(old?.top ?: 1f, point.y - pad).coerceAtLeast(0f)
        val bottom = maxOf(old?.bottom ?: 0f, point.y + pad).coerceAtMost(1f)
        return copy(
            shape = AiMaskShape.BRUSH, strokes = next,
            centerX = (left + right) / 2f, centerY = (top + bottom) / 2f,
            width = (right - left).coerceAtLeast(0.06f), height = (bottom - top).coerceAtLeast(0.06f),
        )
    }
}

// Creation must be valid on an empty layer, not routed through an update-only operation.
data class MaskEditHistory private constructor(val original: AiMask?, val current: AiMask,
                           val past: List<AiMask> = emptyList(), val future: List<AiMask> = emptyList()) {
    companion object {
        fun start(existing: AiMask?, initial: MaskPurpose = MaskPurpose.REVEAL) =
            MaskEditHistory(existing, existing ?: AiMask(purpose = initial))
    }
    fun record(next: AiMask) = if (next == current) this else
        copy(current = next, past = (past + current).takeLast(32), future = emptyList())
    fun undo() = if (past.isEmpty()) this else
        copy(current = past.last(), past = past.dropLast(1), future = future + current)
    fun redo() = if (future.isEmpty()) this else
        copy(current = future.last(), past = past + current, future = future.dropLast(1))
}

data class EditorState(
    val tone: ToneAdjustments = ToneAdjustments(),
    val presetId: String = "none",
    val presetStrength: Float = 100f,
    val beauty: BeautySettings = BeautySettings(),
    val crop: CropSettings = CropSettings(),
    val textLayers: List<TextLayer> = emptyList(),
    val cloud: Map<String, String> = emptyMap(),
    val grading: ColorGrading = ColorGrading(),
) {
    val combinedTone: ToneAdjustments
        get() = tone + presetById(presetId).adjustments.scaled((presetStrength / 100f).coerceIn(0f, 1f))

    fun isIdentity(): Boolean =
        grading.isIdentity && cloud.isEmpty() && tone.isIdentity() && presetId == "none" && beauty.isIdentity() && crop.isIdentity() && textLayers.isEmpty()
}

data class IntegerRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** Pure geometry used by both preview rendering and tests. */
fun cropRectFor(
    width: Int,
    height: Int,
    ratio: Float?,
    offsetX: Float,
    offsetY: Float,
): IntegerRect {
    if (width <= 0 || height <= 0) return IntegerRect(0, 0, 1, 1)
    if (ratio == null || ratio <= 0f) return IntegerRect(0, 0, width, height)
    val sourceRatio = width.toFloat() / height.toFloat()
    val cropWidth: Int
    val cropHeight: Int
    if (sourceRatio > ratio) {
        cropHeight = height
        cropWidth = (cropHeight * ratio).roundToInt().coerceIn(1, width)
    } else {
        cropWidth = width
        cropHeight = (cropWidth / ratio).roundToInt().coerceIn(1, height)
    }
    val slackX = (width - cropWidth).coerceAtLeast(0)
    val slackY = (height - cropHeight).coerceAtLeast(0)
    val xNorm = ((offsetX.coerceIn(-1f, 1f) + 1f) / 2f)
    val yNorm = ((offsetY.coerceIn(-1f, 1f) + 1f) / 2f)
    val left = (slackX * xNorm).roundToInt().coerceIn(0, slackX)
    val top = (slackY * yNorm).roundToInt().coerceIn(0, slackY)
    val right = (left + cropWidth).coerceIn(left + 1, width)
    val bottom = (top + cropHeight).coerceIn(top + 1, height)
    return IntegerRect(left, top, right, bottom)
}
