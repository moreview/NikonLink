@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.achooluv.nikonlink.ui

import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.detectDragGestures
import com.achooluv.nikonlink.editor.MaskPurpose
import com.achooluv.nikonlink.editor.CropSettings
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush as GradientBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.achooluv.nikonlink.NikonLinkRepository
import com.achooluv.nikonlink.ai.AiGenerationMode
import com.achooluv.nikonlink.ai.AiModelChoice
import com.achooluv.nikonlink.ai.AiProvider
import com.achooluv.nikonlink.editor.AiMask
import com.achooluv.nikonlink.editor.AiMaskShape
import com.achooluv.nikonlink.editor.EditorState
import com.achooluv.nikonlink.editor.EditorTab
import com.achooluv.nikonlink.editor.NormalizedMaskPoint
import com.achooluv.nikonlink.editor.PhotoEngine
import com.achooluv.nikonlink.editor.TextLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.conflate
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material3.AlertDialog
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun PhotoEditorScreen(
    repo: NikonLinkRepository,
    session: PhotoEditorSession,
    onOpenAiSettings: () -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val providers by repo.ai.providers.collectAsStateWithLifecycle()
    val selection by repo.ai.selection.collectAsStateWithLifecycle()
    val choices = remember(providers) { repo.ai.modelChoices() }
    val selectedModel = remember(choices, selection) { repo.ai.resolveChoice(selection) }
    val promptPresets = remember { AiPromptPresetStore(context) }

    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }
    var generationJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var generatingSeconds by remember { mutableIntStateOf(0) }
    var previewId by remember { mutableStateOf<String?>(null) }
    var replacingAttachmentId by remember { mutableStateOf<String?>(null) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var canvasReference by remember(session.baseBitmap) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(generating) {
        if (!generating) {
            generatingSeconds = 0
            return@LaunchedEffect
        }
        generatingSeconds = 0
        while (true) {
            delay(1000L)
            generatingSeconds += 1
        }
    }

    fun toast(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    fun attachmentLabel(uri: Uri): String {
        return uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
            ?: "相册图片"
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            loading = true
            scope.launch {
                val ok = session.loadFromUri(context, uri)
                loading = false
                if (ok) aiError = null else toast("图片读取失败，请换一张照片试试")
            }
        }
    }

    val layerPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty() && !session.aiMaskEditing) {
            loading = true
            scope.launch {
                try {
                    // Bound retained pixels for a large multi-pick, without limiting the number of layers.
                    val side = kotlin.math.sqrt(12_000_000.0 / uris.size).toInt().coerceIn(256, 1440)
                    val images = uris.mapNotNull { uri ->
                        val bitmap = PhotoEngine.decode(context, uri, side) ?: return@mapNotNull null
                        AiAttachment(bitmap = bitmap, label = attachmentLabel(uri))
                    }
                    session.insertLayers(images)
                    if (images.size != uris.size) toast("有 " + (uris.size - images.size) + " 张图片未能读取")
                } finally { loading = false }
            }
        }
    }

    val attachmentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val decoded = uris.mapNotNull { uri ->
                    val bitmap = PhotoEngine.decode(context, uri, 1440) ?: return@mapNotNull null
                    AiAttachment(bitmap = bitmap, label = attachmentLabel(uri))
                }
                if (decoded.isEmpty()) {
                    aiError = "附加图片读取失败，请换一张试试"
                } else {
                    aiError = null
                    session.addAiAttachments(decoded)
                }
            }
        }
    }

    val attachmentReplacementPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val targetId = replacingAttachmentId
        replacingAttachmentId = null
        if (uri != null && targetId != null) {
            scope.launch {
                val bitmap = PhotoEngine.decode(context, uri, 1440)
                if (bitmap == null) {
                    toast("替换图片读取失败，请换一张试试")
                } else {
                    aiError = null
                    session.replaceAiAttachment(targetId, bitmap, attachmentLabel(uri))
                }
            }
        }
    }

    var showOpen by remember { mutableStateOf(false) }
    var hasDraft by remember { mutableStateOf(DraftStore.exists(context)) }
    fun pickImage() {
        if (loading || saving || generating) return
        if (hasDraft || session.canUndo) {
            showOpen = true
            return
        }
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun insertAiImage() {
        attachmentPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun replaceAiImage(attachmentId: String) {
        if (generating) return
        replacingAttachmentId = attachmentId
        attachmentReplacementPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    var exportOptions by remember { mutableStateOf(ExportOptions()) }
    var exportSheet by remember { mutableStateOf(false) }
    var pendingBatch by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val batchPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        pendingBatch = uris.distinct()
    }
    if (pendingBatch.isNotEmpty()) {
        AlertDialog(onDismissRequest = { pendingBatch = emptyList() },
            title = { Text("批量导出 " + pendingBatch.size + " 张照片？") },
            text = { Text("只同步调色、滤镜和美颜，保留每张照片自身的构图。不会复制文字、图层和蒙版，也不会覆盖原图。") },
            dismissButton = { TextButton({ pendingBatch = emptyList() }) { Text("取消") } },
            confirmButton = { TextButton({
                val uris = pendingBatch
                val recipe = session.state.copy(crop = CropSettings(), textLayers = emptyList())
                pendingBatch = emptyList()
                saving = true
                scope.launch {
                    var count = 0
                    try {
                        for (uri in uris) {
                            try {
                                val item = PhotoEditorSession()
                                if (item.loadFromUri(context, uri)) {
                                    item.updateState(recipe)
                                    if (item.exportToGallery(context, exportOptions)) count++
                                }
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) { /* report failed items in the final total */ }
                        }
                    } catch (_: OutOfMemoryError) { toast("内存不足，已停止批量导出") }
                    finally { saving = false; toast("成功导出 " + count + " / " + uris.size + " 张") }
                }
            }) { Text("导出副本") } },
        )
    }
    if (showOpen) AlertDialog(onDismissRequest = { showOpen = false },
        title = { Text("打开作品") },
        text = {
            Column {
                if (session.canUndo) Text("打开其他作品会替换当前编辑历史，请先保存。", fontSize = 13.sp)
                if (hasDraft) {
                    TextButton({
                        showOpen = false
                        loading = true
                        scope.launch {
                            try { session.loadDraft(DraftStore.load(context)); aiError = null }
                            catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (e: Exception) { toast(e.message ?: "草稿读取失败") }
                            catch (_: OutOfMemoryError) { toast("内存不足，无法打开草稿") }
                            finally { loading = false }
                        }
                    }) { Text("继续上次草稿") }
                    var confirmDelete by remember { mutableStateOf(false) }
                    TextButton({
                        if (confirmDelete) { DraftStore.delete(context); hasDraft = false; showOpen = false }
                        else confirmDelete = true
                    }) { Text(if (confirmDelete) "再点一次删除草稿" else "删除草稿", color = Ember) }
                }
            }
        },
        dismissButton = { TextButton({ showOpen = false }) { Text("取消") } },
        confirmButton = { TextButton({
            showOpen = false
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }) { Text("从相册打开") } },
    )
    fun saveImage() {
        if (saving || loading) return
        saving = true
        scope.launch {
            try {
                val ok = session.exportToGallery(context, exportOptions)
                toast(if (ok) "已保存到相册 Pictures/NikonLink" else "保存失败，请检查原图和存储空间")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: OutOfMemoryError) {
                toast("内存不足，请选择较小尺寸再导出")
            } catch (e: Exception) {
                toast(e.message ?: "保存失败")
            } finally { saving = false }
        }
    }

    fun generate(mode: AiGenerationMode, prompt: String, size: String) {
        val choice = selectedModel
        if (choice == null) {
            aiError = "请先选择可用模型"
            return
        }
        if (generating || saving || session.aiMaskEditing) return
        val redraw = session.redrawMask
        val attachments = session.aiAttachments
        val inputLayers = session.aiLayers
        val inputRecipe = session.state
        if (redraw?.emptyBrush == true) {
            aiError = "先绘制重绘区域"
            return
        }
        if (mode == AiGenerationMode.IMAGE_TO_IMAGE && redraw == null && attachments.isEmpty()) return
        if (choice.fixedKeyId != null && choice.fixedKeyId !in choice.model.keyIds) {
            aiError = "固定 Key 已失效，请重新选择服务商或 Key"
            return
        }
        generating = true
        aiError = null
        generationJob = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val sources = withContext(Dispatchers.Default) {
                    if (redraw != null) {
                        val composite = requireNotNull(AiCanvasRenderer.composite(inputLayers, 2048)) { "请先显示需要重绘的图层" }
                        listOf(composite) + attachments.filterNot { item -> item.canvas || inputLayers.any { it.bitmap === item.bitmap } }.map { it.bitmap }
                    } else attachments.map { ref ->
                        if (ref.canvas) {
                            val combined = requireNotNull(AiCanvasRenderer.composite(inputLayers, 2048)) { "画布已隐藏，请显示图层或移除画布参考图" }
                            PhotoEngine.render(combined, inputRecipe)
                        } else ref.bitmap
                    }
                }
                val maskPng = if (redraw != null && choice.provider.imageProtocol == com.achooluv.nikonlink.ai.AiImageProtocol.OPENAI_IMAGES) {
                    withContext(Dispatchers.Default) {
                        val input = sources.first()
                        val alpha = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
                        try {
                            AiCanvasRenderer.rasterize(alpha, redraw, transparentSelection = true)
                            val data = java.io.ByteArrayOutputStream()
                            check(alpha.compress(Bitmap.CompressFormat.PNG, 100, data)) { "蒙版编码失败" }
                            data.toByteArray()
                        } finally { alpha.recycle() }
                    }
                } else null
                val result = repo.ai.generate(
                    providerId = choice.provider.id,
                    modelId = choice.model.id,
                    mode = mode,
                    prompt = prompt,
                    source = sources.firstOrNull(),
                    size = size,
                    extraSources = sources.drop(1),
                    fixedKeyId = choice.fixedKeyId,
                    maskPng = maskPng,
                )
                result.onSuccess { generated ->
                    if (session.aiMaskEditing) session.finishAiMaskEditing()
                    session.addAiGeneratedLayer(generated.bitmap, generated.modelId, redraw)
                    toast("已生成 · ${generated.providerName} · ${generated.modelId}")
                }.onFailure { error ->
                    aiError = error.message ?: "生成失败，请稍后重试"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                aiError = e.message ?: "图片处理失败"
            } catch (_: OutOfMemoryError) {
                aiError = "内存不足，请减少参考图或降低分辨率"
            } finally {
                if (generationJob == coroutineContext[kotlinx.coroutines.Job]) generating = false
            }
        }
        generationJob?.start()
    }

    fun selectEditorTab(target: EditorTab) {
        if (saving || generating || session.aiMaskEditing) return
        if (target != EditorTab.AI && !session.canExport) {
            toast("请至少显示一个图层")
            return
        }
        session.switchTab(target)
        session.prepareAiStudio()
    }

    LaunchedEffect(session.activeTab, session.baseBitmap, session.aiLayers.isEmpty()) {
        session.prepareAiStudio()
    }
    if (exportSheet) EditorExportSheet(exportOptions, session.sourceUri != null, hasDraft, { exportSheet = false },
        draft = {
            val draft = session.draft()
            exportSheet = false
            saving = true
            scope.launch {
                try {
                    DraftStore.save(context, draft)
                    hasDraft = true
                    toast("已保存本机草稿，请保留原图")
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { toast("草稿保存失败，请检查存储空间") }
                finally { saving = false }
            }
        },
        batch = {
            exportOptions = it
            exportSheet = false
            batchPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
    ) {
        exportOptions = it
        exportSheet = false
        saveImage()
    }

    val preview = previewId?.let { id -> session.aiAttachments.firstOrNull { it.id == id } }?.let { ref ->
        if (ref.canvas && canvasReference != null) ref.copy(bitmap = canvasReference!!) else ref
    }
    fun handleBack() {
        if (preview != null) {
            previewId = null
        } else if (session.aiMaskEditing) {
            session.cancelMask()
        } else if (!saving && !generating && !loading) {
            onExit()
        }
    }

    BackHandler(onBack = ::handleBack)

    if (loading) {
        EditorLoading()
    } else Box(Modifier.fillMaxSize()) {
        EditorWorkspace(
            modifier = if (preview == null) Modifier else Modifier.clearAndSetSemantics { },
            session = session,
            saving = saving,
            generating = generating,
            generatingSeconds = generatingSeconds,
            aiError = aiError,
            providers = providers,
            choices = choices,
            selectedModel = selectedModel,
            promptPresets = promptPresets,
            onExit = ::handleBack,
            onOpen = ::pickImage,
            onSave = { exportSheet = true },
            onSelectModel = { repo.ai.selectModel(it.provider.id, it.model.id, it.fixedKeyId) },
            onCancelGeneration = {
                generationJob?.cancel()
                generationJob = null
                generating = false
                aiError = "已停止等待，服务商仍可能继续处理本次请求"
            },
            onGenerate = ::generate,
            onInsertAiImage = ::insertAiImage,
            onAddLayers = {
                focusManager.clearFocus(force = true)
                layerPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onPreviewAiAttachment = { id, bitmap ->
                canvasReference = bitmap
                focusManager.clearFocus(force = true)
                previewId = id
            },
            onRemoveAiAttachment = { attachmentId -> session.removeAiAttachment(attachmentId) },
            onSelectTab = ::selectEditorTab,
            onOpenSettings = onOpenAiSettings,
        )
        if (preview != null) {
            AiAttachmentViewer(
                attachment = preview,
                generating = generating,
                onClose = { previewId = null },
                onReplace = { replaceAiImage(preview.id) },
                onInsert = if (preview.canvas) null else ({ session.insertLayer(preview); previewId = null }),
                onDelete = {
                    previewId = null
                    session.removeAiAttachment(preview.id)
                },
            )
        }
    }
}

@Composable
private fun AiAttachmentViewer(
    attachment: AiAttachment,
    generating: Boolean,
    onClose: () -> Unit,
    onReplace: () -> Unit,
    onInsert: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val window = (LocalContext.current as? Activity)?.window
    val view = LocalView.current
    DisposableEffect(window, view) {
        val bars = WindowInsetsCompat.Type.systemBars()
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousBehavior = controller?.systemBarsBehavior
        val insets = ViewCompat.getRootWindowInsets(view)
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(bars)
        onDispose {
            if (controller != null && previousBehavior != null) {
                controller.systemBarsBehavior = previousBehavior
                if (insets?.isVisible(WindowInsetsCompat.Type.statusBars()) != false) {
                    controller.show(WindowInsetsCompat.Type.statusBars())
                }
                if (insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) != false) {
                    controller.show(WindowInsetsCompat.Type.navigationBars())
                }
            }
        }
    }

    val bitmap = attachment.bitmap
    var controlsVisible by remember(bitmap) { mutableStateOf(true) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val fit = min(width / bitmap.width, height / bitmap.height)
        var zoom by remember(bitmap, width, height) { mutableFloatStateOf(1f) }
        var pan by remember(bitmap, width, height) { mutableStateOf(Offset.Zero) }

        // Keep the point between the fingers stationary and clamp to the fitted image.
        fun transform(focus: Offset, delta: Offset, scale: Float) {
            val next = (zoom * scale).coerceIn(1f, 5f)
            val pivot = focus - Offset(width / 2f, height / 2f)
            val target = pivot + (pan - pivot) * (next / zoom) + delta
            val limitX = max(0f, (bitmap.width * fit * next - width) / 2f)
            val limitY = max(0f, (bitmap.height * fit * next - height) / 2f)
            pan = Offset(target.x.coerceIn(-limitX, limitX), target.y.coerceIn(-limitY, limitY))
            zoom = next
        }

        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = attachment.label,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
                .pointerInput(bitmap, width, height) {
                    detectTapGestures(
                        onTap = { controlsVisible = !controlsVisible },
                        onDoubleTap = { point ->
                            if (zoom > 1f) {
                                zoom = 1f
                                pan = Offset.Zero
                            } else transform(point, Offset.Zero, 2.5f)
                        },
                    )
                }
                .pointerInput(bitmap, width, height) {
                    detectTransformGestures { focus, delta, scale, _ -> transform(focus, delta, scale) }
                }
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = pan.x
                    translationY = pan.y
                },
        )
        if (controlsVisible) {
            Row(
                Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ViewerAction(Icons.Rounded.Close, "关闭预览", onClick = onClose)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    onInsert?.let { ViewerAction(Icons.Rounded.Layers, "添加为图层", !generating, it) }
                    ViewerAction(Icons.Rounded.SwapHoriz, "替换参考图", !generating, onReplace)
                    ViewerAction(Icons.Rounded.DeleteOutline, "删除参考图", !generating, onDelete)
                }
            }
        }
    }
}

