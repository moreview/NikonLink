package com.achooluv.nikonlink.editor

import java.io.DataInput
import java.io.DataOutput

/** Private versioned format; no platform bitmap, network credentials or Java object streams. */
internal object RecipeCodec {
    const val VERSION = 2
    private fun DataOutput.tone(t: ToneAdjustments) = ToneParam.entries.forEach { writeFloat(it.getter(t)) }
    private fun DataInput.tone() = ToneParam.entries.fold(ToneAdjustments()) { t, param -> param.setter(t, readFloat()) }

    fun write(out: DataOutput, state: EditorState) = with(out) {
        writeInt(VERSION)
        tone(state.tone)
        writeUTF(state.presetId)
        writeFloat(state.presetStrength)
        with(state.beauty) { writeFloat(smooth); writeFloat(whiten); writeFloat(rosy); writeFloat(glow) }
        with(state.crop) {
            writeUTF(aspect.name); writeInt(rotation); writeBoolean(flipHorizontal); writeBoolean(flipVertical)
            writeFloat(offsetX); writeFloat(offsetY); writeFloat(straighten)
            writeBoolean(frame != null)
            frame?.let { writeFloat(it.left); writeFloat(it.top); writeFloat(it.right); writeFloat(it.bottom) }
        }
        writeInt(state.textLayers.size)
        for (text in state.textLayers) with(text) {
            writeUTF(id); writeUTF(this.text); writeFloat(x); writeFloat(y); writeFloat(size)
            writeLong(color); writeUTF(font.name); writeBoolean(bold); writeBoolean(shadow); writeFloat(angle)
        }
        writeInt(state.cloud.size)
        state.cloud.forEach { (k, v) -> writeUTF(k); writeUTF(v) }
        grading(state.grading)
    }

    private fun DataOutput.grading(value: ColorGrading) {
        writeInt(value.bands.size)
        value.bands.forEach { (band, value) ->
            writeUTF(band.name); writeFloat(value.hue); writeFloat(value.saturation); writeFloat(value.light)
        }
        value.curves.forEach { curve -> curve.forEach { writeFloat(it) } }
    }

    fun read(input: DataInput, version: Int = input.readInt()): EditorState = with(input) {
        require(version in 1..VERSION) { "草稿版本不兼容" }
        val tone = tone()
        val id = readUTF()
        val strength = readFloat()
        val beauty = BeautySettings(readFloat(), readFloat(), readFloat(), readFloat())
        val crop = CropSettings(AspectPreset.valueOf(readUTF()), readInt(), readBoolean(), readBoolean(),
            readFloat(), readFloat(), straighten = readFloat(),
            frame = if (readBoolean()) NormalizedBounds(readFloat(), readFloat(), readFloat(), readFloat()) else null)
        val text = List(readInt()) { TextLayer(readUTF(), readUTF(), readFloat(), readFloat(), readFloat(), readLong(),
            TextFont.valueOf(readUTF()), readBoolean(), readBoolean(), readFloat()) }
        val cloud = buildMap { repeat(readInt()) { put(readUTF(), readUTF()) } }
        EditorState(tone, id, strength, beauty, crop, text, cloud, grading())
    }

    private fun DataInput.grading(): ColorGrading {
        val bands = buildMap { repeat(readInt()) { put(HueBand.valueOf(readUTF()), HslDelta(readFloat(), readFloat(), readFloat())) } }
        val curves = List(4) { List(5) { readFloat() } }
        return ColorGrading(bands, curves)
    }

    fun writeMask(out: DataOutput, mask: AiMask) = with(out) {
        writeUTF(mask.id); writeUTF(mask.shape.name); writeUTF(mask.purpose.name)
        writeFloat(mask.centerX); writeFloat(mask.centerY); writeFloat(mask.width); writeFloat(mask.height)
        writeFloat(mask.feather); writeFloat(mask.smooth); writeBoolean(mask.inverted)
        writeFloat(mask.strokeWidth); writeFloat(mask.hardness); tone(mask.localTone)
        with(mask.localBeauty) { writeFloat(smooth); writeFloat(whiten); writeFloat(rosy); writeFloat(glow) }
        writeInt(mask.strokes.size)
        for (stroke in mask.strokes) {
            writeFloat(stroke.width); writeBoolean(stroke.erase); writeFloat(stroke.hardness)
            writeInt(stroke.points.size)
            stroke.points.forEach { writeFloat(it.x); writeFloat(it.y) }
        }
        writeBoolean(mask.enabled)
        writeFloat(mask.density)
        grading(mask.localGrading)
    }

    fun readMask(input: DataInput, version: Int = VERSION): AiMask = with(input) {
        val id = readUTF()
        val shape = AiMaskShape.valueOf(readUTF())
        val purpose = MaskPurpose.valueOf(readUTF())
        val mask = AiMask(id, shape, readFloat(), readFloat(), readFloat(), readFloat(), readFloat(), readFloat(), readBoolean(),
            readFloat(), readFloat(), purpose = purpose, localTone = tone(),
            localBeauty = BeautySettings(readFloat(), readFloat(), readFloat(), readFloat()), strokes = List(readInt()) {
                val width = readFloat()
                val erase = readBoolean()
                val hardness = readFloat()
                BrushStroke(List(readInt()) { NormalizedMaskPoint(readFloat(), readFloat()) }, width, erase, hardness)
            })
        if (version == 1) mask else mask.copy(
            enabled = readBoolean(), density = readFloat().coerceIn(0f, 1f), localGrading = grading(),
        )
    }
}
