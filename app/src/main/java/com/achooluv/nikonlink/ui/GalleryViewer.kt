package com.achooluv.nikonlink.ui

import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.achooluv.nikonlink.NikonLinkRepository
import com.achooluv.nikonlink.camera.CameraFile
import com.achooluv.nikonlink.editor.PhotoEngine
import com.achooluv.nikonlink.util.BitmapDecoding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min

internal data class GalleryPhoto(val id: String, val name: String, val uri: Uri? = null, val camera: CameraFile? = null)
internal data class GallerySet(val photos: List<GalleryPhoto>, val start: Int)

@Composable
internal fun GalleryViewer(set: GallerySet, repo: NikonLinkRepository, onClose: () -> Unit,
                           onEdit: (Uri) -> Unit, onCloud: (Uri) -> Unit) {
    val context = LocalContext.current
    val revision by repo.importsVersion.collectAsStateWithLifecycle()
    val downloads by repo.transferHandles.collectAsStateWithLifecycle()
    val pager = rememberPagerState(initialPage = set.start) { set.photos.size }
    var controls by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf<String?>(null) }
    val selected = set.photos[pager.currentPage]
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = zoomed != selected.id, key = { set.photos[it].id }) { index ->
            val item = set.photos[index]
            val file = item.camera
            val imported = remember(revision, item) { file != null && repo.isImported(file) }
            var bitmap by remember(item) { mutableStateOf<Bitmap?>(null) }
            var local by remember(item) { mutableStateOf(item.uri) }
            var exif by remember(item) { mutableStateOf("") }
            var details by remember(item) { mutableStateOf(false) }
            var loading by remember(item) { mutableStateOf(true) }
            LaunchedEffect(item, imported) {
                local = item.uri ?: file?.takeIf { imported }?.let { repo.imageUriFor(it) }
                val uri = local
                bitmap = if (uri != null) PhotoEngine.decode(context, uri, 3072) else file?.let { camera ->
                    repo.thumbnail(camera.handle)?.let { bytes -> withContext(Dispatchers.Default) { BitmapDecoding.sampledBytes(bytes, 2048) } }
                }
                loading = false
                if (uri != null) exif = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.use { stream ->
                        val info = ExifInterface(stream)
                        listOfNotNull(info.getAttribute("Model"), info.getAttribute("LensModel"),
                            info.getAttribute("FNumber")?.let { "ƒ/" + it },
                            info.getAttribute("ExposureTime")?.let { it + "s" },
                            info.getAttribute("ISOSpeedRatings")?.let { "ISO " + it },
                            info.getAttribute("DateTimeOriginal")).joinToString("   ·   ")
                    } }.getOrNull().orEmpty()
                }
            }
            Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
                val photo = bitmap
                if (photo != null) {
                    var zoom by remember(item) { mutableFloatStateOf(1f) }
                    var pan by remember(item) { mutableStateOf(Offset.Zero) }
                    fun changeZoom(next: Float) {
                        zoom = next
                        zoomed = item.id.takeIf { next > 1f }
                    }
                    Image(photo.asImageBitmap(), item.name, Modifier.fillMaxSize()
                        .pointerInput(photo) {
                            detectTapGestures(onTap = { controls = !controls }, onDoubleTap = { point ->
                                val next = if (zoom > 1f) 1f else 2.5f
                                pan = (Offset(size.width / 2f, size.height / 2f) - point) * (next - 1f)
                                changeZoom(next)
                            })
                        }
                        .pointerInput(photo) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.size > 1 || zoom > 1f) {
                                        val next = (zoom * event.calculateZoom()).coerceIn(1f, 12f)
                                        val pivot = event.calculateCentroid(false) - Offset(size.width / 2f, size.height / 2f)
                                        val delta = pivot + (pan - pivot) * (next / zoom) + event.calculatePan()
                                        val fit = min(size.width.toFloat() / photo.width, size.height.toFloat() / photo.height)
                                        val mx = ((photo.width * fit * next - size.width) / 2f).coerceAtLeast(0f)
                                        val my = ((photo.height * fit * next - size.height) / 2f).coerceAtLeast(0f)
                                        if (delta.x.isFinite() && delta.y.isFinite()) pan = Offset(delta.x.coerceIn(-mx, mx), delta.y.coerceIn(-my, my))
                                        changeZoom(next)
                                        event.changes.filter { it.position != it.previousPosition }.forEach { it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y },
                        contentScale = ContentScale.Fit)
                } else if (loading) CircularProgressIndicator(color = NikonYellow) else Text("无法读取预览", color = PaperDim)
                if (controls) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xAA000000))
                    .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (details) Text(exif.ifBlank { "没有可用的拍摄参数" }, color = Paper, fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (local == null) "相机缩略图" else "本地照片", Modifier.weight(1f), color = PaperDim, fontSize = 12.sp)
                        val uri = local
                        if (uri != null) {
                            IconButton({ details = !details }) { Icon(Icons.Rounded.Info, "拍摄参数", tint = Paper) }
                            TextButton({ onCloud(uri) }) { Text("云创") }
                            Button({ onEdit(uri) }) { Text("修图") }
                        } else if (file != null) {
                            Button({ repo.download(listOf(file)) }, enabled = file.handle !in downloads) {
                                Text(if (file.handle in downloads) "下载中…" else "下载 JPG")
                            }
                        }
                    }
                }
            }
        }
        if (controls) Row(Modifier.fillMaxWidth().background(Color(0x88000000)).statusBarsPadding().padding(end = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.Rounded.Close, "关闭", tint = Paper) }
            Text(selected.name, Modifier.weight(1f), color = Paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("" + (pager.currentPage + 1) + " / " + set.photos.size, color = PaperDim, fontSize = 12.sp)
        }
    }
}