@Composable
private fun ViewerAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(
            icon, contentDescription = label,
            tint = Color.White.copy(alpha = if (enabled) 0.66f else 0.25f),
            modifier = Modifier.size(36.dp).background(Color.Black.copy(alpha = 0.25f), CircleShape).padding(8.dp),
        )
    }
}

@Composable
private fun EditorLoading() {
    Box(Modifier.fillMaxSize().background(Ink), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = NikonYellow)
            Spacer(Modifier.height(12.dp))
            Text("正在准备高画质预览…", color = PaperDim, fontSize = 12.sp)
        }
    }
}

@Composable
private fun EditorWorkspace(
    modifier: Modifier,
    session: PhotoEditorSession,
    saving: Boolean,
    generating: Boolean,
    generatingSeconds: Int,
    aiError: String?,
    providers: List<AiProvider>,
    choices: List<AiModelChoice>,
    selectedModel: AiModelChoice?,
    promptPresets: AiPromptPresetStore,
    onExit: () -> Unit,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    onSelectModel: (AiModelChoice) -> Unit,
    onCancelGeneration: () -> Unit,
    onGenerate: (AiGenerationMode, String, String) -> Unit,
    onInsertAiImage: () -> Unit,
    onAddLayers: () -> Unit,
    onPreviewAiAttachment: (String, Bitmap?) -> Unit,
    onRemoveAiAttachment: (String) -> Unit,
    onSelectTab: (EditorTab) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val layers = session.aiLayers
    val base = session.baseBitmap ?: layers.firstOrNull()?.bitmap
    val editing = session.aiMaskEditing
    val renderDispatcher = remember { Dispatchers.Default.limitedParallelism(1) }
    val buffers = remember(base, editing) { AiCanvasRenderer.Buffers() }
    val overlay = session.selectedAiLayerId.takeIf { editing && session.maskPreview != MaskPreview.RESULT }
    val alphaOnly = editing && session.maskPreview == MaskPreview.ALPHA
    val adjustingMask = editing && session.activeMaskTool != MaskTool.SHAPE
    val recipe = when {
        // Match global color during local adjustments, in uncropped mask coordinates.
        adjustingMask && overlay == null -> session.state.copy(crop = CropSettings(), textLayers = emptyList())
        editing -> EditorState()
        session.activeTab == EditorTab.CROP -> session.state.copy(
            textLayers = emptyList(), crop = session.state.crop.copy(aspect = com.achooluv.nikonlink.editor.AspectPreset.FREE, frame = null),
        )
        session.activeTab == EditorTab.TEXT -> session.state.copy(textLayers = emptyList())
        else -> session.state
    }
    var merged by remember(base, editing) { mutableStateOf<Bitmap?>(base) }
    LaunchedEffect(base, editing, overlay, alphaOnly) {
        snapshotFlow { session.aiLayers }.conflate().collect { current ->
            merged = if (current.isEmpty()) base else withContext(renderDispatcher) {
                AiCanvasRenderer.composite(current, if (editing) 960 else 1440, buffers, overlay, alphaOnly)
            }
        }
    }
    var preview by remember(base, editing) { mutableStateOf<Bitmap?>(base) }
    val latestRecipe by rememberUpdatedState(recipe)
    LaunchedEffect(base, editing) {
        snapshotFlow { merged to latestRecipe }.conflate().collect { (input, state) ->
            preview = if (input == null || state.isIdentity()) input else withContext(renderDispatcher) {
                PhotoEngine.render(input, state)
            }
        }
    }
    var showOriginal by remember { mutableStateOf(false) }
    val hasCanvas = session.hasCanvas

    val panelMaxHeight = if (editing) 292.dp else when (session.activeTab) {
        EditorTab.AI -> 348.dp
        EditorTab.TEXT -> 242.dp
        EditorTab.CROP -> 228.dp
        else -> 208.dp
    }
    val stagePreview = if (!session.canExport) null else if (editing && recipe.isIdentity()) merged else preview
    val stageOriginal = if (session.activeTab == EditorTab.AI) {
        session.aiLayers.firstOrNull { it.role == AiLayerRole.CANVAS }?.bitmap ?: session.aiAttachment ?: base
    } else {
        base
    }

    Column(
        modifier
            .fillMaxSize()
            .background(Ink)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        EditorTopBar(
            mask = editing,
            hasCanvas = session.canExport,
            session = session,
            saving = saving,
            generating = generating,
            onClose = onExit,
            onOpen = onOpen,
            onSave = if (editing) session::finishAiMaskEditing else onSave,
        )

        EditorCanvas(
            busy = generating || saving,
            onAddLayers = onAddLayers,
            preview = stagePreview,
            original = stageOriginal,
            showOriginal = showOriginal,
            onShowOriginalChange = { showOriginal = it },
            activeTab = session.activeTab,
            session = session,
            onOpen = onOpen,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 5.dp),
        )

        if (hasCanvas || session.activeTab == EditorTab.AI) Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = panelMaxHeight),
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            color = InkRaised,
            border = BorderStroke(1.dp, InkLine),
        ) {
            if (editing) AiMaskEditorPanel(session) else when (session.activeTab) {
                EditorTab.ADJUST -> AdjustPanel(session)
                EditorTab.FILTER -> FilterPanel(session, merged)
                EditorTab.BEAUTY -> BeautyPanel(session)
                EditorTab.CROP -> CropPanel(session)
                EditorTab.TEXT -> TextPanel(session)
                EditorTab.AI -> {
                    AiCreatePanel(
                        session = session,
                        providers = providers,
                        choices = choices,
                        selected = selectedModel,
                        generating = generating,
                        generatingSeconds = generatingSeconds,
                        error = aiError,
                        attachments = session.aiAttachments.map { if (it.canvas && stagePreview != null) it.copy(bitmap = stagePreview) else it },
                        promptPresets = promptPresets,
                        onSelectModel = onSelectModel,
                        onCancelGeneration = onCancelGeneration,
                        onGenerate = onGenerate,
                        onInsertImage = onInsertAiImage,
                        onPreviewAttachment = { id -> onPreviewAiAttachment(id, preview) },
                        onRemoveAttachment = onRemoveAiAttachment,
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        }

        if (!editing) EditorTabBar(
            activeTab = session.activeTab,
            hasCanvas = hasCanvas,
            onSelect = onSelectTab,
        )
    }
}

@Composable
private fun EditorTopBar(
    mask: Boolean,
    hasCanvas: Boolean,
    session: PhotoEditorSession,
    saving: Boolean,
    generating: Boolean,
    onClose: () -> Unit,
    onOpen: () -> Unit,
    onSave: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .padding(start = 4.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
            Icon(if (mask) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = if (mask) "取消编辑" else "返回", tint = Paper)
        }
        Text(
            if (mask) "蒙版" else "修图",
            color = Paper,
            fontSize = 26.sp,
            letterSpacing = (-0.3).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        EditorHistoryButton(session, enabled = !saving && !generating)
        if (!mask) IconButton(
            onClick = onOpen,
            enabled = !saving && !generating,
            modifier = Modifier.size(42.dp),
        ) {
            Icon(
                Icons.Rounded.FolderOpen,
                contentDescription = "打开图片",
                tint = if (saving || generating) PaperDim.copy(alpha = 0.35f) else Paper,
            )
        }
        Spacer(Modifier.width(2.dp))
        Button(
            onClick = onSave,
            enabled = hasCanvas && !saving && !generating,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = NikonYellow,
                contentColor = Color(0xFF161200),
                disabledContainerColor = InkRaised,
                disabledContentColor = PaperDim.copy(alpha = 0.55f),
            ),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 13.dp),
            modifier = Modifier.height(38.dp),
        ) {
            if (saving) {
                CircularProgressIndicator(
                    color = Color(0xFF161200),
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(15.dp),
                )
            } else {
                Text(if (mask) "完成" else "保存", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun EditorHistoryButton(session: PhotoEditorSession, enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }, enabled = enabled, modifier = Modifier.size(42.dp)) {
            Icon(Icons.Rounded.History, if (session.aiMaskEditing) "蒙版历史" else "修图历史",
                tint = if (open) NikonYellow else if (enabled) Paper else PaperDim)
        }
        DropdownMenu(open && enabled, { open = false }, Modifier.width(228.dp).background(InkRaised)) {
            Row(Modifier.fillMaxWidth()) {
                TextButton({ session.undo() }, enabled = session.canUndo, modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.size(18.dp))
                    Text(" 撤销")
                }
                TextButton({ session.redo() }, enabled = session.canRedo, modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Rounded.Redo, null, Modifier.size(18.dp))
                    Text(" 重做")
                }
            }
            HorizontalDivider(color = InkLine)
            val history = session.history()
            val scroll = rememberScrollState()
            val rowHeight = with(LocalDensity.current) { 42.dp.roundToPx() }
            LaunchedEffect(history.current) {
                scroll.scrollTo((history.labels.lastIndex - history.current - 2).coerceAtLeast(0) * rowHeight)
            }
            Column(Modifier.heightIn(max = 252.dp).verticalScroll(scroll)) {
                for (index in history.labels.indices.reversed()) {
                    val current = index == history.current
                    val color = if (current) NikonYellow else if (index > history.current) PaperDim else Paper
                    Row(Modifier.fillMaxWidth().height(42.dp)
                        .background(if (current) NikonYellow.copy(alpha = .1f) else Color.Transparent)
                        .clickable { session.jumpToHistory(index); open = false }.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(index.toString(), Modifier.width(28.dp), color = color, fontSize = 11.sp)
                        Text(history.labels[index], Modifier.weight(1f), color = color, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (current) Text("当前", color = NikonYellow, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorTabBar(
    activeTab: EditorTab,
    hasCanvas: Boolean,
    onSelect: (EditorTab) -> Unit,
) {
    Surface(
        color = InkRaised,
        border = BorderStroke(1.dp, InkLine),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(61.dp)
                .padding(horizontal = 3.dp),
        ) {
            EditorTab.entries.forEach { tab ->
                val selected = tab == activeTab
                val enabled = hasCanvas || tab == EditorTab.AI
                Box(
                    Modifier
                        .weight(1f)
                        .height(61.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = enabled) { onSelect(tab) },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) NikonYellow.copy(alpha = 0.16f) else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = editorTabIcon(tab),
                                contentDescription = tab.label,
                                tint = when {
                                    !enabled -> PaperDim.copy(alpha = 0.3f)
                                    selected -> NikonYellow
                                    else -> PaperDim
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            tab.label,
                            color = when {
                                !enabled -> PaperDim.copy(alpha = 0.3f)
                                selected -> NikonYellow
                                else -> PaperDim
                            },
                            fontSize = 9.6.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private fun editorTabIcon(tab: EditorTab): ImageVector = when (tab) {
    EditorTab.ADJUST -> Icons.Rounded.Tune
    EditorTab.FILTER -> Icons.Rounded.PhotoFilter
    EditorTab.BEAUTY -> Icons.Rounded.Face
    EditorTab.CROP -> Icons.Rounded.Crop
    EditorTab.TEXT -> Icons.Rounded.TextFields
    EditorTab.AI -> Icons.Rounded.AutoAwesome
}

@Composable
private fun EditorCanvas(
    onAddLayers: () -> Unit,
    busy: Boolean,
    preview: Bitmap?,
    original: Bitmap?,
    showOriginal: Boolean,
    onShowOriginalChange: (Boolean) -> Unit,
    activeTab: EditorTab,
    session: PhotoEditorSession,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isAiTab = activeTab == EditorTab.AI
    val visible = if (showOriginal) original ?: preview else preview
    val density = LocalDensity.current
    val hasAiLayers = session.aiLayers.isNotEmpty()
    val layerTools = activeTab != EditorTab.CROP && activeTab != EditorTab.TEXT
    val selectedAiLayer = session.selectedAiLayer
    val editingMask = session.aiMaskEditing && selectedAiLayer?.mask != null

    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                GradientBrush.linearGradient(
                    listOf(Color(0xFF151517), Color(0xFF080809)),
                ),
            )
            .border(1.dp, InkLine, RoundedCornerShape(18.dp)),
    ) {
        if (visible == null) {
            val allHidden = hasAiLayers && !session.canExport
            Column(
                Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(17.dp))
                        .background(NikonYellow.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isAiTab) Icons.Rounded.AutoAwesome else Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        tint = NikonYellow,
                        modifier = Modifier.size(25.dp),
                    )
                }
                Spacer(Modifier.height(11.dp))
                Text(
                    when {
                        allHidden -> "图层均已隐藏"
                        hasAiLayers -> "正在合成图层…"
                        isAiTab -> "一块空白 AI 画布"
                        else -> "打开照片开始修图"
                    },
                    color = Paper,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    when {
                        allHidden -> "点击右下角「图层」重新显示需要的图层。"
                        hasAiLayers -> "预览生成后会实时显示在画布上。"
                        isAiTab -> "在下方输入描述，或直接选择模型开始文生图。"
                        else -> "从相册选择一张照片，即可开始调整、滤镜与构图。"
                    },
                    color = PaperDim,
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp,
                    textAlign = TextAlign.Center,
                )
                if (!isAiTab && !hasAiLayers) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onOpen) {
                        Text("打开图片", color = NikonYellow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (layerTools && (hasAiLayers || isAiTab) && !editingMask && !busy) {
                AiLayerChrome(
                    onAddLayers = onAddLayers,
                    session = session,
                    showCompare = !editingMask && original != null,
                    isComparing = showOriginal,
                    onShowOriginalChange = onShowOriginalChange,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp),
                )
            }
            return@BoxWithConstraints
        }

        val imageRatio = visible.width.toFloat() / visible.height.coerceAtLeast(1).toFloat()
        val viewportRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else imageRatio
        val displayWidth: Dp
        val displayHeight: Dp
        if (imageRatio > viewportRatio) {
            displayWidth = maxWidth
            displayHeight = maxWidth / imageRatio
        } else {
            displayHeight = maxHeight
            displayWidth = maxHeight * imageRatio
        }
        val imageWidthPx = with(density) { displayWidth.toPx() }.coerceAtLeast(1f)
        val imageHeightPx = with(density) { displayHeight.toPx() }.coerceAtLeast(1f)
        val sizeKey = visible.width to visible.height
        var zoom by remember(original, sizeKey, activeTab) { mutableFloatStateOf(1f) }
        var pan by remember(original, sizeKey, activeTab) { mutableStateOf(Offset.Zero) }
        val transformModifier = if (editingMask) {
            Modifier.pointerInput(imageWidthPx, imageHeightPx) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed && it.previousPressed } >= 2) {
                            val next = (zoom * event.calculateZoom()).coerceIn(1f, 12f)
                            val pivot = event.calculateCentroid(false) - Offset(size.width / 2f, size.height / 2f)
                            val translated = pivot + (pan - pivot) * (next / zoom) + event.calculatePan()
                            val mx = imageWidthPx * (next - 1f) / 2f
                            val my = imageHeightPx * (next - 1f) / 2f
                            pan = Offset(translated.x.coerceIn(-mx, mx), translated.y.coerceIn(-my, my))
                            zoom = next
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
        } else if (activeTab != EditorTab.TEXT && activeTab != EditorTab.CROP) {
            Modifier.pointerInput(activeTab, sizeKey, imageWidthPx, imageHeightPx) {
                detectTransformGestures { centroid, panChange, zoomChange, _ ->
                    val nextZoom = (zoom * zoomChange).coerceIn(1f, 12f)
                    val maxX = imageWidthPx * (nextZoom - 1f) / 2f
                    val maxY = imageHeightPx * (nextZoom - 1f) / 2f
                    val pivot = centroid - Offset(size.width / 2f, size.height / 2f)
                    val nextPan = pivot + (pan - pivot) * (nextZoom / zoom) + panChange
                    zoom = nextZoom
                    pan = Offset(nextPan.x.coerceIn(-maxX, maxX), nextPan.y.coerceIn(-maxY, maxY))
                }
            }
        } else Modifier

        Box(
            Modifier
                .fillMaxSize()
                .then(transformModifier),
        ) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(displayWidth, displayHeight)
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.x
                        translationY = pan.y
                    },
            ) {
                if (!showOriginal && visible.hasAlpha() && session.aiLayers.any {
                        it.opacity < 1f || it.mask?.purpose == MaskPurpose.REVEAL || it.scale != 1f ||
                            it.angle != 0f || it.dx != 0f || it.dy != 0f
                    }) TransparencyGrid()
                Image(
                    bitmap = visible.asImageBitmap(),
                    contentDescription = "修图画布",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )

                if (activeTab == EditorTab.CROP && !showOriginal) CropOverlay(session, visible.width, visible.height)

                if (activeTab == EditorTab.TEXT && !showOriginal) {
                    session.state.textLayers.forEach { layer ->
                        val selected = layer.id == session.selectedTextId
                        val fontSize = with(density) { (min(imageWidthPx, imageHeightPx) * layer.size).toSp() }
                        val fontFamily = when (layer.font) {
                            com.achooluv.nikonlink.editor.TextFont.SANS -> FontFamily.SansSerif
                            com.achooluv.nikonlink.editor.TextFont.SERIF -> FontFamily.Serif
                            com.achooluv.nikonlink.editor.TextFont.MONO -> FontFamily.Monospace
                        }
                        val dragModifier = Modifier.pointerInput(layer.id, imageWidthPx, imageHeightPx) {
                            awaitEachGesture {
                                awaitFirstDown()
                                val before = session.state
                                session.selectedTextId = layer.id
                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.none { it.pressed }) break
                                    val movement = event.calculatePan()
                                    val scale = event.calculateZoom()
                                    val rotation = event.calculateRotation()
                                    session.updateTextLive(layer.id) { current ->
                                        current.copy(
                                            x = (current.x + movement.x / imageWidthPx).coerceIn(.02f, .98f),
                                            y = (current.y + movement.y / imageHeightPx).coerceIn(.02f, .98f),
                                            size = (current.size * scale).coerceIn(.03f, .24f),
                                            angle = (current.angle + rotation) % 360f,
                                        )
                                    }
                                    event.changes.forEach { it.consume() }
                                } while (event.changes.any { it.pressed })
                                session.recordLiveUndo(before)
                            }
                        }

                        Box(
                            Modifier
                                .offset {
                                    IntOffset(
                                        (layer.x * imageWidthPx).roundToInt(),
                                        (layer.y * imageHeightPx).roundToInt(),
                                    )
                                }
                                .graphicsLayer {
                                    translationX = -size.width / 2f
                                    translationY = -size.height / 2f
                                }
                                .then(dragModifier)
                                .graphicsLayer { rotationZ = layer.angle }
                                .border(
                                    width = 1.dp,
                                    color = if (selected) NikonYellow else Color.Transparent,
                                    shape = RoundedCornerShape(5.dp),
                                )
                                .padding(2.dp),
                        ) {
                            Text(
                                text = layer.text.ifEmpty { " " },
                                softWrap = false,
                                overflow = TextOverflow.Visible,
                                color = Color(layer.color),
                                fontSize = fontSize,
                                fontFamily = fontFamily,
                                fontWeight = if (layer.bold) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                style = TextStyle(
                                    shadow = if (layer.shadow) {
                                        Shadow(
                                            color = Color.Black.copy(alpha = 0.62f),
                                            offset = Offset(2.5f, 3.5f),
                                            blurRadius = 8f,
                                        )
                                    } else {
                                        null
                                    },
                                ),
                                modifier = Modifier.widthIn(max = displayWidth),
                            )
                            if (selected) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .size(8.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(NikonYellow),
                                )
                            }
                        }
                    }
                }

                if (editingMask && session.activeMaskTool == MaskTool.SHAPE && selectedAiLayer?.mask != null && !showOriginal) {
                    AiMaskOverlay(
                        mask = selectedAiLayer.mask,
                        layerId = selectedAiLayer.id,
                        session = session,
                        imageWidthPx = imageWidthPx,
                        imageHeightPx = imageHeightPx,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        if (showOriginal) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp),
                shape = RoundedCornerShape(999.dp),
                color = Color(0xCC101012),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
            ) {
                Text(
                    "原图对比",
                    color = Paper,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        if (editingMask && session.painting && selectedAiLayer?.mask != null) {
            selectedAiLayer.mask.strokes.lastOrNull()?.points?.lastOrNull()?.let { tip ->
                val leftSide = (tip.x - .5f) * imageWidthPx * zoom + pan.x < 0f
                val src = visible.asImageBitmap()
                Canvas(Modifier.align(if (leftSide) Alignment.TopEnd else Alignment.TopStart)
                    .padding(10.dp).size(92.dp).clip(CircleShape).background(Ink)) {
                    val side = (min(src.width, src.height) / (4f * zoom)).roundToInt().coerceAtLeast(1)
                    val sx = (tip.x * src.width).roundToInt() - side / 2
                    val sy = (tip.y * src.height).roundToInt() - side / 2
                    val factor = size.width / side
                    val origin = IntOffset((-sx * factor).roundToInt(), (-sy * factor).roundToInt())
                    drawImage(src, dstOffset = origin, dstSize = androidx.compose.ui.unit.IntSize(
                        (src.width * factor).roundToInt(), (src.height * factor).roundToInt()))
                    drawCircle(Color.White, size.width / 2, style = Stroke(2.dp.toPx()))
                    drawCircle(NikonYellow, 4.dp.toPx(), style = Stroke(1.dp.toPx()))
                }
            }
        }
        if (!editingMask && activeTab == EditorTab.ADJUST) Histogram(visible, Modifier.align(Alignment.TopStart).padding(8.dp))
        if (zoom > 1.01f && !session.painting) {
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .height(36.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xDD101012))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${(zoom * 100f).roundToInt()}%",
                    color = Paper,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 11.dp, end = 7.dp),
                )
                Box(
                    Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            zoom = 1f
                            pan = Offset.Zero
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("复位", color = NikonYellow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (layerTools && !editingMask && !busy) {
            AiLayerChrome(
                onAddLayers = onAddLayers,
                session = session,
                showCompare = !editingMask && original != null,
                isComparing = showOriginal,
                onShowOriginalChange = onShowOriginalChange,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp),
            )
        } else if (!editingMask && original != null) {
            CompareOriginalButton(
                onShowOriginalChange = onShowOriginalChange,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
            )
        }
    }
}

// Draw behind the fitted image only. The checkerboard never enters exports or AI requests.
@Composable
private fun TransparencyGrid() {
    Canvas(Modifier.fillMaxSize().clipToBounds().background(Color(0xFF252528))) {
        val cell = 12.dp.toPx()
        for (row in 0..(size.height / cell).toInt()) {
            for (col in (row % 2)..(size.width / cell).toInt() step 2) {
                drawRect(Color(0xFF353539), Offset(col * cell, row * cell), Size(cell, cell))
            }
        }
    }
}

@Composable
private fun AiLayerChrome(
    onAddLayers: () -> Unit,
    session: PhotoEditorSession,
    showCompare: Boolean,
    isComparing: Boolean,
    onShowOriginalChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(true) }
    LaunchedEffect(expanded, isComparing) {
        revealed = true
        if (!expanded && !isComparing) { delay(2200); revealed = false }
    }
    val selected = session.selectedAiLayer
    val currentOnShowOriginalChange by rememberUpdatedState(onShowOriginalChange)

    BackHandler(enabled = expanded) { expanded = false }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
    ) {
        if (expanded && !session.aiMaskEditing) {
            AiLayerPanel(session, onAddLayers, Modifier.weight(1f, fill = false))
            Spacer(Modifier.height(6.dp))
        }
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color(0xCC101012),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
            tonalElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier.padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showCompare) {
                    AiCanvasToggleIcon(
                        revealed = revealed,
                        icon = Icons.Rounded.Compare,
                        contentDescription = if (isComparing) "正在对比原图" else "按住对比原图",
                        selected = isComparing,
                        modifier = Modifier.pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    currentOnShowOriginalChange(true)
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        currentOnShowOriginalChange(false)
                                    }
                                },
                            )
                        },
                    )
                }
                AiCanvasToggleIcon(
                    revealed = revealed,
                    icon = Icons.Rounded.Layers,
                    contentDescription = "图层 ${session.aiLayers.size}",
                    selected = expanded && !session.aiMaskEditing,
                    enabled = !session.aiMaskEditing,
                    onClick = { session.ensureCanvas(); expanded = !expanded },
                )
                if (session.hasCanvas) {
                    AiCanvasToggleIcon(
                        revealed = revealed,
                        icon = Icons.Rounded.Brush,
                        contentDescription = when {
                            session.aiMaskEditing -> "退出蒙版编辑"
                            selected?.mask == null -> "添加蒙版"
                            else -> "编辑蒙版"
                        },
                        selected = session.aiMaskEditing,
                        onClick = {
                            expanded = false
                            if (session.aiMaskEditing) {
                                session.finishAiMaskEditing()
                            } else if (session.activeTab == EditorTab.ADJUST || session.activeTab == EditorTab.BEAUTY) {
                                session.editLocalMask()
                            } else {
                                session.ensureCanvas()
                                session.selectedAiLayer?.let { session.addOrEditAiMask(it.id) }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AiCanvasToggleIcon(
    revealed: Boolean,
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val alpha by androidx.compose.animation.core.animateFloatAsState(
        if (selected) 1f else if (revealed) .85f else .2f, label = "画布控件",
    )
    Box(
        modifier = modifier
            .size(44.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(if (selected) NikonYellow else Color.Transparent)
            .then(
                if (onClick != null) {
                    Modifier.clickable(enabled = enabled, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                selected -> Color(0xFF161200)
                enabled -> Paper
                else -> PaperDim
            },
            modifier = Modifier.size(21.dp),
        )
    }
}

@Composable
private fun CompareOriginalButton(
    onShowOriginalChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnShowOriginalChange by rememberUpdatedState(onShowOriginalChange)
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xCC101012))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        currentOnShowOriginalChange(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            currentOnShowOriginalChange(false)
                        }
                    },
                )
            }
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("按住对比原图", color = Paper, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AiLayerPanel(session: PhotoEditorSession, onAddLayers: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .widthIn(max = 312.dp)
            .heightIn(max = 272.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xF2131315),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
        tonalElevation = 0.dp,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("图层", color = Paper, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Text(session.aiLayers.size.toString(), color = NikonYellow, fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                session.selectedAiLayer?.let { layer ->
                    val index = session.aiLayers.indexOf(layer)
                    LayerIconAction(Icons.Rounded.ArrowUpward, "上移图层", index < session.aiLayers.lastIndex) { session.reorderLayer(layer.id, 1) }
                    LayerIconAction(Icons.Rounded.ArrowDownward, "下移图层", index > 0) { session.reorderLayer(layer.id, -1) }
                    LayerIconAction(Icons.Rounded.ContentCopy, "复制图层") { session.duplicateLayer(layer) }
                    Box {
                        var menu by remember { mutableStateOf(false) }
                        LayerIconAction(Icons.Rounded.MoreHoriz, "更多图层操作") { menu = true }
                        DropdownMenu(menu, { menu = false }, Modifier.background(InkRaised)) {
                            DropdownMenuItem({ Text(if (layer.mask == null) "添加蒙版" else "编辑蒙版") }, {
                                menu = false; session.addOrEditAiMask(layer.id)
                            })
                            layer.mask?.let { mask ->
                                DropdownMenuItem({ Text(if (mask.enabled) "停用蒙版" else "启用蒙版") }, {
                                    menu = false; session.toggleMask(layer.id)
                                })
                            }
                            DropdownMenuItem({ Text("合成画布作为首张参考图") }, { menu = false; session.useCanvasInput() })
                            DropdownMenuItem({ Text("图层原图加入参考图") }, {
                                menu = false; session.addAiAttachment(layer.bitmap, layer.name)
                            })
                        }
                    }
                }
                LayerIconAction(Icons.Rounded.AddPhotoAlternate, "从相册添加图层", tint = NikonYellow, onClick = onAddLayers)
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
            session.selectedAiLayer?.let { layer -> LayerAdjustments(session, layer) }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                session.aiLayers.asReversed().forEach { layer ->
                    AiLayerRow(session, layer)
                }
            }
        }
    }
}

@Composable
private fun LayerAdjustments(session: PhotoEditorSession, layer: AiCanvasLayer) {
    val labels = listOf("不透明度", "缩放", "旋转", "水平位移", "垂直位移")
    var control by remember(layer.id) { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var before by remember(layer.id) { mutableStateOf<AiEditSnapshot?>(null) }
    val value = when (control) {
        0 -> layer.opacity
        1 -> layer.scale
        2 -> layer.angle
        3 -> layer.dx
        else -> layer.dy
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            TextButton({ menu = true }) { Text(labels[control] + " ▾", fontSize = 11.sp) }
            androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                labels.forEachIndexed { i, label ->
                    androidx.compose.material3.DropdownMenuItem({ Text(label) }, { control = i; menu = false })
                }
            }
        }
        androidx.compose.material3.Slider(value, { v ->
            if (before == null) before = session.aiEditSnapshot()
            session.updateLayer(when (control) {
                0 -> layer.copy(opacity = v)
                1 -> layer.copy(scale = v)
                2 -> layer.copy(angle = v)
                3 -> layer.copy(dx = v)
                else -> layer.copy(dy = v)
            })
        }, modifier = Modifier.weight(1f), valueRange = when (control) {
            0 -> 0f..1f
            1 -> .1f..3f
            2 -> -180f..180f
            else -> -1f..1f
        }, onValueChangeFinished = { before?.let(session::recordAiGesture); before = null })
        Text(if (control == 2) value.roundToInt().toString() + "°" else (value * 100).roundToInt().toString() + "%",
            Modifier.width(46.dp), textAlign = TextAlign.End, fontSize = 11.sp, color = NikonYellow)
    }
}

@Composable
private fun AiLayerRow(session: PhotoEditorSession, layer: AiCanvasLayer) {
    val selected = layer.id == session.selectedAiLayerId
    val status = when {
        !layer.visible -> "已隐藏"
        layer.mask?.enabled == false -> "蒙版已停用"
        layer.mask != null -> layer.mask.purpose.label + " · ${layer.mask.shape.label}"
        else -> null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(if (selected) NikonYellow.copy(alpha = 0.09f) else Color.Transparent)
            .clickable { session.selectAiLayer(layer.id) }
            .padding(start = 7.dp, end = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            bitmap = layer.bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(
                    width = 1.dp,
                    color = if (selected) NikonYellow else Color.White.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(8.dp),
                ),
        )
        layer.mask?.let { mask ->
            val thumb = remember(mask) { Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { AiCanvasRenderer.rasterize(it, mask) } }
            Image(thumb.asImageBitmap(), "编辑蒙版", Modifier.padding(start = 4.dp).size(34.dp)
                .clip(RoundedCornerShape(7.dp)).background(Color.Black).clickable { session.addOrEditAiMask(layer.id) })
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                layer.name,
                color = if (selected) NikonYellow else Paper,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (status != null) {
                Text(status, color = PaperDim, fontSize = 8.5.sp, maxLines = 1)
            }
        }
        LayerIconAction(
            icon = if (layer.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
            description = if (layer.visible) "隐藏 ${layer.name}" else "显示 ${layer.name}",
            onClick = { session.toggleAiLayerVisibility(layer.id) },
        )
        val canDelete = layer.role != AiLayerRole.CANVAS
        LayerIconAction(
            icon = Icons.Rounded.DeleteOutline,
            description = "删除 ${layer.name}",
            enabled = canDelete,
            tint = Color(0xFFFF8F86),
            onClick = { session.removeAiLayer(layer.id) },
        )
    }
}

@Composable
private fun LayerIconAction(
    icon: ImageVector,
    description: String,
    enabled: Boolean = true,
    tint: Color = Paper,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (enabled) tint else PaperDim.copy(alpha = 0.3f),
            modifier = Modifier.size(18.dp),
        )
    }
}
private enum class MaskHandle {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    MOVE,
    FEATHER,
    SMOOTH,
    BRUSH,
}

