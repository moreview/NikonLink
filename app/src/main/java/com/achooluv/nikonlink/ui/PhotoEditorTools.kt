@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.achooluv.nikonlink.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.achooluv.nikonlink.ai.AiGenerationMode
import com.achooluv.nikonlink.ai.AiModelChoice
import com.achooluv.nikonlink.ai.AiOutputResolution
import com.achooluv.nikonlink.ai.AiProvider
import com.achooluv.nikonlink.ai.encodeAiSize
import com.achooluv.nikonlink.editor.AiMask
import com.achooluv.nikonlink.editor.MaskPurpose
import com.achooluv.nikonlink.editor.AiMaskShape
import com.achooluv.nikonlink.editor.AspectPreset
import com.achooluv.nikonlink.editor.BeautySettings
import com.achooluv.nikonlink.editor.EditorState
import com.achooluv.nikonlink.editor.FILTER_PRESETS
import com.achooluv.nikonlink.editor.FilterPreset
import com.achooluv.nikonlink.editor.PhotoEngine
import com.achooluv.nikonlink.editor.TextFont
import com.achooluv.nikonlink.editor.TextLayer
import com.achooluv.nikonlink.editor.ToneGroup
import com.achooluv.nikonlink.editor.ToneParam
import com.achooluv.nikonlink.editor.presetById
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * All tools are designed for one-thumb use: 40dp+ targets, one primary slider
 * visible at a time, and horizontal chip rails instead of dense control grids.
 */
