package com.achooluv.nikonlink.ui

import com.achooluv.nikonlink.editor.AiMask
import com.achooluv.nikonlink.editor.ToneAdjustments
import com.achooluv.nikonlink.editor.ToneParam
import com.achooluv.nikonlink.editor.presetById

internal data class EditorHistory(val labels: List<String>, val current: Int)

// Only build labels while the menu is visible. No second stack of image references.
internal fun <T> historyOf(past: List<T>, current: T, future: List<T>, change: (T, T) -> String): EditorHistory {
    val steps = past + listOf(current) + future.asReversed()
    return EditorHistory(listOf("起始状态") + steps.zipWithNext(change), past.size)
}

private fun toneChange(a: ToneAdjustments, b: ToneAdjustments): String =
    ToneParam.entries.singleOrNull { it.getter(a) != it.getter(b) }?.label ?: "调色"

internal fun maskChange(a: AiMask, b: AiMask): String = when {
    a.enabled != b.enabled -> if (b.enabled) "启用蒙版" else "停用蒙版"
    a.density != b.density -> "蒙版密度"
    a.purpose != b.purpose -> b.purpose.label
    a.shape != b.shape -> b.shape.label + "蒙版"
    a.inverted != b.inverted -> "反向蒙版"
    a.localTone != b.localTone -> "局部 · " + toneChange(a.localTone, b.localTone)
    a.localGrading.bands != b.localGrading.bands -> "局部 · HSL"
    a.localGrading.curves != b.localGrading.curves -> "局部 · 曲线"
    a.localBeauty != b.localBeauty -> "局部美颜"
    a.feather != b.feather -> "羽化"
    a.smooth != b.smooth -> "光滑"
    a.strokeWidth != b.strokeWidth -> "画笔大小"
    a.hardness != b.hardness -> "画笔硬度"
    a.strokes.size > b.strokes.size -> "清空笔迹"
    a.strokes.size < b.strokes.size -> if (b.strokes.last().erase) "擦除" else "涂抹"
    else -> "变换蒙版"
}

internal fun documentChange(before: EditorSnapshot, after: EditorSnapshot): String {
    val a = before.state
    val b = after.state
    val layers = after.aiLayers
    val old = before.aiLayers
    val added = layers.filter { layer -> layer.role != AiLayerRole.CANVAS && old.none { it.id == layer.id } }
    val changed = layers.firstOrNull { layer -> old.any { it.id == layer.id && it != layer } }
    val previous = old.firstOrNull { it.id == changed?.id }
    return when {
        a.tone != b.tone -> toneChange(a.tone, b.tone)
        a.crop != b.crop -> "裁剪与旋转"
        a.textLayers.size < b.textLayers.size -> "添加文字"
        a.textLayers.size > b.textLayers.size -> "删除文字"
        a.textLayers != b.textLayers -> "编辑文字"
        a.grading.bands != b.grading.bands -> "HSL 调色"
        a.grading.curves != b.grading.curves -> "曲线"
        a.beauty != b.beauty -> "美颜"
        a.cloud != b.cloud -> "云创滤镜"
        a.presetId != b.presetId -> "滤镜 · " + presetById(b.presetId).name
        a.presetStrength != b.presetStrength -> "滤镜强度"
        added.any { it.role == AiLayerRole.GENERATED } -> "AI 生成"
        added.size > 1 -> "添加 " + added.size + " 个图层"
        added.isNotEmpty() -> "添加图层 · " + added.first().name
        layers.size < old.size -> "删除图层"
        old.isEmpty() && layers.singleOrNull()?.mask != null -> "添加蒙版 · " + checkNotNull(layers.single().mask).purpose.label
        before.aiAttachments != after.aiAttachments -> "编辑参考图"
        changed == null || previous == null -> "调整图层顺序"
        changed.mask != previous.mask -> when {
            changed.mask == null -> "删除蒙版"
            previous.mask == null -> "添加蒙版 · " + changed.mask.purpose.label
            else -> maskChange(previous.mask, changed.mask)
        }
        changed.visible != previous.visible -> if (changed.visible) "显示图层" else "隐藏图层"
        changed.opacity != previous.opacity -> "图层不透明度"
        else -> "变换图层"
    }
}
