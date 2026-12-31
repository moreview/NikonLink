package com.achooluv.nikonlink.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.achooluv.nikonlink.ConnState
import com.achooluv.nikonlink.NikonLinkRepository
import com.achooluv.nikonlink.PhoneMedia
import com.achooluv.nikonlink.camera.CameraFile
import com.achooluv.nikonlink.camera.FileKind
import com.achooluv.nikonlink.camera.formatBytes
import com.achooluv.nikonlink.camera.formatEta
import com.achooluv.nikonlink.camera.formatSpeed
import com.achooluv.nikonlink.data.BrowseDisplayMode
import com.achooluv.nikonlink.data.BrowseSort

private enum class LibraryFilter(val label: String) {
    ALL("全部"),
    NEW("未下载"),
    PHOTO("照片"),
    VIDEO("视频"),
    RAW("RAW"),
    MARKED("相机标记"),
}

private enum class BrowseSource(val label: String) {
    CAMERA("相机机内"),
    PHONE("手机机内"),
}

/**
 * Bounded bitmap cache for the grid. Evicted cells fall back to the repository's
 * byte cache and are decoded again on demand, so scrolling a 5000-shot card
 * cannot balloon into hundreds of megabytes of bitmaps.
 */
private object BrowseThumbCache {
    val store = ThumbStore<Int>()
}

private object PhoneThumbCache {
    val store = ThumbStore<String>()
}

private class ThumbStore<K>(private val maxBytes: Long = 32L * 1024 * 1024) {
    /**
     * One snapshot state per handle: a freshly decoded bitmap only invalidates the
     * cell that owns it, instead of every visible cell (a single SnapshotStateMap
     * would invalidate all readers on each put).
     */
    private val states = HashMap<K, MutableState<Bitmap?>>()
    private val order = LinkedHashMap<K, Long>(32, 0.75f, true)
    private var used = 0L

    fun state(handle: K): MutableState<Bitmap?> =
        states.getOrPut(handle) { mutableStateOf(null) }

    fun peek(handle: K): Bitmap? = states[handle]?.value

    fun put(handle: K, bitmap: Bitmap) {
        val size = bitmap.byteCount.toLong()
        used += size - (order[handle] ?: 0L)
        order[handle] = size
        state(handle).value = bitmap
        trim()
    }

    fun markEmpty(handle: K) {
        states.remove(handle)?.value = null
        order.remove(handle)?.let { used -= it }
    }

    private fun trim() {
        val iterator = order.entries.iterator()
        while (used > maxBytes && order.size > 1 && iterator.hasNext()) {
            val oldest = iterator.next()
            used -= oldest.value
            states.remove(oldest.key)?.value = null
            iterator.remove()
        }
    }
}

@Immutable
private data class LibraryItem(
    val key: String,
    val files: List<CameraFile>,
    val primary: CameraFile,
    val badge: String,
) {
    val name: String get() = primary.name
    val size: Long get() = files.sumOf { it.size }
}

private fun buildItems(source: List<CameraFile>, sort: BrowseSort): List<LibraryItem> {
    val grouped = source.groupBy { it.name.substringBeforeLast('.', it.name) }
        .map { (key, group) ->
            val jpg = group.firstOrNull { it.kind == FileKind.JPEG }
            val raw = group.firstOrNull { it.kind == FileKind.RAW }
            val movie = group.firstOrNull { it.kind == FileKind.MOVIE }
            when {
                movie != null -> LibraryItem(key, group, movie, "MOV")
                jpg != null && raw != null -> LibraryItem(key, group, jpg, "RAW+JPG")
                raw != null -> LibraryItem(key, group, raw, "RAW")
                else -> LibraryItem(key, group, group.first(), "JPG")
            }
        }
    return sort.sort(
        grouped,
        timeOf = { it.primary.captureTime },
        nameOf = { it.name },
    )
}

