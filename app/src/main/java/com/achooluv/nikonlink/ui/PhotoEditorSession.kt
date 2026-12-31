package com.achooluv.nikonlink.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.achooluv.nikonlink.editor.AiMask
import com.achooluv.nikonlink.editor.AiMaskShape
import com.achooluv.nikonlink.editor.EditorState
import com.achooluv.nikonlink.editor.EditorTab
import com.achooluv.nikonlink.editor.MaskEditHistory
import com.achooluv.nikonlink.editor.MaskPurpose
import com.achooluv.nikonlink.editor.PhotoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

internal enum class MaskPreview(val label: String) { RESULT("效果"), OVERLAY("叠加"), ALPHA("黑白") }
internal enum class MaskTool(val label: String) { SHAPE("选区"), ADJUST("调整"), BEAUTY("美颜") }

data class AiAttachment(
    val id: String = UUID.randomUUID().toString(),
    val bitmap: Bitmap,
    val label: String,
    val canvas: Boolean = false,
)

internal data class EditorSnapshot(
    val uri: Uri?,
    val activeTab: EditorTab,
    val baseBitmap: Bitmap?,
    val state: EditorState,
    val aiDraftOpen: Boolean,
    val aiMaskEditing: Boolean,
    val aiLayers: List<AiCanvasLayer>,
    val selectedAiLayerId: String?,
    val aiAttachments: List<AiAttachment>,
)

data class AiEditSnapshot(
    val maskEditing: Boolean,
    val layers: List<AiCanvasLayer>,
    val selectedLayerId: String?,
    val attachments: List<AiAttachment>,
)

/**
 * Survives tab switches and holds the undo stack. Compose reads the mutable
 * properties directly; heavy bitmap work is always dispatched off the main thread.
 */
class PhotoEditorSession {
    var activeTab by mutableStateOf(EditorTab.ADJUST)
    var selectedTextId by mutableStateOf<String?>(null)
    var aiDraftOpen by mutableStateOf(false)

    var sourceUri by mutableStateOf<Uri?>(null)
        private set
    var baseBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var state by mutableStateOf(EditorState())
        private set

    var aiLayers by mutableStateOf<List<AiCanvasLayer>>(emptyList())
        private set
    var selectedAiLayerId by mutableStateOf<String?>(null)
        private set
    var aiMaskEditing by mutableStateOf(false)
        private set
    var aiAttachments by mutableStateOf<List<AiAttachment>>(emptyList())
        private set
    val aiAttachment: Bitmap? get() = aiAttachments.firstOrNull()?.bitmap
    val aiAttachmentLabel: String? get() = aiAttachments.firstOrNull()?.label

    private val undoStack = mutableStateListOf<EditorSnapshot>()
    private val redoStack = mutableStateListOf<EditorSnapshot>()

    val hasCanvas: Boolean get() = baseBitmap != null || aiLayers.isNotEmpty()
    val canExport get() = if (aiLayers.isEmpty()) baseBitmap != null else aiLayers.any { it.visible && it.opacity > 0f }
    var painting by mutableStateOf(false)
    var brushErase by mutableStateOf(false)
    var brushTransform by mutableStateOf(false)
    internal var maskPreview by mutableStateOf(MaskPreview.RESULT)
    internal var maskTool by mutableStateOf(MaskTool.SHAPE)
    internal val activeMaskTool get() = if (selectedAiMask?.purpose == MaskPurpose.LOCAL) maskTool else MaskTool.SHAPE
    private var edit by mutableStateOf<MaskEditHistory?>(null)
    private var editStart: EditorSnapshot? = null
    var prompt by mutableStateOf("")
    var ratio by mutableStateOf("1:1")
    var resolutionName by mutableStateOf("STANDARD")
    var presetId by mutableStateOf<String?>(null)
    val redrawMask get() = selectedAiLayer?.takeIf { it.visible }?.mask?.takeIf { it.enabled && it.purpose == MaskPurpose.INPAINT }
    val canUndo: Boolean get() = edit?.past?.isNotEmpty() ?: undoStack.isNotEmpty()
    val canRedo: Boolean get() = edit?.future?.isNotEmpty() ?: redoStack.isNotEmpty()
    val selectedAiLayer: AiCanvasLayer? get() = aiLayers.firstOrNull { it.id == selectedAiLayerId }
    val selectedAiMask: AiMask? get() = selectedAiLayer?.mask

