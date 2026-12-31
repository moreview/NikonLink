package com.achooluv.nikonlink.ui

import com.achooluv.nikonlink.editor.*
import org.junit.Assert.*
import org.junit.Test

class EditorHistoryTest {
    @Test fun jumpBackwardForwardAndBranch() {
        val session = PhotoEditorSession()
        val first = EditorState(tone = ToneAdjustments(highlights = 12f))
        session.updateState(first)
        session.updateState(first.copy(beauty = BeautySettings(glow = 20f)))
        val last = session.state.copy(crop = CropSettings(rotation = 90))
        session.updateState(last)
        session.jumpToHistory(0)
        assertEquals(EditorState(), session.state)
        assertEquals(listOf("起始状态", "高光", "美颜", "裁剪与旋转"), session.history().labels)
        assertFalse(session.canUndo)
        session.jumpToHistory(3)
        assertEquals(last, session.state)
        session.jumpToHistory(1)
        assertEquals(first, session.state)
        session.updateState(first.copy(tone = first.tone.copy(warmth = 14f)))
        assertFalse(session.canRedo)
        assertEquals(EditorHistory(listOf("起始状态", "高光", "色温"), 2), session.history())
    }

    @Test fun historyStaysBoundedAndSliderIsOneStep() {
        val session = PhotoEditorSession()
        repeat(24) { i ->
            val before = session.adjustmentState
            session.previewAdjustment(before.copy(tone = ToneAdjustments(contrast = i + .5f)))
            session.previewAdjustment(before.copy(tone = ToneAdjustments(contrast = i + 1f)))
            session.recordAdjustment(before)
        }
        assertEquals(18, session.history().current)
        session.jumpToHistory(0)
        assertEquals(6f, session.state.tone.contrast, 0f)
        session.jumpToHistory(19)
        assertEquals(0, session.history().current)
        session.jumpToHistory(18)
        assertEquals(24f, session.state.tone.contrast, 0f)
    }

    @Test fun maskHistoryIsChronologicalAcrossRedo() {
        var history = MaskEditHistory.start(AiMask(shape = AiMaskShape.BRUSH))
        history = history.record(history.current.addBrushPoint(.1f, .2f))
        history = history.record(history.current.addBrushPoint(.3f, .4f, start = true, erase = true))
        history = history.record(history.current.copy(enabled = false)).undo().undo()
        assertEquals(EditorHistory(listOf("起始状态", "涂抹", "擦除", "停用蒙版"), 1),
            historyOf(history.past, history.current, history.future, ::maskChange))
    }
}