@Composable
internal fun BrowseScreen(repo: NikonLinkRepository, onEdit: (android.net.Uri) -> Unit, onView: (GallerySet) -> Unit) {
    val state by repo.state.collectAsStateWithLifecycle()
    val files by repo.files.collectAsStateWithLifecycle()
    val busy by repo.libraryBusy.collectAsStateWithLifecycle()
    val hasMore by repo.hasMore.collectAsStateWithLifecycle()
    val importsRev by repo.importsVersion.collectAsStateWithLifecycle()
    val queue by repo.transferQueue.collectAsStateWithLifecycle()
    val queueBusy by repo.queueBusy.collectAsStateWithLifecycle()
    val queueSupported by repo.queueSupported.collectAsStateWithLifecycle()
    val deleting by remember(repo) { repo.deleteState.map { it.active }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = false)
    val transferHandles by repo.transferHandles.collectAsStateWithLifecycle()
    val phoneFiles by repo.phoneFiles.collectAsStateWithLifecycle()
    val phoneBusy by repo.phoneBusy.collectAsStateWithLifecycle()
    val defaultSort by repo.settings.browseSort.collectAsStateWithLifecycle()
    var browseSort by remember(defaultSort) { mutableStateOf(defaultSort) }
    val browseDisplayMode by repo.settings.browseDisplayMode.collectAsStateWithLifecycle()
    val browseColumns by repo.settings.browseColumns.collectAsStateWithLifecycle()
    val downloadLocation by repo.settings.downloadLocation.collectAsStateWithLifecycle()
    val customDownloadPath by repo.settings.customDownloadPath.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    var browseSource by rememberSaveable { mutableStateOf(BrowseSource.CAMERA) }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var selection by remember { mutableStateOf(setOf<String>()) }
    var pendingDelete by remember { mutableStateOf<List<CameraFile>?>(null) }
    val thumbs = BrowseThumbCache.store
    val showBadges by repo.settings.showFileBadges.collectAsStateWithLifecycle()
    val rawThumbs by repo.settings.showRawThumbnails.collectAsStateWithLifecycle()

    val connected = state is ConnState.Connected
    val connecting = state is ConnState.Connecting || state is ConnState.Reconnecting
    // Grouping is independent of download state; rebuilding it on every finished
    // file would re-group the whole page once per transfer.
    val items = remember(files, browseSort) { buildItems(files, browseSort) }
    val queueItems = remember(queue, browseSort) { buildItems(queue, browseSort) }
    val sortedPhoneFiles = remember(phoneFiles, browseSort) {
        browseSort.sort(phoneFiles, timeOf = { it.modifiedAt }, nameOf = { it.name })
    }
    val largePreview = browseDisplayMode == BrowseDisplayMode.CAROUSEL
    val marked = filter == LibraryFilter.MARKED
    val source = if (marked) queueItems else items
    val importedKeys = remember(source, importsRev) {
        source
            .filter { item -> item.files.all { repo.isImported(it) } }
            .map { it.key }
            .toSet()
    }
    val visible = remember(source, filter, importedKeys) {
        source.filter { item ->
            when (filter) {
                LibraryFilter.ALL, LibraryFilter.MARKED -> true
                LibraryFilter.NEW -> item.files.any { !repo.isImported(it) }
                LibraryFilter.PHOTO -> item.files.any { it.kind == FileKind.JPEG }
                LibraryFilter.VIDEO -> item.files.any { it.kind == FileKind.MOVIE }
                LibraryFilter.RAW -> item.files.any { it.kind == FileKind.RAW }
            }
        }
    }
    val selectedItems = remember(visible, selection) {
        visible.filter { it.key in selection }
    }

    LaunchedEffect(filter, connected, browseSource) {
        selection = emptySet()
        if (browseSource == BrowseSource.CAMERA) {
            if (connected && filter == LibraryFilter.MARKED) repo.refreshTransferQueue()
        }
    }
    LaunchedEffect(browseSource, importsRev, downloadLocation, customDownloadPath) {
        if (browseSource == BrowseSource.PHONE) repo.refreshPhoneLibrary()
    }

    fun openGallery(id: String) {
        val entries = if (browseSource == BrowseSource.PHONE) {
            sortedPhoneFiles.filter { it.kind == FileKind.JPEG }.map { GalleryPhoto(it.uri, it.name, android.net.Uri.parse(it.uri)) }
        } else visible.mapNotNull { item ->
            item.files.firstOrNull { it.kind == FileKind.JPEG }?.let { GalleryPhoto(item.key, it.name, camera = it) }
        }
        val index = entries.indexOfFirst { it.id == id }
        if (index >= 0) onView(GallerySet(entries, index))
    }
    androidx.activity.compose.BackHandler(enabled = selection.isNotEmpty()) { selection = emptySet() }
    val toggleCameraSelection: (LibraryItem) -> Unit = { item ->
        selection = if (item.key in selection) selection - item.key else selection + item.key
    }
    val cameraThumbnail: suspend (LibraryItem) -> ByteArray? = { item ->
        repo.thumbnail(item.primary.handle)
            ?: if (item.primary.kind == FileKind.MOVIE && repo.isImported(item.primary)) {
                repo.videoPoster(item.primary.name)
            } else null
    }
    val cameraPlayAction: (LibraryItem) -> (() -> Unit)? = { item ->
        if (item.key in importedKeys && !busy && item.primary.kind != FileKind.RAW) {
            val action: () -> Unit = {
                if (item.primary.kind == FileKind.MOVIE) {
                    scope.launch {
                        if (!repo.openMedia(item.primary)) {
                            android.widget.Toast.makeText(
                                context,
                                "找不到本地文件，请先下载",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                } else {
                    val jpg = item.files.firstOrNull { it.kind == FileKind.JPEG }
                        ?: item.primary.takeIf { it.kind == FileKind.JPEG }
                    scope.launch {
                        val uri = jpg?.let { repo.imageUriFor(it) }
                        if (uri == null) {
                            android.widget.Toast.makeText(
                                context,
                                "这条没有本地 JPG，无法修图",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        } else onEdit(uri)
                    }
                }
            }
            action
        } else null
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("浏览", color = Paper, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = { repo.settings.setShowFileBadges(!showBadges) },
                modifier = Modifier.browseTool(showBadges),
            ) {
                Icon(Icons.Rounded.Sell, if (showBadges) "隐藏格式标签" else "显示格式标签",
                    tint = if (showBadges) NikonYellow else PaperDim, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(4.dp))
            BrowseMenuButton(
                icon = when (browseDisplayMode) {
                    BrowseDisplayMode.GRID -> Icons.Rounded.GridView
                    BrowseDisplayMode.CAROUSEL -> Icons.Rounded.ViewCarousel
                    BrowseDisplayMode.LIST -> Icons.Rounded.ViewList
                },
                title = "显示模式", selected = browseDisplayMode, options = BrowseDisplayMode.entries,
                label = { it.label }, onSelect = repo.settings::setBrowseDisplayMode,
            )
            Spacer(Modifier.width(4.dp))
            BrowseMenuButton(
                icon = Icons.AutoMirrored.Rounded.Sort, title = "排序", selected = browseSort,
                options = BrowseSort.entries, label = { it.label }, onSelect = { browseSort = it },
            )
            Spacer(Modifier.width(4.dp))
            BrowseRefreshButton(
                source = browseSource,
                connected = connected,
                busy = if (browseSource == BrowseSource.CAMERA) busy || queueBusy || connecting else phoneBusy,
                onClick = {
                    when {
                        browseSource == BrowseSource.PHONE -> repo.refreshPhoneLibrary()
                        connected -> {
                            if (filter == LibraryFilter.MARKED) repo.refreshTransferQueue()
                            else repo.refreshLibrary()
                        }
                        !connecting -> repo.connect()
                    }
                },
            )
            Spacer(Modifier.width(4.dp))
            BrowseSourceButton(
                source = browseSource,
                onChange = {
                    if (browseSource != it) {
                        browseSource = it
                        selection = emptySet()
                    }
                },
            )
        }

        if (browseSource == BrowseSource.CAMERA) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryFilter.entries.forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(f.label, fontSize = 11.sp) },
                        modifier = Modifier.height(30.dp),
                        shape = RoundedCornerShape(9.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = NikonLinkTheme.colors.card,
                            labelColor = PaperDim,
                            selectedContainerColor = NikonYellow,
                            selectedLabelColor = Color(0xFF161200),
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = filter == f,
                            borderColor = NikonLinkTheme.colors.line,
                            selectedBorderColor = NikonYellow,
                        ),
                    )
                }
                if (connected && visible.isNotEmpty()) {
                    TextButton(
                        onClick = { selection = visible.map { it.key }.toSet() },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.height(30.dp),
                    ) {
                        Text("全选", color = NikonYellow, fontSize = 11.sp)
                    }
                }
            }
        } else {
            Spacer(Modifier.height(8.dp))
        }

        key(browseSource, filter, browseSort, browseDisplayMode) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (browseSource == BrowseSource.PHONE) {
                    when {
                        sortedPhoneFiles.isEmpty() && phoneBusy -> LibraryLoading(browseDisplayMode, browseColumns)
                        sortedPhoneFiles.isEmpty() -> EmptyState(
                            "手机里还没有下载文件",
                            "下载位置为 ${downloadLocation.summary(customDownloadPath)}，下载后可在此刷新。",
                        )
                        else -> MediaLibrary(sortedPhoneFiles, browseDisplayMode, browseColumns, { it.uri }) { media ->
                            val open: () -> Unit = {
                                scope.launch {
                                    if (!repo.openPhoneMedia(media)) {
                                        android.widget.Toast.makeText(context, "无法打开该文件", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            val movie = media.kind == FileKind.MOVIE
                            MediaCell(
                                mode = browseDisplayMode,
                                columns = browseColumns,
                                name = media.name,
                                size = media.size,
                                badge = phoneBadge(media.kind).takeIf { showBadges },
                                bitmap = rememberPhoneThumbnail(media, PhoneThumbCache.store, repo, largePreview),
                                movie = movie,
                                onClick = if (media.kind == FileKind.JPEG) ({ openGallery(media.uri) }) else open,
                                action = when (media.kind) {
                                    FileKind.MOVIE -> open
                                    FileKind.JPEG -> ({ onEdit(android.net.Uri.parse(media.uri)) })
                                    else -> null
                                },
                            )
                        }
                    }
                } else if (!connected) {
                    EmptyState("先连接相机", "连接成功后，这里会显示存储卡里的照片、视频与 RAW。")
                } else if (visible.isEmpty() && (if (marked) queueBusy else busy)) {
                    LibraryLoading(browseDisplayMode, browseColumns)
                } else if (visible.isEmpty()) {
                    if (marked) {
                        EmptyState(
                            if (queueSupported) "相机上没有标记" else "这台相机不支持标记队列",
                            if (queueSupported) "在相机上按 i 键（或回放菜单）选择「发送到智能设备」，再回来点右上角刷新。"
                            else "改用「全部」手动挑选，或在设置里打开自动拉取。",
                        )
                    } else {
                        EmptyState("没有可下载的文件", "换个筛选条件，或在相机上拍一张再刷新。")
                    }
                } else {
                    MediaLibrary(
                        files = visible,
                        mode = browseDisplayMode,
                        columns = browseColumns,
                        fileKey = { it.key },
                        hasMore = hasMore && !marked,
                        busy = busy,
                        onLoadMore = { repo.loadMore() },
                    ) { item ->
                        MediaCell(
                            mode = browseDisplayMode,
                            columns = browseColumns,
                            name = item.name,
                            size = item.size,
                            badge = item.badge.takeIf { showBadges },
                            bitmap = if (item.primary.kind == FileKind.RAW && !rawThumbs) null else {
                                rememberCameraThumbnail(item, thumbs, largePreview) { cameraThumbnail(item) }
                            },
                            movie = item.primary.kind == FileKind.MOVIE,
                            onClick = {
                                if (selection.isNotEmpty() || item.primary.kind != FileKind.JPEG) toggleCameraSelection(item)
                                else openGallery(item.key)
                            },
                            onLongClick = { toggleCameraSelection(item) },
                            action = cameraPlayAction(item),
                            selected = item.key in selection,
                            imported = item.key in importedKeys,
                            downloading = item.files.any { it.handle in transferHandles },
                            enabled = !busy && !deleting,
                        )
                    }
                }
            }
        }

        TransferStatusArea(repo)
        DeleteStatusHost(repo)
        if (selection.isNotEmpty()) {
            SelectionBar(
                count = selection.size,
                bytes = selectedItems.sumOf { it.size },
                onClear = { selection = emptySet() },
                enabled = !busy && !deleting,
                onDownload = {
                    repo.download(selectedItems.flatMap { it.files })
                    selection = emptySet()
                },
                onDelete = {
                    pendingDelete = selectedItems.flatMap { it.files }
                },
            )
        }

        pendingDelete?.let { files ->
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                containerColor = InkRaised,
                title = {
                    Text(
                        "从相机删除 ${files.size} 个文件？",
                        color = Paper, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        files.take(8).chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth()) {
                                pair.forEach { file ->
                                    Text(
                                        file.name,
                                        color = PaperDim, fontSize = 12.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        if (files.size > 8) {
                            Text("等 ${files.size} 个文件", color = PaperDim, fontSize = 11.sp)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        repo.deleteFromCamera(files, repo.settings.deleteLocalCopies.value)
                        selection = emptySet()
                        pendingDelete = null
                    }) {
                        Text("删除", color = Ember, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDelete = null }) {
                        Text("取消", color = PaperDim)
                    }
                },
            )
        }
    }
}

@Composable
private fun BrowseRefreshButton(
    source: BrowseSource,
    connected: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
) {
    when {
        busy -> Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = NikonYellow,
            )
        }
        else -> {
            val offline = source == BrowseSource.CAMERA && !connected
            IconButton(onClick = onClick, modifier = Modifier.browseTool(false)) {
                Icon(
                    if (offline) Icons.Rounded.WifiOff else Icons.Rounded.Refresh,
                    when {
                        offline -> "相机未连接，点击重新连接"
                        source == BrowseSource.PHONE -> "刷新手机文件"
                        else -> "刷新相机"
                    },
                    tint = if (offline) PaperDim else Paper, modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}

@Composable
private fun Modifier.browseTool(active: Boolean) = size(40.dp)
    .clip(RoundedCornerShape(11.dp))
    .background(if (active) NikonYellow.copy(alpha = 0.16f) else InkRaised)

@Composable
private fun <T> BrowseMenuButton(
    icon: ImageVector, title: String, selected: T, options: List<T>,
    label: (T) -> String, onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.browseTool(expanded),
        ) {
            Icon(
                icon,
                contentDescription = title + "：" + label(selected),
                tint = if (expanded) NikonYellow else Paper,
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(InkRaised),
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            label(option),
                            color = if (option == selected) NikonYellow else Paper,
                            fontSize = 13.sp,
                            fontWeight = if (option == selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                    trailingIcon = {
                        if (option == selected) {
                            Icon(Icons.Rounded.Check, contentDescription = "已选中", tint = NikonYellow)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun BrowseSourceButton(
    source: BrowseSource,
    onChange: (BrowseSource) -> Unit,
) {
    val phone = source == BrowseSource.PHONE
    IconButton(
        onClick = { onChange(if (phone) BrowseSource.CAMERA else BrowseSource.PHONE) },
        modifier = Modifier.browseTool(phone),
    ) {
        Icon(
            imageVector = if (phone) Icons.Rounded.Smartphone else Icons.Rounded.PhotoCamera,
            contentDescription = "当前：${source.label}，点击切换存储位置",
            tint = if (phone) NikonYellow else Paper,
            modifier = Modifier.size(20.dp),
        )
    }
}

private fun phoneBadge(kind: FileKind): String = when (kind) {
    FileKind.MOVIE -> "MOV"
    FileKind.RAW -> "RAW"
    FileKind.JPEG -> "JPG"
    FileKind.OTHER -> "IMG"
}

@Composable
private fun <T> MediaLibrary(
    files: List<T>,
    mode: BrowseDisplayMode,
    columns: Int,
    fileKey: (T) -> String,
    hasMore: Boolean = false,
    busy: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
    content: @Composable (T) -> Unit,
) {
    // Both sources keep the same item identity across refreshes and pagination.
    val padding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 16.dp)
    val footer: @Composable () -> Unit = {
        if (hasMore && onLoadMore != null) {
            TextButton(onClick = onLoadMore, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "加载中…" else "加载更多", color = NikonYellow, fontSize = 13.sp)
            }
        }
    }
    when (mode) {
        BrowseDisplayMode.GRID -> {
            val gap = if (columns >= 4) 2.dp else 4.dp
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding,
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                items(files, key = fileKey) { content(it) }
                if (hasMore) item(span = { GridItemSpan(maxLineSpan) }) { footer() }
            }
        }
        BrowseDisplayMode.LIST -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            lazyItems(files, key = fileKey) { content(it) }
            if (hasMore) item { footer() }
        }
        BrowseDisplayMode.CAROUSEL -> {
            val pager = rememberPagerState { files.size }
            Column(Modifier.fillMaxSize().padding(bottom = 8.dp)) {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    pageSpacing = 12.dp,
                    key = { fileKey(files[it]) },
                ) { page ->
                    Box(Modifier.fillMaxSize()) {
                        content(files[page])
                        Text(
                            "${page + 1} / ${files.size}",
                            color = Paper,
                            fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                                .background(Color(0xAA000000), RoundedCornerShape(8.dp))
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
                if (pager.currentPage == files.lastIndex) footer()
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun MediaCell(
    mode: BrowseDisplayMode,
    columns: Int,
    name: String,
    size: Long,
    badge: String?,
    bitmap: Bitmap?,
    movie: Boolean,
    onClick: () -> Unit,
    action: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    imported: Boolean? = null,
    downloading: Boolean = false,
    enabled: Boolean = true,
) {
    val grid = mode == BrowseDisplayMode.GRID
    val compact = grid && columns >= 4
    val radius = if (compact) 5.dp else if (grid) 8.dp else 14.dp
    val shape = RoundedCornerShape(radius)
    val frame = Modifier.clip(shape)
        .background(if (selected) NikonYellow.copy(alpha = 0.08f) else InkCard)
        .border(if (selected) 2.dp else 1.dp, if (selected) NikonYellow else InkLine, shape)
        .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)
    val image: @Composable (Modifier) -> Unit = { bounds ->
        Box(bounds, contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(
                    bitmap.asImageBitmap(), name, Modifier.fillMaxSize(),
                    contentScale = if (mode == BrowseDisplayMode.CAROUSEL) ContentScale.Fit else ContentScale.Crop,
                )
            } else {
                Text(name.substringAfterLast('.', "IMG").uppercase(), color = PaperDim, fontSize = 11.sp)
            }
        }
    }
    val button: @Composable () -> Unit = {
        if (action != null) {
            IconButton(onClick = action, modifier = Modifier.size(if (grid) 32.dp else 44.dp)) {
                Icon(
                    if (movie) Icons.Rounded.PlayArrow else Icons.Rounded.AutoFixHigh,
                    contentDescription = if (movie) "播放视频" else "修图",
                    tint = NikonYellow,
                    modifier = Modifier.size(if (grid) 17.dp else 21.dp),
                )
            }
        }
    }
    val details: @Composable (Modifier) -> Unit = { bounds ->
        Row(bounds, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    name, color = Paper, fontSize = if (grid) 9.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = if (grid) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    formatBytes(size), color = PaperDim, fontSize = if (grid) 8.5.sp else 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (!grid && imported != null) {
                    Text(
                        when {
                            downloading -> "下载中"
                            imported -> "已下载"
                            else -> "未下载"
                        },
                        color = when {
                            downloading -> NikonYellow
                            imported -> Mint
                            else -> PaperDim
                        },
                        fontSize = 11.sp,
                    )
                }
            }
            if (!grid && selected) Icon(Icons.Rounded.Check, "已选择", tint = NikonYellow, modifier = Modifier.size(20.dp))
            button()
        }
    }
    when (mode) {
        BrowseDisplayMode.LIST -> Row(
            Modifier.fillMaxWidth().then(frame).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(68.dp).clip(RoundedCornerShape(9.dp)).background(Ink)) {
                image(Modifier.fillMaxSize())
                if (badge != null) Box(Modifier.align(Alignment.BottomStart).padding(3.dp)) { Badge(badge, filled = selected) }
            }
            Spacer(Modifier.width(11.dp))
            details(Modifier.weight(1f))
        }
        BrowseDisplayMode.CAROUSEL -> Column(Modifier.fillMaxSize().then(frame)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                image(Modifier.fillMaxSize())
                if (badge != null) Box(Modifier.padding(10.dp)) { Badge(badge, filled = selected) }
            }
            details(Modifier.fillMaxWidth().background(Color(0xAA000000)).padding(horizontal = 12.dp, vertical = 8.dp))
        }
        BrowseDisplayMode.GRID -> Box(Modifier.aspectRatio(1f).then(frame)) {
            image(Modifier.fillMaxSize())
            val inset = if (compact) 3.dp else 5.dp
            if (!compact || (imported != true && !downloading)) {
                if (badge != null) Box(Modifier.padding(inset)) { Badge(badge, filled = selected) }
            }
            if (imported == true || downloading) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(inset).size(17.dp)
                        .background(Color(0xCC000000), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (downloading) {
                        CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp, color = NikonYellow)
                    } else {
                        Icon(Icons.Rounded.Check, "已下载", tint = Mint, modifier = Modifier.size(13.dp))
                    }
                }
            }
            if (compact) {
                if (action != null) {
                    Box(Modifier.align(Alignment.BottomEnd).background(Color(0xAA000000), CircleShape)) { button() }
                }
            } else {
                details(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xB3000000))
                    .padding(start = 6.dp, top = 2.dp, bottom = 2.dp))
            }
        }
    }
}


@Composable
private fun LibraryLoading(mode: BrowseDisplayMode, columns: Int) {
    if (mode != BrowseDisplayMode.GRID) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = NikonYellow, modifier = Modifier.size(24.dp))
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        userScrollEnabled = false,
    ) {
        items(columns * 3) {
            Box(Modifier.aspectRatio(1f).background(InkCard, RoundedCornerShape(12.dp)))
        }
    }
}