    suspend fun loadFromUri(context: Context, uri: Uri): Boolean {
        val bitmap = PhotoEngine.decode(context, uri, PREVIEW_MAX_SIDE) ?: return false
        undoStack.clear()
        redoStack.clear()
        prompt = ""
        presetId = null
        sourceUri = uri
        baseBitmap = bitmap
        state = EditorState()
        selectedTextId = null
        aiDraftOpen = false
        clearAiState()
        activeTab = EditorTab.ADJUST
        return true
    }

    fun switchTab(tab: EditorTab) {
        if (aiMaskEditing || (tab != EditorTab.AI && !hasCanvas)) return
        activeTab = tab
        if (tab != EditorTab.TEXT) selectedTextId = null
        if (tab != EditorTab.AI) aiMaskEditing = false
    }

    // Keep the source URI and the editable recipe. A tab change never commits pixels.
    fun prepareAiStudio() {
        if (activeTab == EditorTab.AI) ensureCanvas()
    }

    internal fun ensureCanvas() {
        if (aiLayers.isNotEmpty()) return
        val bitmap = baseBitmap ?: return
        val layer = AiCanvasLayer(name = "原图", bitmap = bitmap, role = AiLayerRole.CANVAS)
        aiLayers = listOf(layer)
        selectedAiLayerId = layer.id
        if (aiAttachments.isEmpty()) aiAttachments = listOf(AiAttachment(bitmap = bitmap, label = "当前画布", canvas = true))
    }

    fun replaceAiAttachment(attachmentId: String, bitmap: Bitmap, label: String) {
        val index = aiAttachments.indexOfFirst { it.id == attachmentId }
        if (index < 0) return
        val before = snapshot()
        val replacement = AiAttachment(id = attachmentId, bitmap = bitmap, label = label)
        aiAttachments = aiAttachments.toMutableList().also { it[index] = replacement }
        if (index == 0 || before.aiAttachments.firstOrNull { !it.canvas }?.id == attachmentId) syncPrimaryAttachmentLayer()
        aiMaskEditing = false
        pushUndo(before)
    }

    fun addAiAttachment(bitmap: Bitmap, label: String) {
        addAiAttachments(listOf(AiAttachment(bitmap = bitmap, label = label)))
    }

    fun addAiAttachments(attachments: List<AiAttachment>) {
        if (attachments.isEmpty()) return
        val before = snapshot()
        val wasEmpty = aiAttachments.isEmpty()
        aiAttachments = aiAttachments + attachments
        if (wasEmpty) syncPrimaryAttachmentLayer()
        aiMaskEditing = false
        pushUndo(before)
    }

    fun removeAiAttachment(attachmentId: String) {
        val target = aiAttachments.firstOrNull { it.id == attachmentId } ?: return
        val before = snapshot()
        aiAttachments = aiAttachments.filterNot { it.id == attachmentId }
        if (!target.canvas && target.id == before.aiAttachments.firstOrNull { !it.canvas }?.id) {
            syncPrimaryAttachmentLayer()
        }
        aiMaskEditing = false
        if (aiLayers.isEmpty() && aiAttachments.isEmpty() && baseBitmap == null) aiDraftOpen = true
        pushUndo(before)
    }

    private fun syncPrimaryAttachmentLayer() {
        val primary = aiAttachments.firstOrNull { !it.canvas }
        val existing = aiLayers.firstOrNull { it.role == AiLayerRole.ATTACHMENT }
        val hasCanvasLayer = aiLayers.any { it.role == AiLayerRole.CANVAS }
        when {
            primary == null && existing != null -> {
                aiLayers = aiLayers.filterNot { it.id == existing.id }
                if (selectedAiLayerId == existing.id) selectedAiLayerId = aiLayers.lastOrNull()?.id
            }
            primary != null && existing != null -> {
                aiLayers = aiLayers.map {
                    if (it.id == existing.id) it.copy(name = "附加图", bitmap = primary.bitmap) else it
                }
                selectedAiLayerId = existing.id
            }
            primary != null && !hasCanvasLayer -> {
                val layer = AiCanvasLayer(name = "附加图", bitmap = primary.bitmap, role = AiLayerRole.ATTACHMENT)
                aiLayers = listOf(layer) + aiLayers
                selectedAiLayerId = layer.id
            }
        }
    }

