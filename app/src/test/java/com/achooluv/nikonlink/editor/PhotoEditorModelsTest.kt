package com.achooluv.nikonlink.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoEditorModelsTest {

    @Test
    fun `square crop is centered by default`() {
        val rect = cropRectFor(4000, 3000, ratio = 1f, offsetX = 0f, offsetY = 0f)
        assertEquals(IntegerRect(500, 0, 3500, 3000), rect)
    }

    @Test
    fun `crop offsets move within the source bounds`() {
        val left = cropRectFor(4000, 3000, ratio = 1f, offsetX = -1f, offsetY = 0f)
        val right = cropRectFor(4000, 3000, ratio = 1f, offsetX = 1f, offsetY = 0f)
        assertEquals(IntegerRect(0, 0, 3000, 3000), left)
        assertEquals(IntegerRect(1000, 0, 4000, 3000), right)
        assertEquals(left, cropRectFor(4000, 3000, ratio = 1f, offsetX = -99f, offsetY = -99f))
        assertEquals(right, cropRectFor(4000, 3000, ratio = 1f, offsetX = 99f, offsetY = 99f))
    }

    @Test
    fun `portrait crop uses source width and vertical slack`() {
        val rect = cropRectFor(3000, 4000, ratio = 16f / 9f, offsetX = 0f, offsetY = 1f)
        assertEquals(3000, rect.width)
        assertEquals(1688, rect.height)
        assertEquals(2312, rect.top)
        assertEquals(4000, rect.bottom)
    }

    @Test
    fun `null or invalid sizes return a safe rectangle`() {
        assertEquals(IntegerRect(0, 0, 640, 480), cropRectFor(640, 480, ratio = null, offsetX = 1f, offsetY = 1f))
        assertEquals(IntegerRect(0, 0, 1, 1), cropRectFor(0, 480, ratio = 1f, offsetX = 0f, offsetY = 0f))
        val rect = cropRectFor(640, 480, ratio = 0.5f, offsetX = 0f, offsetY = 0f)
        assertTrue(rect.left >= 0 && rect.top >= 0 && rect.right <= 640 && rect.bottom <= 480)
        assertTrue(rect.width >= 1 && rect.height >= 1)
    }

    @Test
    fun `filter preset strength blends with manual tone adjustments`() {
        val state = EditorState(
            tone = ToneAdjustments(brightness = 10f, contrast = -20f),
            presetId = "mono",
            presetStrength = 50f,
        )
        val expected = state.tone + presetById("mono").adjustments.scaled(0.5f)
        assertEquals(expected, state.combinedTone)
        assertEquals(-50f, state.combinedTone.saturation)
    }

    @Test
    fun `ai mask bounds remain normalized and centered`() {
        val mask = AiMask(centerX = 0.5f, centerY = 0.5f, width = 0.5f, height = 0.4f)
        val bounds = mask.bounds()
        assertEquals(0.25f, bounds.left, 0.0001f)
        assertEquals(0.3f, bounds.top, 0.0001f)
        assertEquals(0.75f, bounds.right, 0.0001f)
        assertEquals(0.7f, bounds.bottom, 0.0001f)
    }

    @Test
    fun `brush mask grows around painted points and clamps to image`() {
        val mask = AiMask(shape = AiMaskShape.BRUSH)
            .addBrushPoint(0.2f, 0.3f)
            .addBrushPoint(0.7f, 0.8f)
        assertEquals(2, mask.strokes.last().points.size)
        assertTrue(mask.bounds().left <= 0.2f)
        assertTrue(mask.bounds().top <= 0.3f)
        assertTrue(mask.bounds().right >= 0.7f)
        assertTrue(mask.bounds().bottom >= 0.8f)

        val clamped = mask.addBrushPoint(-4f, 9f)
        assertEquals(1f, clamped.strokes.last().points.last().y, 0.0001f)
        assertEquals(0f, clamped.strokes.last().points.last().x, 0.0001f)
    }

    @Test
    fun `brush mask filters pointer jitter below the sampling threshold`() {
        val first = AiMask(shape = AiMaskShape.BRUSH).addBrushPoint(0.4f, 0.4f)
        val jittered = first.addBrushPoint(0.4008f, 0.4008f)
        assertEquals(1, jittered.strokes.last().points.size)
        assertEquals(first.strokes.last().points.first(), jittered.strokes.last().points.first())
    }

    @Test
    fun `brush splits long strokes without losing the earliest points`() {
        var mask = AiMask(shape = AiMaskShape.BRUSH)
        repeat(1600) { index ->
            mask = mask.addBrushPoint(
                x = (index % 40) * 0.025f,
                y = (index / 40) * 0.025f,
            )
        }
        assertTrue(mask.strokes.all { it.points.size <= 512 })
        assertEquals(0f, mask.strokes.first().points.first().y, 0f)
        assertEquals(0.975f, mask.strokes.last().points.last().x, 0.0001f)
        assertEquals(0.975f, mask.strokes.last().points.last().y, 0.0001f)
    }

    @Test
    fun `unknown presets fall back to the identity preset`() {
        assertEquals("none", presetById("does-not-exist").id)
        assertTrue(presetById("does-not-exist").adjustments.isIdentity())
    }

    @Test fun createCancelAndUndoMask() {
        val edit = MaskEditHistory.start(null)
        assertEquals(MaskPurpose.LOCAL, MaskEditHistory.start(null, MaskPurpose.LOCAL).current.purpose)
        assertEquals(edit.current, MaskEditHistory.start(edit.current, MaskPurpose.LOCAL).current)
        assertEquals(null, edit.original)
        assertEquals(AiMaskShape.ELLIPSE, edit.current.shape)
        val changed = edit.record(edit.current.copy(inverted = true))
        assertEquals(edit.current, changed.undo().current)
        assertEquals(changed.current, changed.undo().redo().current)
        assertTrue(changed.undo().record(edit.current.copy(width = 1f)).future.isEmpty())
    }

    @Test fun brushLiftsAndEraserRetainIndividualSettings() {
        val mask = AiMask(strokeWidth = .2f).addBrushPoint(.1f, .1f)
            .copy(strokeWidth = .05f).addBrushPoint(.8f, .8f, start = true, erase = true)
        assertEquals(2, mask.strokes.size)
        assertEquals(.2f, mask.strokes.first().width, 0f)
        assertTrue(mask.strokes.last().erase)
        assertEquals(1, mask.strokes.last().points.size)
    }

    @Test fun freeCropRescalesBetweenPreviewAndExport() {
        val crop = CropSettings(frame = NormalizedBounds(.1f, .2f, .9f, .8f))
        assertEquals(IntegerRect(100, 100, 900, 400), crop.rectangle(1000, 500))
        assertEquals(IntegerRect(600, 600, 5400, 2400), crop.rectangle(6000, 3000))
    }

    @Test fun hslPreservesGreyAndOtherBands() {
        val grade = ColorGrading(bands = mapOf(HueBand.RED to HslDelta(saturation = -100f)))
        val transform = ColorTransform(grade)
        assertEquals(0x808080, transform.rgb(255, 0, 0))
        assertEquals(0x3366ff, transform.rgb(51, 102, 255))
        assertEquals(0x333333, transform.rgb(51, 51, 51))
    }

    @Test fun curveRetainsUnaffectedChannels() {
        val transform = ColorTransform(ColorGrading(curves = listOf(neutralCurve, neutralCurve.reversed(), neutralCurve, neutralCurve)))
        assertEquals(0x0066ff, transform.rgb(255, 102, 255))
    }

    @Test fun draftRestoresRecipeAndIndependentBrushStrokes() {
        val recipe = EditorState(tone = ToneAdjustments(contrast = 7f, sharpness = 55f),
            crop = CropSettings(frame = NormalizedBounds(.2f, .3f, .6f, .9f), straighten = 12.5f),
            cloud = mapOf("baseName" to "test"), textLayers = listOf(TextLayer(text = "旅行", angle = 35f)),
            grading = ColorGrading(mapOf(HueBand.CYAN to HslDelta(20f, 12f, -2f))))
        val mask = AiMask(purpose = MaskPurpose.LOCAL, inverted = true, enabled = false, density = .32f,
            localTone = ToneAdjustments(brightness = 22f), localBeauty = BeautySettings(smooth = 50f),
            localGrading = ColorGrading(mapOf(HueBand.RED to HslDelta(hue = -30f)),
                curves = listOf(neutralCurve.reversed(), neutralCurve, neutralCurve, neutralCurve)))
            .addBrushPoint(.1f, .6f).addBrushPoint(.4f, .4f, start = true, erase = true)
        val bytes = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(bytes).use {
            RecipeCodec.write(it, recipe)
            RecipeCodec.writeMask(it, mask)
        }
        java.io.DataInputStream(bytes.toByteArray().inputStream()).use {
            assertEquals(recipe, RecipeCodec.read(it))
            assertEquals(mask, RecipeCodec.readMask(it))
            assertEquals(-1, it.read())
        }
    }

    @Test fun legacyMaskLeavesNextLayerIntact() {
        val bytes = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(bytes).use { stream ->
            // Original v1 document header and mask layout, without density, enabled or local grading.
            stream.writeInt(1)
            repeat(13) { stream.writeFloat(0f) }
            stream.writeUTF("none"); stream.writeFloat(100f)
            repeat(4) { stream.writeFloat(0f) }
            stream.writeUTF(AspectPreset.FREE.name); stream.writeInt(0)
            stream.writeBoolean(false); stream.writeBoolean(false)
            repeat(3) { stream.writeFloat(0f) }
            stream.writeBoolean(false)
            repeat(3) { stream.writeInt(0) }
            repeat(4) { neutralCurve.forEach(stream::writeFloat) }
            stream.writeUTF("old"); stream.writeUTF("ELLIPSE"); stream.writeUTF("LOCAL")
            listOf(.5f, .5f, .58f, .58f, .18f, .12f).forEach(stream::writeFloat)
            stream.writeBoolean(false); stream.writeFloat(.12f); stream.writeFloat(.85f)
            repeat(17) { stream.writeFloat(0f) }
            stream.writeInt(0); stream.writeUTF("next")
        }
        java.io.DataInputStream(bytes.toByteArray().inputStream()).use {
            val version = it.readInt()
            assertEquals(EditorState(), RecipeCodec.read(it, version))
            assertEquals(AiMask(id = "old", purpose = MaskPurpose.LOCAL), RecipeCodec.readMask(it, version))
            assertEquals("next", it.readUTF())
        }
    }

    @Test fun localAdjustmentsPreserveSelectionAndExcludeGeometry() {
        val mask = AiMask(purpose = MaskPurpose.LOCAL, density = .45f).addBrushPoint(.4f, .7f)
        val state = EditorState(tone = ToneAdjustments(shadows = 42f, warmth = -4f),
            beauty = BeautySettings(glow = 7f), grading = ColorGrading(mapOf(HueBand.RED to HslDelta(light = -8f))))
        val result = mask.withAdjustments(state.copy(crop = CropSettings(rotation = 90), textLayers = listOf(TextLayer())))
        assertEquals(state, result.adjustments)
        assertEquals(mask, result.withAdjustments(EditorState()))
    }

    @Test fun rasterCacheIgnoresAdjustmentsButNotGeometryOrStrokeChanges() {
        val mask = AiMask(purpose = MaskPurpose.LOCAL).addBrushPoint(.3f, .4f)
        assertTrue(mask.sameCoverage(mask.copy(localTone = ToneAdjustments(highlights = 70f))))
        assertTrue(mask.sameCoverage(mask.copy(localBeauty = BeautySettings(smooth = 35f))))
        assertTrue(mask.sameCoverage(mask.copy(hardness = .4f, strokeWidth = .2f)))
        assertFalse(mask.sameCoverage(mask.addBrushPoint(.7f, .9f)))
        assertFalse(mask.sameCoverage(mask.copy(density = .5f)))
        assertFalse(mask.sameCoverage(mask.copy(feather = .1f)))
        assertFalse(mask.sameCoverage(mask.copy(inverted = true)))
        assertFalse(mask.sameCoverage(mask.copy(shape = AiMaskShape.ELLIPSE)))
    }
}