@Composable
fun AdjustPanel(session: PhotoEditorSession) {
    var advanced by rememberSaveable { mutableStateOf("") }
    var groupName by rememberSaveable { mutableStateOf(ToneGroup.LIGHT.name) }
    val group = ToneGroup.entries.firstOrNull { it.name == groupName } ?: ToneGroup.LIGHT
    val params = ToneParam.entries.filter { it.group == group }
    var paramName by rememberSaveable { mutableStateOf(ToneParam.BRIGHTNESS.name) }
    val active = params.firstOrNull { it.name == paramName } ?: params.first()
    var dragBefore by remember { mutableStateOf<EditorState?>(null) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (!session.aiMaskEditing) LocalAdjustmentButton(session)
            ToneGroup.entries.forEach { option ->
                ToolPill(
                    text = option.label,
                    selected = option == group && advanced.isEmpty(),
                    onClick = {
                        advanced = ""
                        groupName = option.name
                        paramName = ToneParam.entries.first { it.group == option }.name
                    },
                )
            }
            for (tool in listOf("HSL", "曲线")) {
                ToolPill(text = tool, selected = advanced == tool, onClick = { advanced = tool })
            }
        }
        if (advanced.isNotEmpty()) {
            GradingControls(session, advanced)
            return@Column
        }
        Spacer(Modifier.height(7.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            params.forEach { option ->
                ToolPill(
                    text = option.label + if (option.getter(session.adjustmentState.tone) != 0f) " •" else "",
                    selected = option == active,
                    compact = true,
                    onClick = { paramName = option.name },
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        val value = active.getter(session.adjustmentState.tone)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(active.label, color = Paper, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (value != 0f) {
                Text(
                    "重置",
                    color = NikonYellow,
                    fontSize = 10.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            session.updateAdjustment(
                                session.adjustmentState.copy(tone = active.setter(session.adjustmentState.tone, 0f)),
                            )
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(formatSigned(value), color = NikonYellow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.pointerInput(active) {
                    detectTapGestures(onDoubleTap = {
                        session.updateAdjustment(session.adjustmentState.copy(tone = active.setter(session.adjustmentState.tone, 0f)))
                    })
                }.padding(horizontal = 8.dp, vertical = 4.dp))
        }
        Slider(
            value = value,
            onValueChange = { newValue ->
                if (dragBefore == null) dragBefore = session.adjustmentState
                session.previewAdjustment(
                    session.adjustmentState.copy(tone = active.setter(session.adjustmentState.tone, newValue)),
                )
            },
            onValueChangeFinished = {
                dragBefore?.let(session::recordAdjustment)
                dragBefore = null
            },
            valueRange = active.min..active.max,
            colors = editorSliderColors(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun FilterPanel(session: PhotoEditorSession, baseBitmap: Bitmap?) {
    var dragBefore by remember { mutableStateOf<EditorState?>(null) }
    var thumbs by remember(baseBitmap) { mutableStateOf<List<Pair<String, Bitmap>>?>(null) }
    LaunchedEffect(baseBitmap) {
        if (baseBitmap == null) {
            thumbs = emptyList()
            return@LaunchedEffect
        }
        thumbs = withContext(Dispatchers.Default) {
            val side = minOf(baseBitmap.width, baseBitmap.height)
            val left = (baseBitmap.width - side) / 2
            val top = (baseBitmap.height - side) / 2
            val cropped = Bitmap.createBitmap(baseBitmap, left, top, side, side)
            val small = Bitmap.createScaledBitmap(cropped, 144, 144, true)
            if (cropped !== small && cropped !== baseBitmap) cropped.recycle()
            val result = FILTER_PRESETS.map { preset ->
                preset.id to PhotoEngine.applyToneOnly(small, preset.adjustments)
            }
            if (small !== baseBitmap) small.recycle()
            result
        }
    }

    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(FILTER_PRESETS, key = { it.id }) { preset ->
                val thumb = thumbs?.firstOrNull { it.first == preset.id }?.second
                FilterPresetCard(
                    preset = preset,
                    bitmap = thumb,
                    selected = session.state.presetId == preset.id,
                    onClick = {
                        val nextStrength = if (preset.id != "none" && session.state.presetStrength <= 0f) 100f else session.state.presetStrength
                        session.updateState(
                            session.state.copy(presetId = preset.id, presetStrength = nextStrength),
                        )
                    },
                )
            }
        }
        if (session.state.cloud.isNotEmpty()) TextButton({ session.updateState(session.state.copy(cloud = emptyMap())) }) {
            Text("移除云创滤镜", fontSize = 11.sp)
        }
        val current = presetById(session.state.presetId)
        if (current.id != "none") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("强度", color = Paper, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(8.dp))
                Text(
                    "${session.state.presetStrength.roundToInt()}%",
                    color = NikonYellow,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text("${current.name} · ${current.subtitle}", color = PaperDim, fontSize = 9.5.sp)
            }
            Slider(
                value = session.state.presetStrength,
                onValueChange = { value ->
                    if (dragBefore == null) dragBefore = session.state
                    session.previewState(session.state.copy(presetStrength = value))
                },
                onValueChangeFinished = {
                    dragBefore?.let(session::recordLiveUndo)
                    dragBefore = null
                },
                valueRange = 0f..100f,
                colors = editorSliderColors(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            )
        } else {
            Text(
                "选择预设后可继续用「调整」页细调，两者会叠加生效。",
                color = PaperDim,
                fontSize = 9.5.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun FilterPresetCard(
    preset: FilterPreset,
    bitmap: Bitmap?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
            .padding(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Ink)
                .border(
                    if (selected) 2.dp else 1.dp,
                    if (selected) NikonYellow else InkLine,
                    RoundedCornerShape(12.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = preset.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(60.dp).clip(RoundedCornerShape(10.dp)),
                )
            } else {
                CircularProgressIndicator(color = NikonYellow, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(17.dp)
                        .clip(CircleShape)
                        .background(NikonYellow),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = Color(0xFF161200), modifier = Modifier.size(12.dp))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            preset.name,
            color = if (selected) NikonYellow else Paper,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
fun BeautyPanel(session: PhotoEditorSession) {
    var selectedParam by rememberSaveable { mutableIntStateOf(0) }
    var dragBefore by remember { mutableStateOf<EditorState?>(null) }
    val active = BEAUTY_PARAMS[selectedParam.coerceIn(BEAUTY_PARAMS.indices)]

    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (!session.aiMaskEditing) item { LocalAdjustmentButton(session) }
            items(BEAUTY_PRESETS, key = { it.first }) { (name, preset) ->
                ToolPill(
                    text = name,
                    selected = session.adjustmentState.beauty == preset,
                    onClick = { session.updateAdjustment(session.adjustmentState.copy(beauty = preset)) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BEAUTY_PARAMS.forEachIndexed { index, param ->
                ToolPill(
                    text = param.label,
                    selected = index == selectedParam,
                    compact = true,
                    onClick = { selectedParam = index },
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        val value = active.getter(session.adjustmentState.beauty)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(active.label, color = Paper, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (value != 0f) {
                Text(
                    "重置",
                    color = NikonYellow,
                    fontSize = 10.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            session.updateAdjustment(
                                session.adjustmentState.copy(beauty = active.setter(session.adjustmentState.beauty, 0f)),
                            )
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Text("${value.roundToInt()}", color = NikonYellow, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value,
            onValueChange = { newValue ->
                if (dragBefore == null) dragBefore = session.adjustmentState
                session.previewAdjustment(
                    session.adjustmentState.copy(beauty = active.setter(session.adjustmentState.beauty, newValue)),
                )
            },
            onValueChangeFinished = {
                dragBefore?.let(session::recordAdjustment)
                dragBefore = null
            },
            valueRange = 0f..100f,
            colors = editorSliderColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (!session.aiMaskEditing) Text(
            "柔肤与柔光使用轻量全局柔化，导出仍保留原图分辨率。",
            color = PaperDim,
            fontSize = 9.5.sp,
        )
    }
}

@Composable
fun CropPanel(session: PhotoEditorSession) {
    val crop = session.state.crop
    var dragBefore by remember { mutableStateOf<EditorState?>(null) }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(AspectPreset.entries, key = { it.name }) { aspect ->
                ToolPill(
                    text = aspect.label,
                    selected = crop.aspect == aspect,
                    compact = true,
                    onClick = {
                        session.updateState(
                            session.state.copy(crop = crop.copy(aspect = aspect, offsetX = 0f, offsetY = 0f, frame = null)),
                        )
                    },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CropActionButton(
                text = "左转 90°",
                modifier = Modifier.weight(1f),
                onClick = {
                    session.updateState(session.state.copy(crop = crop.copy(frame = null, rotation = (crop.rotation + 270) % 360)))
                },
            )
            CropActionButton(
                text = "右转 90°",
                modifier = Modifier.weight(1f),
                onClick = {
                    session.updateState(session.state.copy(crop = crop.copy(frame = null, rotation = (crop.rotation + 90) % 360)))
                },
            )
            CropActionButton(
                text = if (crop.flipHorizontal) "水平已翻" else "水平翻转",
                selected = crop.flipHorizontal,
                modifier = Modifier.weight(1f),
                onClick = {
                    session.updateState(session.state.copy(crop = crop.copy(flipHorizontal = !crop.flipHorizontal)))
                },
            )
            CropActionButton(
                text = if (crop.flipVertical) "垂直已翻" else "垂直翻转",
                selected = crop.flipVertical,
                modifier = Modifier.weight(1f),
                onClick = {
                    session.updateState(session.state.copy(crop = crop.copy(flipVertical = !crop.flipVertical)))
                },
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("水平校正", color = Paper, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(((crop.straighten * 10).roundToInt() / 10f).toString() + "°", color = NikonYellow)
            TextButton({ session.updateState(session.state.copy(crop = com.achooluv.nikonlink.editor.CropSettings())) }) { Text("重置") }
        }
        Slider(crop.straighten, { angle ->
            if (dragBefore == null) dragBefore = session.state
            session.previewState(session.state.copy(crop = session.state.crop.copy(straighten = angle)))
        }, valueRange = -45f..45f, onValueChangeFinished = {
            dragBefore?.let(session::recordLiveUndo)
            dragBefore = null
        }, colors = editorSliderColors())
    }
}

@Composable
private fun CropActionButton(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) NikonYellow.copy(alpha = 0.16f) else InkRaised)
            .border(1.dp, if (selected) NikonYellow else InkLine, RoundedCornerShape(11.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) NikonYellow else Paper,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

private data class BeautyParamUi(
    val label: String,
    val getter: (BeautySettings) -> Float,
    val setter: (BeautySettings, Float) -> BeautySettings,
)

private val BEAUTY_PARAMS = listOf(
    BeautyParamUi("柔肤", { it.smooth }, { b, v -> b.copy(smooth = v) }),
    BeautyParamUi("美白", { it.whiten }, { b, v -> b.copy(whiten = v) }),
    BeautyParamUi("红润", { it.rosy }, { b, v -> b.copy(rosy = v) }),
    BeautyParamUi("柔光", { it.glow }, { b, v -> b.copy(glow = v) }),
)

private val BEAUTY_PRESETS = listOf(
    "自然" to BeautySettings(smooth = 28f, whiten = 10f, rosy = 8f, glow = 0f),
    "奶油肌" to BeautySettings(smooth = 46f, whiten = 22f, rosy = 14f, glow = 28f),
    "冷白" to BeautySettings(smooth = 20f, whiten = 34f, rosy = 4f, glow = 10f),
    "蜜桃" to BeautySettings(smooth = 30f, whiten = 16f, rosy = 34f, glow = 18f),
    "质感" to BeautySettings(smooth = 8f, whiten = 4f, rosy = 2f, glow = 0f),
)

@Composable
fun TextPanel(session: PhotoEditorSession) {
    val layers = session.state.textLayers
    val selected = layers.firstOrNull { it.id == session.selectedTextId }
    var dragBefore by remember { mutableStateOf<EditorState?>(null) }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        if (selected == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { session.addTextLayer() },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NikonYellow,
                        contentColor = Color(0xFF161200),
                    ),
                    modifier = Modifier.height(42.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("添加文字", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                Text("支持多行、字体、颜色和拖拽定位", color = PaperDim, fontSize = 10.sp)
            }
            if (layers.isNotEmpty()) {
                Spacer(Modifier.height(9.dp))
                Text("画布上的文字", color = PaperDim, fontSize = 10.sp)
                Spacer(Modifier.height(5.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    layers.forEach { layer ->
                        ToolPill(
                            text = layer.text.lineSequence().first().take(10).ifBlank { "空文字" },
                            selected = false,
                            compact = true,
                            onClick = { session.selectedTextId = layer.id },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "轻触选中文字，单指移动，双指缩放或旋转。",
                color = PaperDim,
                fontSize = 9.5.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            return@Column
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("文字内容", color = Paper, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("单指移动 · 双指缩放旋转", color = PaperDim, fontSize = 9.5.sp)
            IconButton(onClick = { session.removeSelectedText() }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除文字", tint = Ember, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(5.dp))
        BasicTextField(
            value = selected.text,
            onValueChange = { value ->
                session.updateSelectedText { it.copy(text = value) }
            },
            textStyle = TextStyle(color = Paper, fontSize = 13.5.sp, lineHeight = 18.sp),
            cursorBrush = SolidColor(NikonYellow),
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(InkRaised)
                .border(1.dp, InkLine, RoundedCornerShape(12.dp))
                .padding(horizontal = 11.dp, vertical = 10.dp),
            decorationBox = { inner ->
                Box {
                    if (selected.text.isEmpty()) {
                        Text("输入文字内容…", color = PaperDim, fontSize = 13.sp)
                    }
                    inner()
                }
            },
        )
        Spacer(Modifier.height(9.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TEXT_COLORS.forEach { swatch ->
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(swatch))
                        .border(
                            if (selected.color == swatch) 2.5.dp else 1.dp,
                            if (selected.color == swatch) NikonYellow else InkLine,
                            CircleShape,
                        )
                        .clickable { session.updateSelectedText { it.copy(color = swatch) } },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TextFont.entries.forEach { font ->
                ToolPill(
                    text = font.label,
                    selected = selected.font == font,
                    compact = true,
                    onClick = { session.updateSelectedText { it.copy(font = font) } },
                )
            }
            ToolPill(
                text = "加粗",
                selected = selected.bold,
                compact = true,
                onClick = { session.updateSelectedText { it.copy(bold = !it.bold) } },
            )
            ToolPill(
                text = "阴影",
                selected = selected.shadow,
                compact = true,
                onClick = { session.updateSelectedText { it.copy(shadow = !it.shadow) } },
            )
        }
        Spacer(Modifier.height(5.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("字号", color = Paper, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Text("${(selected.size * 100).roundToInt()}%", color = NikonYellow, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = selected.size,
            onValueChange = { value ->
                if (dragBefore == null) dragBefore = session.state
                session.updateTextLive(selected.id) { it.copy(size = value) }
            },
            onValueChangeFinished = {
                dragBefore?.let(session::recordLiveUndo)
                dragBefore = null
            },
            valueRange = 0.03f..0.24f,
            colors = editorSliderColors(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun AiCreatePanel(
    session: PhotoEditorSession,
    onCancelGeneration: () -> Unit,
    providers: List<AiProvider>,
    choices: List<AiModelChoice>,
    selected: AiModelChoice?,
    generating: Boolean,
    generatingSeconds: Int,
    error: String?,
    attachments: List<AiAttachment>,
    promptPresets: AiPromptPresetStore,
    onSelectModel: (AiModelChoice) -> Unit,
    onGenerate: (AiGenerationMode, String, String) -> Unit,
    onInsertImage: () -> Unit,
    onPreviewAttachment: (String) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var modelMenuOpen by remember { mutableStateOf(false) }
    var ratio by session::ratio
    var resolutionName by session::resolutionName
    val resolution = AiOutputResolution.entries.firstOrNull { it.name == resolutionName } ?: AiOutputResolution.STANDARD
    var prompt by session::prompt
    var selectedPresetId by session::presetId
    var showSavePreset by remember { mutableStateOf(false) }
    val presets = promptPresets.presets
    val selectedPreset = presets.firstOrNull { it.id == selectedPresetId }
    val hasAttachment = attachments.isNotEmpty() || session.redrawMask != null
    val mode = if (hasAttachment) AiGenerationMode.IMAGE_TO_IMAGE else AiGenerationMode.TEXT_TO_IMAGE
    val canGenerate = !generating && selected != null && prompt.isNotBlank()

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        if (choices.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Ink,
                border = androidx.compose.foundation.BorderStroke(1.dp, InkLine),
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(
                        if (providers.isEmpty()) "还没有配置 AI 服务商" else "还没有可用的绑定模型",
                        color = Paper,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (providers.isEmpty()) {
                            "先到设置里添加服务商和 Key，再为 Key 拉取或手动添加模型。"
                        } else {
                            "到设置 → AI 服务商里展开 Key，拉取模型或手动添加模型 ID。"
                        },
                        color = PaperDim,
                        fontSize = 10.5.sp,
                        lineHeight = 15.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onOpenSettings,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NikonYellow,
                            contentColor = Color(0xFF161200),
                        ),
                        modifier = Modifier.height(42.dp),
                    ) {
                        Text("去配置 AI 服务商", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            return@Column
        }

        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 6.dp),
        ) {
            val presetFooters = buildList {
                add("保存当前提示词为预设…" to { showSavePreset = true })
                if (selectedPreset?.builtIn == false) {
                    add("删除自定义预设" to {
                        selectedPresetId = null
                        promptPresets.remove(selectedPreset.id)
                    })
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1.42f)) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .clickable(enabled = !generating) { modelMenuOpen = true },
                        color = Ink,
                        shape = RoundedCornerShape(11.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, InkLine),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                selected?.displayName ?: "选择模型",
                                color = if (generating) PaperDim else Paper,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                Icons.Rounded.ExpandMore,
                                contentDescription = "选择模型",
                                tint = PaperDim,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    AiCascadeModelMenu(
                        expanded = modelMenuOpen,
                        providers = providers,
                        choices = choices,
                        selected = selected,
                        onDismiss = { modelMenuOpen = false },
                        onSelect = { choice ->
                            onSelectModel(choice)
                            modelMenuOpen = false
                        },
                    )
                }
                AiCompactSelect(
                    modifier = Modifier.weight(0.76f),
                    selectedText = ratio,
                    options = AI_RATIOS,
                    optionLabel = { it },
                    enabled = !generating,
                    onSelect = { ratio = it },
                )
                AiCompactSelect(
                    modifier = Modifier.weight(0.62f),
                    selectedText = resolution.label,
                    options = AiOutputResolution.entries,
                    optionLabel = { it.label },
                    enabled = !generating,
                    onSelect = { resolutionName = it.name },
                )
                AiCompactSelect(
                    modifier = Modifier.weight(1.05f),
                    selectedText = selectedPreset?.name ?: "无预设",
                    options = presets,
                    optionLabel = { it.name },
                    enabled = !generating,
                    footerActions = presetFooters,
                    onSelect = { preset ->
                        selectedPresetId = preset.id
                        prompt = preset.prompt
                    },
                )
            }

            Spacer(Modifier.height(8.dp))
            AiAttachmentModule(
                attachments = attachments,
                generating = generating,
                onInsertImage = onInsertImage,
                onPreviewAttachment = onPreviewAttachment,
                onRemoveAttachment = onRemoveAttachment,
            )
        }

        if (session.redrawMask != null) Text(
            if (selected?.provider?.imageProtocol == com.achooluv.nikonlink.ai.AiImageProtocol.OPENAI_IMAGES)
                "AI 重绘 · 发送未裁剪图层合成图与蒙版" else "AI 重绘 · 发送未裁剪图层合成图，结果按蒙版本地融合",
            fontSize = 11.sp, color = NikonYellow,
        )
        error?.let {
            Spacer(Modifier.height(7.dp))
            Text(it, color = Ember, fontSize = 10.5.sp, lineHeight = 15.sp)
        }

        Spacer(Modifier.height(10.dp))
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, if (canGenerate) NikonYellow.copy(alpha = 0.48f) else InkLine, RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            color = Ink,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = prompt,
                    onValueChange = {
                        prompt = it
                        if (selectedPreset != null && it != selectedPreset.prompt) selectedPresetId = null
                    },
                    enabled = !generating,
                    textStyle = TextStyle(color = Paper, fontSize = 12.5.sp, lineHeight = 18.sp),
                    cursorBrush = SolidColor(NikonYellow),
                    maxLines = 4,
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp, max = 104.dp).padding(vertical = 6.dp),
                    decorationBox = { inner ->
                        Box {
                            if (prompt.isEmpty()) {
                                Text(
                                    if (hasAttachment) "描述想怎么修改，例如：保留人物，替换为海边日落…" else "描述想生成的画面，例如：雨后霓虹东京街头…",
                                    color = PaperDim,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                            inner()
                        }
                    },
                )
                Spacer(Modifier.width(7.dp))
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                generating -> Color(0xFF252006)
                                canGenerate -> NikonYellow
                                else -> InkRaised
                            },
                        )
                        .border(
                            1.dp,
                            if (generating) NikonYellow.copy(alpha = 0.42f) else Color.Transparent,
                            CircleShape,
                        )
                        .clickable(enabled = canGenerate || generating, onClickLabel = if (generating) "停止等待" else "生成") {
                            if (generating) onCancelGeneration() else onGenerate(mode, prompt.trim(), encodeAiSize(ratio, resolution))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (generating) {
                        Text(
                            text = "${generatingSeconds}s",
                            color = NikonYellow,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    } else {
                        Icon(
                            Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "生成",
                            tint = if (canGenerate) Color(0xFF161200) else PaperDim,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
    }

    if (showSavePreset) {
        SavePromptPresetDialog(
            prompt = prompt,
            onDismiss = { showSavePreset = false },
            onSave = { name ->
                promptPresets.save(name, prompt)?.let { preset ->
                    selectedPresetId = preset.id
                }
                showSavePreset = false
            },
        )
    }
}

@Composable
private fun AiAttachmentModule(
    attachments: List<AiAttachment>,
    generating: Boolean,
    onInsertImage: () -> Unit,
    onPreviewAttachment: (String) -> Unit,
    onRemoveAttachment: (String) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().height(58.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(attachments, key = { it.id }) { attachment ->
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Ink),
            ) {
                Image(
                    bitmap = attachment.bitmap.asImageBitmap(),
                    contentDescription = "${attachment.label}，双击查看大图",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(attachment.id) {
                            detectTapGestures(
                                onDoubleTap = { onPreviewAttachment(attachment.id) },
                            )
                        },
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .border(1.dp, InkLine, RoundedCornerShape(12.dp)),
                )
                if (attachment.canvas) Text("画布", color = Paper, fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).background(Color(0x99000000)).padding(horizontal = 5.dp))
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color(0xDD171719))
                        .clickable(enabled = !generating) { onRemoveAttachment(attachment.id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "移除 ${attachment.label}",
                        tint = if (generating) PaperDim.copy(alpha = 0.45f) else Paper,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        item(key = "ai-attachment-add") {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Ink)
                    .border(1.dp, InkLine, RoundedCornerShape(12.dp))
                    .clickable(enabled = !generating, onClick = onInsertImage),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = "添加参考图",
                    tint = if (generating) PaperDim.copy(alpha = 0.38f) else PaperDim,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}

@Composable
private fun <T> AiCompactSelect(
    modifier: Modifier = Modifier,
    selectedText: String,
    options: List<T>,
    optionLabel: (T) -> String,
    enabled: Boolean,
    onSelect: (T) -> Unit,
    footerActions: List<Pair<String, () -> Unit>> = emptyList(),
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .clickable(enabled = enabled) { expanded = true },
            shape = RoundedCornerShape(11.dp),
            color = Ink,
            border = androidx.compose.foundation.BorderStroke(1.dp, InkLine),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    selectedText,
                    color = if (enabled) Paper else PaperDim,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Rounded.ExpandMore, contentDescription = "展开选项", tint = PaperDim, modifier = Modifier.size(14.dp))
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 280.dp),
            containerColor = InkRaised,
        ) {
            options.forEach { option ->
                val text = optionLabel(option)
                val selected = text == selectedText
                DropdownMenuItem(
                    text = {
                        Text(
                            text,
                            color = if (selected) NikonYellow else Paper,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    trailingIcon = {
                        if (selected) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = NikonYellow, modifier = Modifier.size(16.dp))
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                )
            }
            footerActions.forEach { (footerLabel, action) ->
                DropdownMenuItem(
                    text = { Text(footerLabel, color = NikonYellow, fontSize = 11.5.sp) },
                    onClick = {
                        expanded = false
                        action()
                    },
                )
            }
        }
    }
}

@Composable
private fun AiCascadeModelMenu(
    expanded: Boolean,
    providers: List<AiProvider>,
    choices: List<AiModelChoice>,
    selected: AiModelChoice?,
    onDismiss: () -> Unit,
    onSelect: (AiModelChoice) -> Unit,
) {
    var leftQuery by remember { mutableStateOf("") }
    var rightQuery by remember { mutableStateOf("") }
    var activeProviderId by remember { mutableStateOf<String?>(null) }
    var activeKeyId by remember { mutableStateOf<String?>(null) }
    var expandedProviderIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val sourceProviders = remember(providers, choices) {
        val providersFromChoices = choices.map { it.provider }
        (providers + providersFromChoices)
            .distinctBy { it.id }
            .filter { it.keys.isNotEmpty() || it.models.isNotEmpty() }
    }

    LaunchedEffect(expanded) {
        if (expanded) {
            val preferred = selected?.provider?.id?.takeIf { id -> sourceProviders.any { it.id == id } }
                ?: sourceProviders.firstOrNull()?.id
            activeProviderId = preferred
            activeKeyId = selected?.fixedKeyId
            expandedProviderIds = preferred?.let(::setOf) ?: emptySet()
            leftQuery = ""
            rightQuery = ""
        }
    }

    val leftNeedle = leftQuery.trim()
    val rightNeedle = rightQuery.trim()
    val visibleProviders = sourceProviders.filter { provider ->
        leftNeedle.isBlank() ||
            provider.name.contains(leftNeedle, ignoreCase = true) ||
            provider.keys.any { it.label.contains(leftNeedle, ignoreCase = true) }
    }
    val filteredChoices = choices.filter { choice ->
        val providerMatches = activeProviderId == null || choice.provider.id == activeProviderId
        val keyMatches = activeKeyId == null || activeKeyId in choice.model.keyIds
        val queryMatches = rightNeedle.isBlank() || listOf(
            choice.displayName,
            choice.model.id,
            choice.provider.name,
            choice.model.capabilities.labels.joinToString(" "),
        ).any { it.contains(rightNeedle, ignoreCase = true) }
        providerMatches && keyMatches && queryMatches
    }

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = InkRaised,
    ) {
        Row(Modifier.width(304.dp).height(330.dp)) {
            Column(Modifier.weight(0.43f).fillMaxHeight()) {
                CascadeSearchField(
                    value = leftQuery,
                    onValueChange = { leftQuery = it },
                    placeholder = "搜索服务商 / Key",
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.1f)))
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                ) {
                    if (visibleProviders.isEmpty()) {
                        Text(
                            "没有匹配的服务商",
                            color = PaperDim,
                            fontSize = 9.5.sp,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    visibleProviders.forEach { provider ->
                        val providerNameMatches = leftNeedle.isNotBlank() &&
                            provider.name.contains(leftNeedle, ignoreCase = true)
                        val matchingKeys = provider.keys.filter { key ->
                            leftNeedle.isBlank() ||
                                providerNameMatches ||
                                key.label.contains(leftNeedle, ignoreCase = true)
                        }
                        val expandedInTree = provider.id in expandedProviderIds
                        val showKeys = expandedInTree ||
                            (leftNeedle.isNotBlank() && !providerNameMatches && matchingKeys.isNotEmpty())
                        val providerSelected = activeProviderId == provider.id && activeKeyId == null
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .background(if (providerSelected) NikonYellow.copy(alpha = 0.11f) else Color.Transparent)
                                .clickable {
                                    activeProviderId = provider.id
                                    activeKeyId = null
                                    expandedProviderIds = if (expandedInTree) {
                                        expandedProviderIds - provider.id
                                    } else {
                                        expandedProviderIds + provider.id
                                    }
                                }
                                .padding(horizontal = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                provider.name,
                                color = if (providerSelected) NikonYellow else Paper,
                                fontSize = 10.5.sp,
                                fontWeight = if (providerSelected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                if (showKeys) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (showKeys) "折叠 Key 列表" else "展开 Key 列表",
                                tint = PaperDim,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        if (showKeys) {
                            if (matchingKeys.isEmpty()) {
                                Text(
                                    "暂无 Key",
                                    color = PaperDim,
                                    fontSize = 9.sp,
                                    modifier = Modifier.padding(start = 17.dp, top = 5.dp, bottom = 7.dp),
                                )
                            } else {
                                matchingKeys.forEach { key ->
                                    val keySelected = activeProviderId == provider.id && activeKeyId == key.id
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(34.dp)
                                            .background(if (keySelected) NikonYellow.copy(alpha = 0.08f) else Color.Transparent)
                                            .clickable {
                                                activeProviderId = provider.id
                                                activeKeyId = key.id
                                                expandedProviderIds = expandedProviderIds + provider.id
                                            }
                                            .padding(start = 13.dp, end = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            Modifier
                                                .width(3.dp)
                                                .height(14.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(if (keySelected) NikonYellow else Color.Transparent),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            key.label,
                                            color = if (keySelected) NikonYellow else PaperDim,
                                            fontSize = 9.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (keySelected) {
                                            Icon(Icons.Rounded.Check, contentDescription = null, tint = NikonYellow, modifier = Modifier.size(12.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.1f)))

            Column(Modifier.weight(0.57f).fillMaxHeight()) {
                CascadeSearchField(
                    value = rightQuery,
                    onValueChange = { rightQuery = it },
                    placeholder = if (activeKeyId == null) "搜索模型 · 自动轮换" else "搜索模型 · 固定 Key",
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.1f)))
                if (filteredChoices.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("没有匹配的模型", color = PaperDim, fontSize = 9.5.sp)
                    }
                } else {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        items(filteredChoices, key = { it.stableKey }) { choice ->
                            val isSelected = choice.stableKey == selected?.stableKey && activeKeyId == selected?.fixedKeyId
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .background(if (isSelected) NikonYellow.copy(alpha = 0.1f) else Color.Transparent)
                                    .clickable { onSelect(choice.copy(fixedKeyId = activeKeyId)) }
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        choice.displayName,
                                        color = if (isSelected) NikonYellow else Paper,
                                        fontSize = 10.5.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${choice.provider.name} · ${choice.model.capabilities.labels.joinToString(" / ")}",
                                        color = PaperDim,
                                        fontSize = 8.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (isSelected) {
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = NikonYellow, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CascadeSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .height(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Ink)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = PaperDim, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = Paper, fontSize = 10.sp),
            cursorBrush = SolidColor(NikonYellow),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            color = PaperDim,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
private fun LocalAdjustmentButton(session: PhotoEditorSession) {
    ToolPill(text = "局部", selected = false, onClick = { session.editLocalMask(openAdjustments = true) })
}

@Composable
fun AiMaskEditorPanel(session: PhotoEditorSession) {
    val layer = session.selectedAiLayer ?: return
    val mask = layer.mask ?: return
    var before by remember(mask.id) { mutableStateOf<AiEditSnapshot?>(null) }
    val brush = mask.shape == AiMaskShape.BRUSH
    val controls = buildList {
        if (brush) addAll(listOf("大小", "硬度", "光滑"))
        add("羽化")
        if (mask.purpose != MaskPurpose.INPAINT) add("密度")
    }
    var parameter by remember(mask.shape, mask.purpose) { mutableStateOf(controls.first()) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (session.activeMaskTool == MaskTool.SHAPE) {
                AiCompactSelect(Modifier.weight(1.2f), mask.purpose.label, MaskPurpose.entries, { it.label }, true,
                    onSelect = { purpose ->
                        session.changeMask { it.copy(purpose = purpose) }
                        session.maskTool = MaskTool.SHAPE
                        session.maskPreview = if (purpose == MaskPurpose.REVEAL) MaskPreview.RESULT else MaskPreview.OVERLAY
                    })
                AiCompactSelect(Modifier.weight(1f), mask.shape.label, AiMaskShape.entries, { it.label }, true,
                    onSelect = { session.setAiMaskShape(layer.id, it) })
            } else {
                Text("局部 · " + layer.name, color = NikonYellow, fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(2.2f))
            }
            AiCompactSelect(Modifier.weight(1f), session.maskPreview.label, MaskPreview.entries, { it.label }, true,
                onSelect = { session.maskPreview = it })
            IconButton({ session.changeMask { it.copy(enabled = !it.enabled) } }, modifier = Modifier.size(38.dp)) {
                Icon(if (mask.enabled) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                    if (mask.enabled) "停用蒙版" else "启用蒙版", tint = if (mask.enabled) NikonYellow else Ember)
            }
            IconButton({ session.removeAiMask(layer.id) }, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Rounded.DeleteOutline, "删除蒙版", tint = Ember)
            }
        }
        if (mask.purpose == MaskPurpose.LOCAL) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                MaskTool.entries.forEach { tool ->
                    TextButton({
                        session.maskTool = tool
                        session.maskPreview = if (tool == MaskTool.SHAPE) MaskPreview.OVERLAY else MaskPreview.RESULT
                    }, modifier = Modifier.height(36.dp)) {
                        Text(tool.label, color = if (session.activeMaskTool == tool) NikonYellow else PaperDim, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!mask.enabled) Text("已停用", color = Ember, fontSize = 11.sp)
                else if (mask.emptyBrush) Text("请先涂抹", color = PaperDim, fontSize = 11.sp)
                else if (!mask.adjustments.isIdentity()) TextButton({ session.updateAdjustment(EditorState()) }, Modifier.height(36.dp)) {
                    Text("重置局部", fontSize = 11.sp)
                }
            }
            when (session.activeMaskTool) {
                MaskTool.ADJUST -> { AdjustPanel(session); return@Column }
                MaskTool.BEAUTY -> { BeautyPanel(session); return@Column }
                MaskTool.SHAPE -> Unit
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (brush) {
                TextButton({ session.brushTransform = false; session.brushErase = false }) {
                    Text("涂抹", color = if (!session.brushErase && !session.brushTransform) NikonYellow else PaperDim)
                }
                TextButton({ session.brushTransform = false; session.brushErase = true }, enabled = !mask.emptyBrush) {
                    Text("擦除", color = if (session.brushErase && !session.brushTransform) NikonYellow else PaperDim)
                }
                TextButton({ session.brushTransform = true }, enabled = !mask.emptyBrush) {
                    Text("变换", color = if (session.brushTransform) NikonYellow else PaperDim)
                }
                TextButton({ session.resetAiMaskBrush(layer.id); session.brushTransform = false; session.brushErase = false }) {
                    Text("清空", color = PaperDim)
                }
            }
            TextButton({ session.toggleAiMaskInverted(layer.id) }) { Text("反向", color = if (mask.inverted) NikonYellow else PaperDim) }
            if (!brush) Text("双指缩放与平移", color = PaperDim, fontSize = 11.sp)
        }
        if (controls.size > 1) LazyRow(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(controls) { ToolPill(text = it, selected = parameter == it, compact = true, onClick = { parameter = it }) }
        }
        val value = when (parameter) {
            "大小" -> mask.strokeWidth
            "硬度" -> mask.hardness
            "光滑" -> mask.smooth
            "密度" -> mask.density
            else -> mask.feather
        }
        val range = when (parameter) {
            "大小" -> .005f.. .45f
            else -> 0f..1f
        }
        MaskSliderRow(parameter, value, range, "${(value * 100).roundToInt()}%",
            onStart = { if (before == null) before = session.aiEditSnapshot() },
            onChange = { v -> session.updateAiMaskLive(layer.id) {
                when (parameter) {
                    "大小" -> it.copy(strokeWidth = v)
                    "硬度" -> it.copy(hardness = v)
                    "光滑" -> it.copy(smooth = v)
                    "密度" -> it.copy(density = v)
                    else -> it.copy(feather = v)
                }
            } },
            onFinished = { before?.let(session::recordAiGesture); before = null })
    }
}

@Composable
private fun MaskSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onStart: () -> Unit,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = PaperDim, fontSize = 10.5.sp, modifier = Modifier.width(72.dp))
        Slider(
            value = value,
            onValueChange = {
                onStart()
                onChange(it)
            },
            onValueChangeFinished = onFinished,
            valueRange = range,
            colors = editorSliderColors(),
            modifier = Modifier.weight(1f).height(36.dp),
        )
        Text(
            valueText,
            color = Paper,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            modifier = Modifier.width(42.dp),
        )
    }
}

@Composable
private fun SavePromptPresetDialog(
    prompt: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = InkRaised,
        title = { Text("保存提示词预设", color = Paper, fontSize = 16.sp) },
        text = {
            Column {
                Text("当前提示词会保存到本机，之后可在提示词预设下拉框中直接选择。", color = PaperDim, fontSize = 11.sp, lineHeight = 16.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("预设名称（可选）", fontSize = 11.5.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (prompt.isNotBlank()) onSave(name) }) {
                Text("保存", color = NikonYellow)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = PaperDim) } },
    )
}

@Composable
private fun ToolPill(
    text: String,
    selected: Boolean,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .height(if (compact) 36.dp else 40.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) NikonYellow else InkRaised)
            .border(1.dp, if (selected) NikonYellow else InkLine, RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 10.dp else 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) Color(0xFF161200) else PaperDim,
            fontSize = if (compact) 10.2.sp else 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun editorSliderColors() = SliderDefaults.colors(
    thumbColor = NikonYellow,
    activeTrackColor = NikonYellow,
    inactiveTrackColor = InkLine,
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent,
)

private fun formatSigned(value: Float): String {
    val rounded = value.roundToInt()
    return if (rounded > 0) "+$rounded" else "$rounded"
}

private val TEXT_COLORS = listOf(
    0xFFFFFFFFL,
    0xFF17171AL,
    0xFFFDE804L,
    0xFFFF7A6BL,
    0xFF6FE0A8L,
    0xFFFF8FB3L,
    0xFF7BC6FFL,
    0xFFFFB55CL,
)

private val AI_RATIOS = listOf("1:1", "3:2", "2:3", "3:4", "4:3", "16:9", "9:16")