// Large previews live only while the pager composes their pages. Keep the grid cache small.
@Composable
private fun <K> rememberPreview(
    id: K,
    store: ThumbStore<K>,
    large: Boolean,
    load: suspend (Int) -> Bitmap?,
): Bitmap? {
    if (large) {
        return key(id) {
            val cached = store.peek(id)
            val preview by produceState(cached) { value = load(1440) ?: cached }
            preview
        }
    }
    val cached = store.state(id).value
    LaunchedEffect(id, cached == null) {
        if (cached == null) {
            val decoded = load(360)
            if (decoded != null) store.put(id, decoded) else store.markEmpty(id)
        }
    }
    return cached
}

@Composable
private fun rememberPhoneThumbnail(
    item: PhoneMedia,
    store: ThumbStore<String>,
    repo: NikonLinkRepository,
    large: Boolean,
): Bitmap? = rememberPreview(item.uri, store, large) { maxSide ->
    repo.phoneThumbnail(item.uri, maxSide)
}

@Composable
private fun rememberCameraThumbnail(
    item: LibraryItem,
    store: ThumbStore<Int>,
    large: Boolean,
    load: suspend () -> ByteArray?,
): Bitmap? = rememberPreview(item.primary.handle, store, large) { maxSide ->
    val bytes = load() ?: return@rememberPreview null
    withContext(Dispatchers.Default) {
        com.achooluv.nikonlink.util.BitmapDecoding.sampledBytes(bytes, maxSide, Bitmap.Config.RGB_565)
    }
}