    fun addAiGeneratedLayer(bitmap: Bitmap, modelId: String, redraw: AiMask? = null) {
        val before = snapshot()
        val initialLayers = when {
            aiLayers.isNotEmpty() -> aiLayers
            baseBitmap != null -> listOf(
                AiCanvasLayer(name = "原图", bitmap = baseBitmap!!, role = AiLayerRole.CANVAS),
            )
            aiAttachment != null -> listOf(
                AiCanvasLayer(name = "附加图", bitmap = aiAttachment!!, role = AiLayerRole.ATTACHMENT),
            )
            else -> emptyList()
        }
        val index = initialLayers.count { it.role == AiLayerRole.GENERATED } + 1
        val layer = AiCanvasLayer(
            name = "AI 生成 $index · $modelId",
            bitmap = bitmap,
            role = AiLayerRole.GENERATED,
            mask = redraw?.copy(id = UUID.randomUUID().toString(), purpose = MaskPurpose.REVEAL, density = 1f),
        )
        pushUndo(before)
        aiLayers = initialLayers + layer
        selectedAiLayerId = layer.id
        aiMaskEditing = false
        aiDraftOpen = false
        activeTab = EditorTab.AI
    }

    fun selectAiLayer(layerId: String) {
        if (aiLayers.none { it.id == layerId }) return
        selectedAiLayerId = layerId
        aiMaskEditing = false
    }

    fun toggleAiLayerVisibility(layerId: String) {
        val before = snapshot()
        if (aiLayers.none { it.id == layerId }) return
        aiLayers = aiLayers.map { if (it.id == layerId) it.copy(visible = !it.visible) else it }
        pushUndo(before)
    }

    fun removeAiLayer(layerId: String) {
        val before = snapshot()
        val target = aiLayers.firstOrNull { it.id == layerId } ?: return
        aiLayers = aiLayers.filterNot { it.id == layerId }
        if (selectedAiLayerId == layerId) selectedAiLayerId = aiLayers.lastOrNull()?.id
        if (target.role == AiLayerRole.ATTACHMENT) {
            aiAttachments = aiAttachments.filterNot { !it.canvas && it.bitmap === target.bitmap }
        }
        if (aiLayers.isEmpty()) aiAttachments = aiAttachments.filterNot { it.canvas }
        aiMaskEditing = false
        if (aiLayers.isEmpty() && baseBitmap == null) aiDraftOpen = true
        pushUndo(before)
    }