@Composable
private fun AiMaskOverlay(
    mask: AiMask,
    layerId: String,
    session: PhotoEditorSession,
    imageWidthPx: Float,
    imageHeightPx: Float,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var activeHandle by remember(mask.id) { mutableStateOf<MaskHandle?>(null) }
    val painting = mask.shape == AiMaskShape.BRUSH && !session.brushTransform
    val gestureModifier = Modifier.pointerInput(mask.id, mask.shape, layerId, imageWidthPx, imageHeightPx, painting) {
        val hitRadius = (min(imageWidthPx, imageHeightPx) * .075f).coerceIn(23.dp.toPx(), 35.dp.toPx())
        awaitEachGesture {
            val down = awaitFirstDown()
            val startPos = down.position
            val base = session.selectedAiMask ?: return@awaitEachGesture
            val handle = when {
                painting -> MaskHandle.BRUSH
                else -> findMaskHandle(startPos, base, imageWidthPx, imageHeightPx, hitRadius)
                    ?: if (isInsideMaskBounds(startPos, base, imageWidthPx, imageHeightPx)) MaskHandle.MOVE else null
            } ?: return@awaitEachGesture
            val before = session.aiEditSnapshot()
            activeHandle = handle
            session.painting = painting
            if (painting) session.addAiMaskBrushPoint(layerId, startPos.x / imageWidthPx, startPos.y / imageHeightPx, true)
            var committed = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.singleOrNull() ?: break
                    if (change.isConsumed) break
                    if (!change.pressed) {
                        session.recordAiGesture(before)
                        committed = true
                        break
                    }
                    change.consume()
                    val nx = (change.position.x / imageWidthPx).coerceIn(0f, 1f)
                    val ny = (change.position.y / imageHeightPx).coerceIn(0f, 1f)
                    val delta = change.position - startPos
                    when (handle) {
                        MaskHandle.BRUSH -> session.addAiMaskBrushPoint(layerId, nx, ny)
                        MaskHandle.MOVE -> session.updateAiMaskLive(layerId) { moveMask(base, delta.x / imageWidthPx, delta.y / imageHeightPx) }
                        MaskHandle.FEATHER -> session.updateAiMaskLive(layerId) { base.copy(feather = (base.feather + delta.x / (imageWidthPx * .56f)).coerceIn(0f, 1f)) }
                        MaskHandle.SMOOTH -> session.updateAiMaskLive(layerId) { base.copy(smooth = (base.smooth + delta.x / (imageWidthPx * .56f)).coerceIn(0f, 1f)) }
                        else -> session.updateAiMaskLive(layerId) { resizeMask(base, handle, nx, ny) }
                    }
                }
            } finally {
                if (!committed && session.aiMaskEditing) session.restoreMaskGesture(before)
                session.painting = false
                activeHandle = null
            }
        }
    }

    Box(modifier.then(gestureModifier)) {
        Canvas(Modifier.fillMaxSize()) {
            val bounds = mask.bounds()
            val left = bounds.left * size.width
            val top = bounds.top * size.height
            val right = bounds.right * size.width
            val bottom = bounds.bottom * size.height
            val shapeWidth = (right - left).coerceAtLeast(1f)
            val shapeHeight = (bottom - top).coerceAtLeast(1f)
            val outline = NikonYellow.copy(alpha = 0.94f)
            val softFill = Color.Transparent
            val strokeWidth = 2.dp.toPx()

            when (mask.shape) {
                AiMaskShape.ELLIPSE -> {
                    drawOval(softFill, Offset(left, top), Size(shapeWidth, shapeHeight))
                    drawOval(outline, Offset(left, top), Size(shapeWidth, shapeHeight), style = Stroke(strokeWidth))
                }
                AiMaskShape.RECTANGLE -> {
                    val corner = CornerRadius(min(shapeWidth, shapeHeight) * 0.07f)
                    drawRoundRect(softFill, Offset(left, top), Size(shapeWidth, shapeHeight), corner)
                    drawRoundRect(outline, Offset(left, top), Size(shapeWidth, shapeHeight), corner, style = Stroke(strokeWidth))
                }
                AiMaskShape.LINEAR -> {
                    drawRect(
                        brush = GradientBrush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                NikonYellow.copy(alpha = 0.30f),
                                NikonYellow.copy(alpha = 0.30f),
                                Color.Transparent,
                            ),
                            startX = left,
                            endX = right,
                        ),
                        topLeft = Offset(left, top),
                        size = Size(shapeWidth, shapeHeight),
                    )
                    drawRect(outline, Offset(left, top), Size(shapeWidth, shapeHeight), style = Stroke(strokeWidth))
                    drawLine(
                        color = Color.White.copy(alpha = 0.72f),
                        start = Offset((left + right) / 2f, top),
                        end = Offset((left + right) / 2f, bottom),
                        strokeWidth = 1.2.dp.toPx(),
                    )
                }
                AiMaskShape.BRUSH -> {
                    if (painting) {
                        if (activeHandle != null) mask.strokes.lastOrNull()?.let { stroke ->
                            val tip = stroke.points.last()
                            drawCircle(if (stroke.erase) Color.White else outline, stroke.width * min(size.width, size.height) / 2,
                                Offset(tip.x * size.width, tip.y * size.height), style = Stroke(1.dp.toPx()))
                        }
                        return@Canvas
                    }
                }
            }
            if (mask.shape == AiMaskShape.BRUSH) {
                drawRect(
                    color = outline.copy(alpha = 0.42f),
                    topLeft = Offset(left, top),
                    size = Size(shapeWidth, shapeHeight),
                    style = Stroke(1.2.dp.toPx()),
                )
            }

            // Four resize corners with a comfortable invisible touch radius.
            val cornerCenters = listOf(
                Offset(left, top),
                Offset(right, top),
                Offset(left, bottom),
                Offset(right, bottom),
            )
            cornerCenters.forEach { center ->
                drawCircle(Color.White, 8.dp.toPx(), center)
                drawCircle(Color(0xFF141416), 5.3.dp.toPx(), center)
                drawCircle(NikonYellow, 8.dp.toPx(), center, style = Stroke(1.6.dp.toPx()))
            }
        }

        val bounds = mask.bounds()
        if (painting) return@Box
        val leftDp = pxToDp(bounds.left * imageWidthPx, density)
        val topDp = pxToDp(bounds.top * imageHeightPx, density)
        val rightDp = pxToDp(bounds.right * imageWidthPx, density)
        val bottomDp = pxToDp(bounds.bottom * imageHeightPx, density)
        val centerX = (leftDp + rightDp) / 2f
        val centerY = (topDp + bottomDp) / 2f
        val imageWidthDp = pxToDp(imageWidthPx, density)
        val imageHeightDp = pxToDp(imageHeightPx, density)
        val maxBadgeX = (imageWidthDp - 32.dp).coerceAtLeast(0.dp)
        val maxBadgeY = (imageHeightDp - 32.dp).coerceAtLeast(0.dp)

        MaskControlBadge(
            label = "移",
            active = activeHandle == MaskHandle.MOVE,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(
                    x = (centerX - 16.dp).coerceIn(0.dp, maxBadgeX),
                    y = (topDp - 16.dp).coerceIn(0.dp, maxBadgeY),
                ),
        )
        MaskControlBadge(
            label = "羽",
            active = activeHandle == MaskHandle.FEATHER,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(
                    x = (leftDp - 16.dp).coerceIn(0.dp, maxBadgeX),
                    y = (centerY - 16.dp).coerceIn(0.dp, maxBadgeY),
                ),
        )
        MaskControlBadge(
            label = "滑",
            active = activeHandle == MaskHandle.SMOOTH,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(
                    x = (rightDp - 16.dp).coerceIn(0.dp, maxBadgeX),
                    y = (centerY - 16.dp).coerceIn(0.dp, maxBadgeY),
                ),
        )

        val maxInvertX = (imageWidthDp - 34.dp).coerceAtLeast(0.dp)
        val maxInvertY = (imageHeightDp - 34.dp).coerceAtLeast(0.dp)
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(
                    x = (centerX - 17.dp).coerceIn(0.dp, maxInvertX),
                    y = (bottomDp - 17.dp).coerceIn(0.dp, maxInvertY),
                )
                .size(34.dp)
                .clip(CircleShape)
                .background(if (mask.inverted) NikonYellow else Color(0xEE141416))
                .border(
                    width = 1.4.dp,
                    color = if (mask.inverted) NikonYellow else Color.White.copy(alpha = 0.62f),
                    shape = CircleShape,
                )
                .clickable { session.toggleAiMaskInverted(layerId) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "反",
                color = if (mask.inverted) Color(0xFF161200) else Paper,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        val feedback = when (activeHandle) {
            MaskHandle.FEATHER -> "羽化 ${(mask.feather * 100f).roundToInt()}%"
            MaskHandle.SMOOTH -> "光滑 ${(mask.smooth * 100f).roundToInt()}%"
            MaskHandle.MOVE, MaskHandle.TOP_LEFT, MaskHandle.TOP_RIGHT, MaskHandle.BOTTOM_LEFT, MaskHandle.BOTTOM_RIGHT -> "调整蒙版大小与位置"
            MaskHandle.BRUSH -> "绘制蒙版"
            null -> null
        }
        if (feedback != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp),
                shape = RoundedCornerShape(999.dp),
                color = Color(0xF0191710),
                border = BorderStroke(1.dp, NikonYellow.copy(alpha = 0.6f)),
            ) {
                Text(
                    feedback,
                    color = NikonYellow,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}
private fun pxToDp(px: Float, density: androidx.compose.ui.unit.Density): Dp =
    with(density) { px.toDp() }

@Composable
private fun MaskControlBadge(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(if (active) NikonYellow else Color(0xF0141416))
            .border(
                width = 1.4.dp,
                color = if (active) NikonYellow else Color.White.copy(alpha = 0.62f),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (active) Color(0xFF161200) else Paper,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun maskHandlePosition(
    handle: MaskHandle,
    mask: AiMask,
    width: Float,
    height: Float,
): Offset {
    val bounds = mask.bounds()
    val left = bounds.left * width
    val top = bounds.top * height
    val right = bounds.right * width
    val bottom = bounds.bottom * height
    return when (handle) {
        MaskHandle.TOP_LEFT -> Offset(left, top)
        MaskHandle.TOP_RIGHT -> Offset(right, top)
        MaskHandle.BOTTOM_LEFT -> Offset(left, bottom)
        MaskHandle.BOTTOM_RIGHT -> Offset(right, bottom)
        MaskHandle.MOVE -> Offset((left + right) / 2f, top)
        MaskHandle.FEATHER -> Offset(left, (top + bottom) / 2f)
        MaskHandle.SMOOTH -> Offset(right, (top + bottom) / 2f)
        MaskHandle.BRUSH -> Offset((left + right) / 2f, (top + bottom) / 2f)
    }
}

private fun findMaskHandle(
    position: Offset,
    mask: AiMask,
    width: Float,
    height: Float,
    radius: Float,
): MaskHandle? {
    val candidates = listOf(
        MaskHandle.FEATHER,
        MaskHandle.SMOOTH,
        MaskHandle.MOVE,
        MaskHandle.TOP_LEFT,
        MaskHandle.TOP_RIGHT,
        MaskHandle.BOTTOM_LEFT,
        MaskHandle.BOTTOM_RIGHT,
    )
    val radiusSquared = radius * radius
    return candidates
        .map { handle -> handle to maskHandlePosition(handle, mask, width, height) }
        .map { (handle, center) ->
            val dx = center.x - position.x
            val dy = center.y - position.y
            Triple(handle, dx * dx + dy * dy, center)
        }
        .filter { it.second <= radiusSquared }
        .minByOrNull { it.second }
        ?.first
}

private fun isInsideMaskBounds(
    position: Offset,
    mask: AiMask,
    width: Float,
    height: Float,
): Boolean {
    val bounds = mask.bounds()
    return position.x in (bounds.left * width)..(bounds.right * width) &&
        position.y in (bounds.top * height)..(bounds.bottom * height)
}

private fun moveMask(base: AiMask, dx: Float, dy: Float): AiMask {
    val halfWidth = base.width.coerceIn(0.06f, 1f) / 2f
    val halfHeight = base.height.coerceIn(0.06f, 1f) / 2f
    val minCenterX = min(halfWidth, 0.5f)
    val minCenterY = min(halfHeight, 0.5f)
    val centerX = (base.centerX + dx).coerceIn(minCenterX, 1f - minCenterX)
    val centerY = (base.centerY + dy).coerceIn(minCenterY, 1f - minCenterY)
    val actualDx = centerX - base.centerX
    val actualDy = centerY - base.centerY
    val points = if (base.shape == AiMaskShape.BRUSH) {
        base.mapBrushPoints { point ->
            NormalizedMaskPoint(
                (point.x + actualDx).coerceIn(0f, 1f),
                (point.y + actualDy).coerceIn(0f, 1f),
            )
        }
    } else {
        base.strokes
    }
    return base.copy(centerX = centerX, centerY = centerY, strokes = points)
}

private fun resizeMask(
    base: AiMask,
    handle: MaskHandle,
    normalizedX: Float,
    normalizedY: Float,
): AiMask {
    val bounds = base.bounds()
    var left = bounds.left
    var top = bounds.top
    var right = bounds.right
    var bottom = bounds.bottom
    val minWidth = min(0.08f, bounds.width.coerceAtLeast(0.06f))
    val minHeight = min(0.08f, bounds.height.coerceAtLeast(0.06f))

    when (handle) {
        MaskHandle.TOP_LEFT -> {
            left = normalizedX.coerceIn(0f, (right - minWidth).coerceAtLeast(0f))
            top = normalizedY.coerceIn(0f, (bottom - minHeight).coerceAtLeast(0f))
        }
        MaskHandle.TOP_RIGHT -> {
            right = normalizedX.coerceIn((left + minWidth).coerceAtMost(1f), 1f)
            top = normalizedY.coerceIn(0f, (bottom - minHeight).coerceAtLeast(0f))
        }
        MaskHandle.BOTTOM_LEFT -> {
            left = normalizedX.coerceIn(0f, (right - minWidth).coerceAtLeast(0f))
            bottom = normalizedY.coerceIn((top + minHeight).coerceAtMost(1f), 1f)
        }
        MaskHandle.BOTTOM_RIGHT -> {
            right = normalizedX.coerceIn((left + minWidth).coerceAtMost(1f), 1f)
            bottom = normalizedY.coerceIn((top + minHeight).coerceAtMost(1f), 1f)
        }
        else -> Unit
    }

    val width = (right - left).coerceAtLeast(0.06f)
    val height = (bottom - top).coerceAtLeast(0.06f)
    val points = if (base.shape == AiMaskShape.BRUSH && base.strokes.isNotEmpty()) {
        base.mapBrushPoints { point ->
            val u = ((point.x - bounds.left) / bounds.width.coerceAtLeast(0.001f)).coerceIn(0f, 1f)
            val v = ((point.y - bounds.top) / bounds.height.coerceAtLeast(0.001f)).coerceIn(0f, 1f)
            NormalizedMaskPoint(
                (left + u * width).coerceIn(0f, 1f),
                (top + v * height).coerceIn(0f, 1f),
            )
        }
    } else {
        base.strokes
    }
    return base.copy(
        centerX = (left + right) / 2f,
        centerY = (top + bottom) / 2f,
        width = width,
        height = height,
        strokes = points,
    )
}