@Composable
private fun SelectionBar(
    modifier: Modifier = Modifier,
    count: Int,
    bytes: Long,
    onClear: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean = true,
) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        shape = RoundedCornerShape(20.dp),
        color = InkRaised,
        border = androidx.compose.foundation.BorderStroke(1.dp, NikonLinkTheme.colors.line),
        shadowElevation = 12.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("已选 $count 项", color = Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("共 ${formatBytes(bytes)}", color = PaperDim, fontSize = 11.sp)
            }
            TextButton(onClick = onClear, enabled = enabled) { Text("清空", color = PaperDim, fontSize = 12.sp) }
            TextButton(onClick = onDelete, enabled = enabled) {
                Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(16.dp), tint = Ember)
                Spacer(Modifier.size(4.dp))
                Text("删除", color = Ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = onDownload,
                enabled = enabled,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NikonYellow,
                    contentColor = Color(0xFF161200),
                ),
            ) {
                Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text("下载", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DeleteStatusHost(repo: NikonLinkRepository) {
    val state by repo.deleteState.collectAsStateWithLifecycle()
    DeleteStatusArea(state) { repo.clearDeleteState() }
}

@Composable
private fun DeleteStatusArea(
    state: NikonLinkRepository.DeleteState,
    onClose: () -> Unit,
) {
    if (!state.active && state.message == null) return
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .background(InkCard, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.active) "正在删除" else "删除完成",
                color = Paper, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (state.total > 0) "${state.done}/${state.total}" else "",
                color = PaperDim, fontSize = 11.sp,
            )
            if (!state.active) {
                TextButton(onClick = onClose) { Text("关闭", color = PaperDim, fontSize = 12.sp) }
            }
        }
        if (state.active && state.currentName.isNotBlank()) {
            Text(state.currentName, color = PaperDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        if (state.active) {
            ThinProgress(if (state.total > 0) state.done.toFloat() / state.total else 0f)
        } else {
            Text(
                state.message.orEmpty(),
                color = if (state.failed > 0) Ember else Mint,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun TransferStatusArea(repo: NikonLinkRepository) {
    val progress by repo.progress.collectAsStateWithLifecycle()
    val failed by repo.failedFiles.collectAsStateWithLifecycle()
    val lastUri by repo.lastUri.collectAsStateWithLifecycle()

    if (progress.active) {
        DownloadBanner(
            name = progress.fileName,
            fraction = progress.totalFraction,
            speed = progress.speed,
            eta = formatEta(progress.totalSize - progress.totalBytes, progress.speed),
            index = progress.index,
            count = progress.count,
            onCancel = { repo.cancelDownloads() },
        )
    } else if (progress.message != null && (progress.doneCount > 0 || failed.isNotEmpty())) {
        TransferResultBar(
            message = progress.message ?: "",
            done = progress.doneCount,
            total = progress.doneCount + progress.failedCount,
            failed = failed.size,
            galleryUri = lastUri,
            onRetry = { repo.retryFailed() },
            onDismiss = { repo.clearTransferResult() },
        )
    }
}

@Composable
private fun DownloadBanner(
    name: String,
    fraction: Float,
    speed: Long,
    eta: String,
    index: Int,
    count: Int,
    onCancel: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .background(InkCard, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "正在下载",
                color = Paper, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Text("$index / $count", color = PaperDim, fontSize = 11.sp)
            TextButton(onClick = onCancel) { Text("取消", color = PaperDim, fontSize = 12.sp) }
        }
        if (name.isNotBlank()) {
            Text(name, color = PaperDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        ThinProgress(fraction)
        Spacer(Modifier.height(4.dp))
        Text(
            buildString {
                append("${(fraction * 100).toInt()}% · ${formatSpeed(speed)}")
                if (eta.isNotBlank()) append(" · 剩余 $eta")
            },
            color = NikonLinkTheme.colors.dim,
            fontSize = 10.5.sp,
        )
    }
}

@Composable
private fun TransferResultBar(
    message: String,
    done: Int,
    total: Int,
    failed: Int,
    galleryUri: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .background(InkCard, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "下载完成",
                color = Paper, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            if (total > 0) Text("$done/$total", color = PaperDim, fontSize = 11.sp)
            TextButton(onClick = onDismiss) { Text("关闭", color = PaperDim, fontSize = 12.sp) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                message,
                color = if (failed > 0) Ember else Mint,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (galleryUri != null) {
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(galleryUri),
                                ),
                            )
                        }
                    },
                ) {
                    Text("打开相册", color = NikonYellow, fontSize = 12.sp)
                }
            }
            if (failed > 0) {
                TextButton(onClick = onRetry) {
                    Text("重试失败项", color = Mint, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun EmptyState(title: String, body: String) {
    Column(
        Modifier.fillMaxSize().padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, color = Paper, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(body, color = PaperDim, fontSize = 12.sp, lineHeight = 18.sp)
    }
}