    fun reorderLayer(id: String, step: Int) {
        val from = aiLayers.indexOfFirst { it.id == id }
        val to = from + step
        if (from < 0 || to !in aiLayers.indices) return
        pushUndo(snapshot())
        aiLayers = aiLayers.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun insertLayer(attachment: AiAttachment) = insertLayers(listOf(attachment))

    internal fun insertLayers(images: List<AiAttachment>) {
        if (images.isEmpty() || aiMaskEditing) return
        ensureCanvas()
        val layers = images.map { AiCanvasLayer(name = it.label, bitmap = it.bitmap, role = AiLayerRole.COPY) }
        pushUndo(snapshot())
        aiLayers = aiLayers + layers
        selectedAiLayerId = layers.last().id
    }

    fun useCanvasInput() {
        val bitmap = baseBitmap ?: aiLayers.firstOrNull()?.bitmap ?: return
        pushUndo(snapshot())
        aiAttachments = listOf(AiAttachment(bitmap = bitmap, label = "合成画布", canvas = true)) + aiAttachments.filterNot { it.canvas }
    }

    fun duplicateLayer(layer: AiCanvasLayer) {
        val copy = layer.copy(id = UUID.randomUUID().toString(), role = AiLayerRole.COPY,
            name = layer.name + " 副本", mask = layer.mask?.copy(id = UUID.randomUUID().toString()))
        pushUndo(snapshot())
        aiLayers = aiLayers.toMutableList().apply { add(indexOf(layer) + 1, copy) }
        selectedAiLayerId = copy.id
    }

    fun updateLayer(layer: AiCanvasLayer) {
        aiLayers = aiLayers.map { if (it.id == layer.id) layer else it }
    }

    internal fun toggleMask(id: String) {
        if (aiMaskEditing || aiLayers.none { it.id == id && it.mask != null }) return
        pushUndo(snapshot())
        updateMask(id) { it.copy(enabled = !it.enabled) }
    }

    fun editLocalMask(openAdjustments: Boolean = false) {
        if (aiMaskEditing) return
        val before = snapshot()
        ensureCanvas()
        val layer = selectedAiLayer?.takeIf { it.visible } ?: aiLayers.lastOrNull { it.visible } ?: return
        addOrEditAiMask(layer.id, MaskPurpose.LOCAL)
        editStart = before
        if (openAdjustments && layer.mask != null && !layer.mask.emptyBrush) {
            changeMask { it.copy(purpose = MaskPurpose.LOCAL, enabled = true) }
            maskTool = if (activeTab == EditorTab.BEAUTY) MaskTool.BEAUTY else MaskTool.ADJUST
            maskPreview = MaskPreview.RESULT
        }
    }

    fun addOrEditAiMask(layerId: String, initial: MaskPurpose = MaskPurpose.REVEAL) {
        val layer = aiLayers.firstOrNull { it.id == layerId } ?: return
        if (edit != null) return
        editStart = snapshot()
        val history = MaskEditHistory.start(layer.mask, initial)
        edit = history
        selectedAiLayerId = layerId
        updateLayer(layer.copy(mask = history.current, visible = true, opacity = layer.opacity.takeIf { it > 0f } ?: 1f))
        brushErase = false
        brushTransform = false
        maskTool = MaskTool.SHAPE
        maskPreview = if (history.current.purpose == MaskPurpose.REVEAL) MaskPreview.RESULT else MaskPreview.OVERLAY
        aiMaskEditing = true
    }

    fun finishAiMaskEditing() {
        val before = editStart ?: return
        if (before.aiLayers != aiLayers) pushUndo(before)
        editStart = null
        edit = null
        aiMaskEditing = false
    }

    fun cancelMask() {
        val before = editStart ?: return
        editStart = null
        edit = null
        restore(before)
    }

    fun removeAiMask(layerId: String) {
        val layer = selectedAiLayer?.takeIf { it.id == layerId } ?: return
        updateLayer(layer.copy(mask = null))
        finishAiMaskEditing()
    }

    fun changeMask(transform: (AiMask) -> AiMask) {
        updateMask(selectedAiLayerId ?: return, transform)
        edit = edit?.record(selectedAiMask ?: return)
    }

    fun setAiMaskShape(layerId: String, shape: AiMaskShape) {
        if (layerId != selectedAiLayerId) return
        brushTransform = false
        changeMask { it.copy(shape = shape) }
    }

    fun resetAiMaskBrush(layerId: String) {
        if (layerId == selectedAiLayerId) changeMask {
            it.copy(strokes = emptyList(), centerX = .5f, centerY = .5f, width = .34f, height = .34f)
        }
    }

    fun toggleAiMaskInverted(layerId: String) {
        if (layerId == selectedAiLayerId) changeMask { it.copy(inverted = !it.inverted) }
    }

    fun updateAiMaskLive(layerId: String, transform: (AiMask) -> AiMask) = updateMask(layerId, transform)

    fun addAiMaskBrushPoint(layerId: String, x: Float, y: Float, start: Boolean = false) {
        updateMask(layerId) { it.addBrushPoint(x, y, start, brushErase) }
    }

    fun restoreMaskGesture(before: AiEditSnapshot) { aiLayers = before.layers }

    fun aiEditSnapshot(): AiEditSnapshot = AiEditSnapshot(
        maskEditing = aiMaskEditing,
        layers = aiLayers,
        selectedLayerId = selectedAiLayerId,
        attachments = aiAttachments,
    )

    fun recordAiGesture(before: AiEditSnapshot) {
        if (edit != null) {
            edit = edit?.record(selectedAiMask ?: return)
            return
        }
        if (before.layers == aiLayers && before.selectedLayerId == selectedAiLayerId &&
            before.attachments == aiAttachments
        ) return
        pushUndo(
            EditorSnapshot(
                uri = sourceUri,
                activeTab = activeTab,
                baseBitmap = baseBitmap,
                state = state,
                aiDraftOpen = aiDraftOpen,
                aiMaskEditing = before.maskEditing,
                aiLayers = before.layers,
                selectedAiLayerId = before.selectedLayerId,
                aiAttachments = before.attachments,
            ),
        )
    }

    // The same adjustment panels operate on the document or the current mask transaction.
    internal val adjustmentState: EditorState get() = if (aiMaskEditing) checkNotNull(selectedAiMask).adjustments else state

    internal fun updateAdjustment(next: EditorState) {
        if (aiMaskEditing) changeMask { it.withAdjustments(next) } else updateState(next)
    }

    internal fun previewAdjustment(next: EditorState) {
        if (aiMaskEditing) updateMask(selectedAiLayerId ?: return) { it.withAdjustments(next) } else previewState(next)
    }

    internal fun recordAdjustment(before: EditorState) {
        if (aiMaskEditing) edit = edit?.record(selectedAiMask ?: return) else recordLiveUndo(before)
    }

    /** A discrete edit: records one undo step. */
    fun updateState(newState: EditorState) {
        if (newState == state) return
        pushUndo(snapshot())
        state = newState
    }

    /** Live slider/drag update; call [recordLiveUndo] with the pre-gesture state on release. */
    fun previewState(newState: EditorState) {
        state = newState
    }

    fun recordLiveUndo(before: EditorState) {
        if (before != state) {
            pushUndo(
                EditorSnapshot(
                    uri = sourceUri,
                    activeTab = activeTab,
                    baseBitmap = baseBitmap,
                    state = before,
                    aiDraftOpen = aiDraftOpen,
                    aiMaskEditing = aiMaskEditing,
                    aiLayers = aiLayers,
                    selectedAiLayerId = selectedAiLayerId,
                    aiAttachments = aiAttachments,
                ),
            )
        }
    }

    fun addTextLayer() {
        val layer = com.achooluv.nikonlink.editor.TextLayer(text = "输入文字")
        updateState(state.copy(textLayers = state.textLayers + layer))
        selectedTextId = layer.id
    }

    fun updateSelectedText(transform: (com.achooluv.nikonlink.editor.TextLayer) -> com.achooluv.nikonlink.editor.TextLayer) {
        val id = selectedTextId ?: return
        val updated = state.textLayers.map { if (it.id == id) transform(it) else it }
        updateState(state.copy(textLayers = updated))
    }

    fun updateTextLive(id: String, transform: (com.achooluv.nikonlink.editor.TextLayer) -> com.achooluv.nikonlink.editor.TextLayer) {
        state = state.copy(textLayers = state.textLayers.map { if (it.id == id) transform(it) else it })
    }

    fun removeSelectedText() {
        val id = selectedTextId ?: return
        updateState(state.copy(textLayers = state.textLayers.filterNot { it.id == id }))
        selectedTextId = null
    }

    internal fun history(): EditorHistory {
        edit?.let { return historyOf(it.past, it.current, it.future, ::maskChange) }
        return historyOf(undoStack, snapshot(), redoStack, ::documentChange)
    }

    internal fun jumpToHistory(index: Int) {
        val position = edit?.past?.size ?: undoStack.size
        val remaining = edit?.future?.size ?: redoStack.size
        if (index !in 0..(position + remaining)) return
        if (index < position) repeat(position - index) { undo() }
        else repeat(index - position) { redo() }
    }

    fun undo() {
        edit?.let { history ->
            val next = history.undo()
            edit = next
            if (next.current.emptyBrush) { brushErase = false; brushTransform = false }
            updateMask(selectedAiLayerId ?: return) { next.current }
            return
        }
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack += snapshot()
        restore(previous)
    }

    fun redo() {
        edit?.let { history ->
            val next = history.redo()
            edit = next
            if (next.current.emptyBrush) { brushErase = false; brushTransform = false }
            updateMask(selectedAiLayerId ?: return) { next.current }
            return
        }
        val next = redoStack.removeLastOrNull() ?: return
        undoStack += snapshot()
        restore(next)
    }

    internal fun draft() = EditorDraft(snapshot(), prompt, ratio, resolutionName)

    internal fun loadDraft(draft: EditorDraft) {
        closeDocument()
        restore(draft.document)
        prompt = draft.prompt
        ratio = draft.ratio
        resolutionName = draft.resolution
        presetId = null
    }

    fun closeDocument() {
        undoStack.clear()
        redoStack.clear()
        sourceUri = null
        baseBitmap = null
        state = EditorState()
        selectedTextId = null
        aiDraftOpen = false
        clearAiState()
        activeTab = EditorTab.ADJUST
    }

    internal suspend fun exportToGallery(context: Context, options: ExportOptions): Boolean {
        val document = snapshot()
        return withContext(Dispatchers.Default) {
            val decoded = document.uri?.let { PhotoEngine.decode(context, it, options.maxSide) ?: return@withContext false }
            val base = decoded ?: document.baseBitmap
            val layers = document.aiLayers.map {
                if (it.sourceOriginal && base != null) it.copy(bitmap = base) else it
            }
            val source = if (layers.isEmpty()) base else try {
                AiCanvasRenderer.composite(layers, options.maxSide)
            } catch (e: Throwable) {
                decoded?.recycle()
                throw e
            }
            if (decoded != null && source !== decoded) decoded.recycle()
            if (source == null) return@withContext false
            try {
                val result = PhotoEngine.render(source, document.state)
                try {
                    saveEditorImage(context, result, options, document.uri)
                } finally {
                    if (result !== source) result.recycle()
                }
            } finally {
                if (source !== document.baseBitmap) source.recycle()
            }
        }
    }

    private fun updateMask(layerId: String, transform: (AiMask) -> AiMask) {
        val index = aiLayers.indexOfFirst { it.id == layerId }
        if (index < 0) return
        val layer = aiLayers[index]
        val current = layer.mask ?: return
        val updated = transform(current)
        // Filtered brush samples and unchanged slider values should not trigger
        // a new full-frame preview composite.
        if (updated == current) return
        aiLayers = aiLayers.toMutableList().also { it[index] = layer.copy(mask = updated) }
    }

    private fun clearAiState() {
        edit = null
        editStart = null
        aiLayers = emptyList()
        selectedAiLayerId = null
        aiMaskEditing = false
        aiAttachments = emptyList()
    }

    private fun snapshot(): EditorSnapshot = EditorSnapshot(
        uri = sourceUri,
        activeTab = activeTab,
        baseBitmap = baseBitmap,
        state = state,
        aiDraftOpen = aiDraftOpen,
        aiMaskEditing = aiMaskEditing,
        aiLayers = aiLayers,
        selectedAiLayerId = selectedAiLayerId,
        aiAttachments = aiAttachments,
    )

    private fun restore(snapshot: EditorSnapshot) {
        sourceUri = snapshot.uri
        activeTab = snapshot.activeTab
        baseBitmap = snapshot.baseBitmap
        state = snapshot.state
        aiDraftOpen = snapshot.aiDraftOpen
        aiLayers = snapshot.aiLayers
        selectedAiLayerId = snapshot.selectedAiLayerId
        aiAttachments = snapshot.aiAttachments
        aiMaskEditing = snapshot.aiMaskEditing && snapshot.aiLayers.any {
            it.id == snapshot.selectedAiLayerId && it.mask != null
        }
        selectedTextId = null
    }

    private fun pushUndo(snapshot: EditorSnapshot) {
        undoStack += snapshot
        while (undoStack.size > MAX_HISTORY) undoStack.removeAt(0)
        redoStack.clear()
    }

    private companion object {
        const val PREVIEW_MAX_SIDE = 1440
        const val MAX_HISTORY = 18
    }
}