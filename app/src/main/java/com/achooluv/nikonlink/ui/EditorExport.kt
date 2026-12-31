package com.achooluv.nikonlink.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class OutputFormat(val ext: String, val mime: String, val format: Bitmap.CompressFormat) {
    JPEG("jpg", "image/jpeg", Bitmap.CompressFormat.JPEG),
    PNG("png", "image/png", Bitmap.CompressFormat.PNG),
    WEBP("webp", "image/webp", Bitmap.CompressFormat.WEBP),
}

internal data class ExportOptions(
    val format: OutputFormat = OutputFormat.JPEG,
    val maxSide: Int = Int.MAX_VALUE,
    val quality: Int = 95,
    val exif: Boolean = false,
    val gps: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorExportSheet(
    initial: ExportOptions, hasSource: Boolean, hasDraft: Boolean, close: () -> Unit,
    draft: () -> Unit, batch: (ExportOptions) -> Unit, save: (ExportOptions) -> Unit,
) {
    var options by remember { mutableStateOf(if (hasSource) initial else initial.copy(exif = false, gps = false)) }
    val sizes = mapOf(Int.MAX_VALUE to "原始尺寸", 4096 to "最长边 4K", 2048 to "最长边 2K")
    ModalBottomSheet(onDismissRequest = close, containerColor = InkRaised) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("导出到相册", style = MaterialTheme.typography.titleLarge)
            ExportChoice("尺寸", sizes.getValue(options.maxSide), sizes.values.toList()) { name ->
                options = options.copy(maxSide = sizes.entries.first { it.value == name }.key)
            }
            ExportChoice("格式", options.format.name, OutputFormat.entries.map { it.name }) {
                options = options.copy(format = OutputFormat.valueOf(it))
            }
            if (options.format != OutputFormat.PNG) {
                Text("画质  "+options.quality+"%")
                Slider(options.quality.toFloat(), { options = options.copy(quality = it.toInt()) }, valueRange = 60f..100f)
            }
            if (hasSource && options.format == OutputFormat.JPEG) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("保留拍摄参数", Modifier.weight(1f))
                    Switch(options.exif, { options = options.copy(exif = it, gps = false) })
                }
                if (options.exif) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("包含 GPS 位置", Modifier.weight(1f))
                    Switch(options.gps, { options = options.copy(gps = it) })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(draft) { Text(if (hasDraft) "覆盖上次草稿" else "保存草稿") }
                TextButton({ batch(options) }) { Text("批量套用调色…") }
            }
            Button(onClick = { save(options) }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) { Text("保存副本") }
        }
    }
}

@Composable
private fun ExportChoice(label: String, current: String, options: List<String>, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box {
            TextButton({ open = true }) { Text(current + "  ▾") }
            DropdownMenu(open, { open = false }) {
                options.forEach { DropdownMenuItem({ Text(it) }, { select(it); open = false }) }
            }
        }
    }
}

internal suspend fun saveEditorImage(context: Context, image: Bitmap, options: ExportOptions, original: Uri?) =
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "NikonLink_Edit_" + System.currentTimeMillis() + "." + options.format.ext)
            put(MediaStore.Images.Media.MIME_TYPE, options.format.mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NikonLink")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        var published = false
        try {
            check(resolver.openOutputStream(uri)?.use { image.compress(options.format.format, options.quality, it) } == true)
            if (options.format == OutputFormat.JPEG && original != null && options.exif) {
                val src = resolver.openInputStream(original)?.use { ExifInterface(it) } ?: error("无法读取拍摄参数")
                val tags = mutableListOf("Make", "Model", "LensModel", "FNumber", "ExposureTime", "ISOSpeedRatings",
                    "FocalLength", "DateTimeOriginal", "DateTimeDigitized", "ExposureBiasValue", "WhiteBalance")
                if (options.gps) tags.addAll(listOf("GPSLatitude", "GPSLongitude", "GPSLatitudeRef", "GPSLongitudeRef"))
                resolver.openFileDescriptor(uri, "rw")?.use { file ->
                    val dst = ExifInterface(file.fileDescriptor)
                    tags.forEach { key -> src.getAttribute(key)?.let { dst.setAttribute(key, it) } }
                    dst.saveAttributes()
                } ?: error("无法写入拍摄参数")
            }
            published = resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) > 0
            published
        } finally {
            if (!published) resolver.delete(uri, null, null)
        }
    }
