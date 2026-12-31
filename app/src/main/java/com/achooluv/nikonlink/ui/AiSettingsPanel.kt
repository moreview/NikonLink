package com.achooluv.nikonlink.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.achooluv.nikonlink.ai.AI_PROVIDER_TEMPLATES
import com.achooluv.nikonlink.ai.AiAuthMode
import com.achooluv.nikonlink.ai.AiImageProtocol
import com.achooluv.nikonlink.ai.AiKey
import com.achooluv.nikonlink.ai.AiModel
import com.achooluv.nikonlink.ai.AiModelListProtocol
import com.achooluv.nikonlink.ai.AiProvider
import com.achooluv.nikonlink.ai.AiProviderTemplate
import com.achooluv.nikonlink.ai.AiStore
import com.achooluv.nikonlink.ai.defaultPathsFor
import com.achooluv.nikonlink.ai.maskSecret
import kotlinx.coroutines.launch

private data class KeyTarget(
    val providerId: String,
    val keyId: String,
    val keyLabel: String,
)

private data class HeaderActionSpec(
    val icon: ImageVector,
    val contentDescription: String,
    val primary: Boolean = false,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val loading: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
fun AiSettingsPanel(store: AiStore, onBack: () -> Unit) {
    val providers by store.providers.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var expandedProviders by remember { mutableStateOf(setOf<String>()) }
    var expandedKeys by remember { mutableStateOf(setOf<String>()) }
    var showAllModels by remember { mutableStateOf(setOf<String>()) }
    val syncingKeys = remember { mutableStateMapOf<String, Boolean>() }
    val syncingProviders = remember { mutableStateMapOf<String, Boolean>() }

    var providerEditorOpen by remember { mutableStateOf(false) }
    var editingProvider by remember { mutableStateOf<AiProvider?>(null) }
    var deletingProvider by remember { mutableStateOf<AiProvider?>(null) }
    var addingKeyTo by remember { mutableStateOf<AiProvider?>(null) }
    var renamingKey by remember { mutableStateOf<Pair<AiProvider, AiKey>?>(null) }
    var addingModelTo by remember { mutableStateOf<KeyTarget?>(null) }
    var deletingKey by remember { mutableStateOf<Pair<AiProvider, AiKey>?>(null) }

    fun toast(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    fun toggle(set: Set<String>, id: String): Set<String> =
        if (id in set) set - id else set + id

    fun openNewProvider() {
        editingProvider = null
        providerEditorOpen = true
    }

    fun openProviderEditor(provider: AiProvider) {
        editingProvider = provider
        providerEditorOpen = true
    }

    fun closeProviderEditor() {
        providerEditorOpen = false
        editingProvider = null
    }

    fun startKeySync(providerId: String, key: AiKey, prefix: String = "已为「${key.label}」绑定") {
        if (syncingKeys[key.id] == true) return
        syncingKeys[key.id] = true
        scope.launch {
            val result = store.syncKey(providerId, key.id)
            syncingKeys.remove(key.id)
            result.onSuccess { count ->
                toast("$prefix $count 个模型")
            }.onFailure { error ->
                toast(error.message ?: "拉取模型失败")
            }
        }
    }

    var transfer by remember { mutableStateOf("") }
    val saveConfig = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching { withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(store.exportConfig()) }
            } }.isSuccess
            toast(if (ok) "已导出，请妥善保管密钥" else "导出失败")
        }
    }
    val openConfig = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching { withContext(Dispatchers.IO) {
                val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        require(out.size() + n <= 8 * 1024 * 1024)
                        out.write(buffer, 0, n)
                    }
                    out.toByteArray()
                }
                store.importConfig(bytes.toString(Charsets.UTF_8))
            } }.isSuccess
            toast(if (ok) "已导入 AI 服务商" else "导入失败，请检查文件内容或版本")
        }
    }
    if (transfer.isNotEmpty()) AlertDialog(
        onDismissRequest = { transfer = "" }, title = { Text("${transfer} AI 配置") },
        text = { Text(if (transfer == "导出") "文件包含明文 API Key 和请求头，请仅在自己的设备间传递，使用后删除。"
            else "选择文件后将替换全部 AI 服务商、密钥与模型，请先备份。仅导入可信文件，使用前核对地址。") },
        confirmButton = { TextButton(onClick = {
            if (transfer == "导出") saveConfig.launch("NikonLink-AI.json") else openConfig.launch(arrayOf("*/*"))
            transfer = ""
        }) { Text("继续") } }, dismissButton = { TextButton(onClick = { transfer = "" }) { Text("取消") } },
    )
    if (providerEditorOpen) {
        BackHandler(onBack = ::closeProviderEditor)
        ProviderEditorPage(
            provider = editingProvider,
            onBack = ::closeProviderEditor,
            onSave = { draft, keyLabel, keySecret ->
                val wasNew = editingProvider == null
                if (wasNew) {
                    val created = store.addProvider(draft)
                    expandedProviders += created.id
                    val secret = keySecret.trim()
                    if (secret.isBlank()) {
                        toast("已添加服务商「${created.name}」")
                    } else {
                        val addError = store.addKey(created.id, keyLabel, secret)
                        val key = store.provider(created.id)?.keys?.firstOrNull { it.secret == secret }
                        if (addError != null || key == null) {
                            toast(addError ?: "默认 Key 添加失败")
                        } else {
                            expandedKeys += key.id
                            toast("已添加服务商，正在拉取模型…")
                            startKeySync(created.id, key, prefix = "已自动拉取")
                        }
                    }
                } else {
                    store.updateProvider(draft)
                    toast("服务商字段已保存")
                }
                closeProviderEditor()
            },
        )
        return
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Paper)
            }
            Column(Modifier.weight(1f)) {
                Text("AI 服务商", color = Paper, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = ::openNewProvider) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = NikonYellow, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(3.dp))
                Text("添加", color = NikonYellow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { transfer = "导入" }) { Text("导入配置") }
                TextButton(enabled = providers.isNotEmpty(), onClick = { transfer = "导出" }) { Text("导出配置") }
            }
            if (providers.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = InkCard,
                    border = BorderStroke(1.dp, InkLine),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = PaperDim, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("还没有 AI 服务商", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(5.dp))
                        Text(
                            "添加 OpenAI、OpenRouter、Gemini 或任意兼容中转站。",
                            color = PaperDim,
                            fontSize = 11.sp,
                        )
                        Spacer(Modifier.height(14.dp))
                        SmallAction("添加服务商", Icons.Rounded.Add, primary = true, onClick = ::openNewProvider)
                    }
                }
            } else {
                providers.forEach { provider ->
                    ProviderTreeCard(
                        provider = provider,
                        expanded = provider.id in expandedProviders,
                        syncingAll = syncingProviders[provider.id] == true,
                        syncingKeys = syncingKeys,
                        expandedKeys = expandedKeys,
                        showAllModels = showAllModels,
                        onToggleProvider = { expandedProviders = toggle(expandedProviders, provider.id) },
                        onToggleKey = { keyId -> expandedKeys = toggle(expandedKeys, keyId) },
                        onToggleShowAll = { keyId -> showAllModels = toggle(showAllModels, keyId) },
                        onEditProvider = { openProviderEditor(provider) },
                        onDeleteProvider = { deletingProvider = provider },
                        onAddKey = { addingKeyTo = provider },
                        onRenameKey = { key -> renamingKey = provider to key },
                        onDeleteKey = { key -> deletingKey = provider to key },
                        onAddModel = { key -> addingModelTo = KeyTarget(provider.id, key.id, key.label) },
                        onRemoveModel = { keyId, modelId ->
                            store.removeModelFromKey(provider.id, keyId, modelId)
                        },
                        onSyncKey = { key -> startKeySync(provider.id, key) },
                        onSyncAll = {
                            if (syncingProviders[provider.id] != true) {
                                syncingProviders[provider.id] = true
                                scope.launch {
                                    val outcome = store.syncAllKeys(provider.id)
                                    syncingProviders.remove(provider.id)
                                    toast(
                                        if (outcome.failedKeys == 0) {
                                            "已同步 ${outcome.successfulKeys} 个 Key"
                                        } else {
                                            "成功 ${outcome.successfulKeys} 个，失败 ${outcome.failedKeys} 个"
                                        },
                                    )
                                }
                            }
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }
            Spacer(Modifier.height(36.dp))
        }
    }

    addingKeyTo?.let { provider ->
        AddKeyDialog(
            provider = provider,
            onDismiss = { addingKeyTo = null },
            onSave = { label, secret ->
                val error = store.addKey(provider.id, label, secret)
                if (error != null) {
                    toast(error)
                } else {
                    expandedProviders += provider.id
                    toast("Key 已添加，可单独拉取模型")
                    addingKeyTo = null
                }
            },
        )
    }

    addingModelTo?.let { target ->
        AddModelDialog(
            target = target,
            onDismiss = { addingModelTo = null },
            onSave = { modelId, displayName ->
                val error = store.addManualModel(target.providerId, target.keyId, modelId, displayName)
                if (error != null) {
                    toast(error)
                } else {
                    expandedKeys += target.keyId
                    toast("已手动绑定到「${target.keyLabel}」")
                    addingModelTo = null
                }
            },
        )
    }

    renamingKey?.let { (provider, key) ->
        RenameKeyDialog(
            key = key,
            onDismiss = { renamingKey = null },
            onSave = { label ->
                store.updateKeyLabel(provider.id, key.id, label)
                renamingKey = null
            },
        )
    }

    deletingKey?.let { (provider, key) ->
        ConfirmDialog(
            title = "删除 Key？",
            message = "将移除「${key.label}」以及只绑定到这个 Key 的模型。其它 Key 不受影响。",
            confirmLabel = "删除",
            onDismiss = { deletingKey = null },
            onConfirm = {
                store.removeKey(provider.id, key.id)
                expandedKeys -= key.id
                deletingKey = null
                toast("Key 已删除")
            },
        )
    }

    deletingProvider?.let { provider ->
        ConfirmDialog(
            title = "删除服务商？",
            message = "将删除「${provider.name}」的全部 Key、绑定关系和模型记录，且无法恢复。",
            confirmLabel = "删除服务商",
            onDismiss = { deletingProvider = null },
            onConfirm = {
                store.removeProvider(provider.id)
                expandedProviders -= provider.id
                deletingProvider = null
                toast("服务商已删除")
            },
        )
    }
}
@Composable
private fun ProviderTreeCard(
    provider: AiProvider,
    expanded: Boolean,
    syncingAll: Boolean,
    syncingKeys: Map<String, Boolean>,
    expandedKeys: Set<String>,
    showAllModels: Set<String>,
    onToggleProvider: () -> Unit,
    onToggleKey: (String) -> Unit,
    onToggleShowAll: (String) -> Unit,
    onEditProvider: () -> Unit,
    onDeleteProvider: () -> Unit,
    onAddKey: () -> Unit,
    onRenameKey: (AiKey) -> Unit,
    onDeleteKey: (AiKey) -> Unit,
    onAddModel: (AiKey) -> Unit,
    onRemoveModel: (String, String) -> Unit,
    onSyncKey: (AiKey) -> Unit,
    onSyncAll: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = InkCard,
        border = BorderStroke(1.dp, InkLine),
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).clickable(onClick = onToggleProvider),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "收起" else "展开",
                        tint = PaperDim,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        provider.name,
                        color = Paper,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.width(6.dp))
                HeaderActionGroup(
                    listOf(
                        HeaderActionSpec(Icons.Rounded.Add, "添加 Key", primary = true, onClick = onAddKey),
                        HeaderActionSpec(Icons.Rounded.Edit, "编辑服务商字段", onClick = onEditProvider),
                        HeaderActionSpec(
                            Icons.Rounded.Sync,
                            "同步全部 Key 的模型",
                            enabled = !syncingAll,
                            loading = syncingAll,
                            onClick = onSyncAll,
                        ),
                        HeaderActionSpec(
                            Icons.Rounded.DeleteOutline,
                            "删除服务商",
                            danger = true,
                            onClick = onDeleteProvider,
                        ),
                    ),
                )
            }

            if (expanded) {
                HorizontalDivider(color = InkLine)
                Column(Modifier.padding(12.dp)) {
                    if (provider.keys.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Ink,
                            border = BorderStroke(1.dp, InkLine),
                        ) {
                            Text(
                                "暂无 Key",
                                color = PaperDim,
                                fontSize = 12.sp,
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                            )
                        }
                    } else {
                        provider.keys.forEach { key ->
                            KeyTreeNode(
                                key = key,
                                models = provider.modelsFor(key.id),
                                expanded = key.id in expandedKeys,
                                showAll = key.id in showAllModels,
                                syncing = syncingKeys[key.id] == true,
                                onToggle = { onToggleKey(key.id) },
                                onToggleShowAll = { onToggleShowAll(key.id) },
                                onSync = { onSyncKey(key) },
                                onRename = { onRenameKey(key) },
                                onDelete = { onDeleteKey(key) },
                                onAddModel = { onAddModel(key) },
                                onRemoveModel = { modelId -> onRemoveModel(key.id, modelId) },
                            )
                            Spacer(Modifier.height(9.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyTreeNode(
    key: AiKey,
    models: List<AiModel>,
    expanded: Boolean,
    showAll: Boolean,
    syncing: Boolean,
    onToggle: () -> Unit,
    onToggleShowAll: () -> Unit,
    onSync: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onAddModel: () -> Unit,
    onRemoveModel: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(17.dp),
        color = Ink,
        border = BorderStroke(1.dp, InkLine),
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).clickable(onClick = onToggle),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = PaperDim,
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Icon(Icons.Rounded.Key, contentDescription = null, tint = NikonYellow, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        key.label,
                        color = Paper,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.width(6.dp))
                HeaderActionGroup(
                    listOf(
                        HeaderActionSpec(
                            Icons.Rounded.Refresh,
                            "同步模型",
                            enabled = !syncing,
                            loading = syncing,
                            onClick = onSync,
                        ),
                        HeaderActionSpec(Icons.Rounded.Add, "手动添加模型", primary = true, onClick = onAddModel),
                        HeaderActionSpec(Icons.Rounded.Edit, "重命名 Key", onClick = onRename),
                        HeaderActionSpec(Icons.Rounded.DeleteOutline, "删除 Key", danger = true, onClick = onDelete),
                    ),
                )
            }

            if (expanded) {
                HorizontalDivider(color = InkLine)
                Column(Modifier.padding(12.dp)) {
                    key.lastError?.let { error ->
                        Text(error, color = Ember, fontSize = 10.5.sp, lineHeight = 15.sp)
                        Spacer(Modifier.height(8.dp))
                    }
                    if (models.isEmpty()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(InkRaised)
                                .padding(12.dp),
                        ) {
                            Text(
                                "暂无模型",
                                color = PaperDim,
                                fontSize = 11.sp,
                            )
                        }
                    } else {
                        val shown = if (showAll) models else models.take(20)
                        shown.forEach { model ->
                            KeyModelRow(
                                model = model,
                                manual = key.id in model.manualKeyIds,
                                onRemove = { onRemoveModel(model.id) },
                            )
                        }
                        if (models.size > 20) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                TextButton(onClick = onToggleShowAll) {
                                    Text(
                                        if (showAll) "收起模型列表" else "展开其余 ${models.size - 20} 个模型",
                                        color = if (showAll) PaperDim else NikonYellow,
                                        fontSize = 11.sp,
                                    )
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
private fun KeyModelRow(
    model: AiModel,
    manual: Boolean,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(InkRaised)
            .padding(start = 10.dp, end = 5.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    model.name.ifBlank { model.id },
                    color = Paper,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    model.capabilities.labels.forEach { label ->
                        ModelTag(label, highlight = label == "生图" || label == "图生图")
                    }
                    if (manual) ModelTag("手动", highlight = false)
                }
            }
            if (model.name != model.id) {
                Spacer(Modifier.height(2.dp))
                Text(
                    model.id,
                    color = PaperDim,
                    fontSize = 9.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        HeaderActionButton(
            HeaderActionSpec(
                icon = Icons.Rounded.DeleteOutline,
                contentDescription = "从这个 Key 移除模型",
                danger = true,
                onClick = onRemove,
            ),
        )
    }
}

@Composable
private fun ModelTag(text: String, highlight: Boolean) {
    Box(
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (highlight) NikonYellow.copy(alpha = 0.15f) else Color(0xFF28282D))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    ) {
        Text(
            text,
            color = if (highlight) NikonYellow else PaperDim,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun HeaderActionGroup(actions: List<HeaderActionSpec>) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { action ->
            HeaderActionButton(action)
        }
    }
}

@Composable
private fun HeaderActionButton(action: HeaderActionSpec) {
    val content = when {
        action.primary -> NikonYellow
        action.danger -> Ember
        else -> PaperDim
    }
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(
                when {
                    action.primary -> NikonYellow.copy(alpha = 0.12f)
                    action.danger -> Ember.copy(alpha = 0.09f)
                    else -> Color.Transparent
                },
            )
            .clickable(enabled = action.enabled, onClick = action.onClick)
            .padding(7.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (action.loading) {
            CircularProgressIndicator(
                color = content,
                strokeWidth = 1.7.dp,
                modifier = Modifier.size(15.dp),
            )
        } else {
            Icon(
                action.icon,
                contentDescription = action.contentDescription,
                tint = content.copy(alpha = if (action.enabled) 1f else 0.4f),
                modifier = Modifier.size(19.dp),
            )
        }
    }
}
@Composable
private fun ProviderEditorPage(
    provider: AiProvider?,
    onBack: () -> Unit,
    onSave: (AiProvider, String, String) -> Unit,
) {
    val isNew = provider == null
    val initialTemplate = AI_PROVIDER_TEMPLATES.first()
    var selectedTemplateId by remember(provider?.id) { mutableStateOf(initialTemplate.id) }
    var name by remember(provider?.id) { mutableStateOf(provider?.name ?: initialTemplate.name) }
    var listProtocol by remember(provider?.id) { mutableStateOf(provider?.listProtocol ?: initialTemplate.listProtocol) }
    var imageProtocol by remember(provider?.id) { mutableStateOf(provider?.imageProtocol ?: initialTemplate.imageProtocol) }
    var authMode by remember(provider?.id) { mutableStateOf(provider?.authMode ?: initialTemplate.authMode) }
    var baseUrl by remember(provider?.id) { mutableStateOf(provider?.baseUrl ?: initialTemplate.baseUrl) }
    var modelListPath by remember(provider?.id) { mutableStateOf(provider?.modelListPath ?: initialTemplate.modelListPath) }
    var textToImagePath by remember(provider?.id) { mutableStateOf(provider?.textToImagePath ?: initialTemplate.textToImagePath) }
    var imageToImagePath by remember(provider?.id) { mutableStateOf(provider?.imageToImagePath ?: initialTemplate.imageToImagePath) }
    var chatPath by remember(provider?.id) { mutableStateOf(provider?.chatPath ?: initialTemplate.chatPath) }
    var extraHeadersText by remember(provider?.id) {
        mutableStateOf(provider?.extraHeaders?.entries?.joinToString("\n") { "${it.key}: ${it.value}" }.orEmpty())
    }
    var defaultKeyLabel by remember(provider?.id) { mutableStateOf("Key 1") }
    var defaultKeySecret by remember(provider?.id) { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val selectedTemplate = AI_PROVIDER_TEMPLATES.firstOrNull { it.id == selectedTemplateId } ?: initialTemplate

    fun applyTemplate(template: AiProviderTemplate) {
        selectedTemplateId = template.id
        name = template.name
        listProtocol = template.listProtocol
        imageProtocol = template.imageProtocol
        authMode = template.authMode
        baseUrl = template.baseUrl
        modelListPath = template.modelListPath
        textToImagePath = template.textToImagePath
        imageToImagePath = template.imageToImagePath
        chatPath = template.chatPath
    }

    fun chooseImageProtocol(next: AiImageProtocol) {
        if (next == imageProtocol) return
        val oldDefaults = defaultPathsFor(imageProtocol)
        val newDefaults = defaultPathsFor(next)
        if (textToImagePath.isBlank() || textToImagePath == oldDefaults.first) textToImagePath = newDefaults.first
        if (imageToImagePath.isBlank() || imageToImagePath == oldDefaults.second) imageToImagePath = newDefaults.second
        if (chatPath.isBlank() || chatPath == oldDefaults.third) chatPath = newDefaults.third
        imageProtocol = next
    }

    fun submit() {
        if (name.isBlank()) {
            error = "请填写服务商名称"
            return
        }
        if (baseUrl.isBlank()) {
            error = "请填写 Base URL"
            return
        }
        error = null
        val defaults = defaultPathsFor(imageProtocol)
        val base = provider ?: AiProvider(
            name = name.trim(),
            listProtocol = listProtocol,
            imageProtocol = imageProtocol,
            authMode = authMode,
            baseUrl = baseUrl.trim(),
        )
        onSave(
            base.copy(
                name = name.trim(),
                listProtocol = listProtocol,
                imageProtocol = imageProtocol,
                authMode = authMode,
                baseUrl = baseUrl.trim(),
                modelListPath = modelListPath.trim().ifBlank { "/models" },
                textToImagePath = textToImagePath.trim().ifBlank { defaults.first },
                imageToImagePath = imageToImagePath.trim().ifBlank { defaults.second },
                chatPath = chatPath.trim().ifBlank { defaults.third },
                extraHeaders = parseHeaderLines(extraHeadersText),
            ),
            defaultKeyLabel.trim().ifBlank { "Key 1" },
            defaultKeySecret.trim(),
        )
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回服务商列表", tint = Paper)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (isNew) "添加 AI 服务商" else "编辑 AI 服务商",
                    color = Paper,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = ::submit,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NikonYellow,
                    contentColor = Color(0xFF161200),
                ),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 15.dp),
                modifier = Modifier.height(36.dp),
            ) {
                Text("保存", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(8.dp))

            ProviderFormSection("基础配置") {
                if (isNew) {
                    InlineSelectRow(
                        label = "快速模板",
                        selectedText = selectedTemplate.name,
                        options = AI_PROVIDER_TEMPLATES,
                        optionLabel = { it.name },
                        onSelect = ::applyTemplate,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                InlineTextFieldRow(
                    label = "服务商名称",
                    value = name,
                    onChange = { name = it },
                    placeholder = "例如：我的中转站",
                )
                Spacer(Modifier.height(8.dp))
                InlineTextFieldRow(
                    label = "Base URL",
                    value = baseUrl,
                    onChange = { baseUrl = it },
                    placeholder = "https://api.example.com/v1",
                    keyboardType = KeyboardType.Uri,
                )
            }

            ProviderFormSection("协议与鉴权") {
                InlineSelectRow(
                    label = "模型列表协议",
                    selectedText = listProtocol.label,
                    options = AiModelListProtocol.entries,
                    optionLabel = { it.label },
                    onSelect = { listProtocol = it },
                )
                Spacer(Modifier.height(8.dp))
                InlineSelectRow(
                    label = "生图协议",
                    selectedText = imageProtocolShort(imageProtocol),
                    options = AiImageProtocol.entries,
                    optionLabel = ::imageProtocolShort,
                    onSelect = ::chooseImageProtocol,
                    supportingText = imageProtocol.hint,
                )
                Spacer(Modifier.height(8.dp))
                InlineSelectRow(
                    label = "鉴权方式",
                    selectedText = authMode.label,
                    options = AiAuthMode.entries,
                    optionLabel = { it.label },
                    onSelect = { authMode = it },
                    supportingText = "自定义请求头会覆盖同名默认请求头。",
                )
            }

            if (isNew) {
                ProviderFormSection("默认 Key（可选）") {
                    InlineTextFieldRow(
                        label = "Key 名称",
                        value = defaultKeyLabel,
                        onChange = { defaultKeyLabel = it },
                        placeholder = "Key 1",
                    )
                    Spacer(Modifier.height(8.dp))
                    InlineTextFieldRow(
                        label = "API Key",
                        value = defaultKeySecret,
                        onChange = { defaultKeySecret = it },
                        placeholder = "sk-…",
                        keyboardType = KeyboardType.Password,
                        visualTransformation = PasswordVisualTransformation(),
                        supportingText = "填写后，保存时会自动添加这个 Key 并立即拉取模型；留空则只创建服务商。",
                    )
                }
            }

            ProviderFormSection("接口路径") {
                InlineTextFieldRow(
                    label = "模型列表",
                    value = modelListPath,
                    onChange = { modelListPath = it },
                    placeholder = "/models",
                    keyboardType = KeyboardType.Uri,
                )
                Spacer(Modifier.height(8.dp))
                InlineTextFieldRow(
                    label = "文生图",
                    value = textToImagePath,
                    onChange = { textToImagePath = it },
                    placeholder = "/images/generations",
                    keyboardType = KeyboardType.Uri,
                )
                Spacer(Modifier.height(8.dp))
                InlineTextFieldRow(
                    label = "图生图",
                    value = imageToImagePath,
                    onChange = { imageToImagePath = it },
                    placeholder = "/images/edits",
                    keyboardType = KeyboardType.Uri,
                )
                Spacer(Modifier.height(8.dp))
                InlineTextFieldRow(
                    label = "Chat",
                    value = chatPath,
                    onChange = { chatPath = it },
                    placeholder = "/chat/completions",
                    keyboardType = KeyboardType.Uri,
                )
                Spacer(Modifier.height(8.dp))
                InlineNoteRow(
                    label = "默认规则",
                    text = "Stability 与 Gemini 路径支持 {model} 占位符；留空时使用对应协议的默认路径。",
                )
            }

            ProviderFormSection("自定义请求头") {
                InlineTextFieldRow(
                    label = "请求头",
                    value = extraHeadersText,
                    onChange = { extraHeadersText = it },
                    placeholder = "HTTP-Referer: https://example.com\nX-Title: NikonLink",
                    singleLine = false,
                    minLines = 4,
                    supportingText = "每行一个 Name: value，留空表示不添加。",
                )
            }

            error?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, color = Ember, fontSize = 11.sp, lineHeight = 16.sp)
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(34.dp))
        }
    }
}

@Composable
private fun ProviderFormSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = InkCard,
        border = BorderStroke(1.dp, InkLine),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(title, color = Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun InlineFormRow(
    label: String,
    control: @Composable ColumnScope.() -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            color = Paper,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(78.dp).padding(top = 15.dp, end = 8.dp),
        )
        Column(Modifier.weight(1f), content = control)
    }
}

@Composable
private fun <T> InlineSelectRow(
    label: String,
    selectedText: String,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    supportingText: String? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    InlineFormRow(label) {
        Box(Modifier.fillMaxWidth()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { expanded = true },
                shape = RoundedCornerShape(12.dp),
                color = Ink,
                border = BorderStroke(1.dp, InkLine),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        selectedText,
                        color = Paper,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        Icons.Rounded.ExpandMore,
                        contentDescription = "展开选项",
                        tint = PaperDim,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 320.dp),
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
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = NikonYellow, modifier = Modifier.size(17.dp))
                            }
                        },
                        onClick = {
                            expanded = false
                            onSelect(option)
                        },
                    )
                }
            }
        }
        if (!supportingText.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                supportingText,
                color = PaperDim,
                fontSize = 9.5.sp,
                lineHeight = 14.sp,
            )
        }
    }
}

@Composable
private fun InlineTextFieldRow(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    supportingText: String? = null,
) {
    InlineFormRow(label) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            placeholder = { Text(placeholder, fontSize = 11.5.sp) },
            singleLine = singleLine,
            minLines = if (singleLine) 1 else minLines,
            visualTransformation = visualTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.5.sp),
            modifier = Modifier.fillMaxWidth(),
        )
        if (!supportingText.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                supportingText,
                color = PaperDim,
                fontSize = 9.5.sp,
                lineHeight = 14.sp,
            )
        }
    }
}

@Composable
private fun InlineNoteRow(label: String, text: String) {
    InlineFormRow(label) {
        Text(
            text,
            color = PaperDim,
            fontSize = 10.sp,
            lineHeight = 15.sp,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}
@Composable
private fun AddKeyDialog(
    provider: AiProvider,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var label by remember { mutableStateOf("Key ${provider.keyCount + 1}") }
    var secret by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = InkRaised,
        title = { Text("为「${provider.name}」添加 Key", color = Paper, fontSize = 16.sp) },
        text = {
            Column {
                Text(
                    "同一个服务商可以添加多个 Key；每个 Key 都有独立模型列表，选择服务商下的模型会自动轮换，选择某个 Key 下的模型则固定使用该 Key。",
                    color = PaperDim,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                Spacer(Modifier.height(12.dp))
                FormTextField(value = label, onChange = { label = it }, placeholder = "Key 名称")
                Spacer(Modifier.height(9.dp))
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text("API Key", fontSize = 11.sp) },
                    placeholder = { Text("sk-…", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = Ember, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (secret.isBlank()) error = "请输入 API Key" else onSave(label, secret)
            }) { Text("添加 Key", color = NikonYellow) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = PaperDim) } },
    )
}

@Composable
private fun AddModelDialog(
    target: KeyTarget,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var modelId by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = InkRaised,
        title = { Text("手动添加模型", color = Paper, fontSize = 16.sp) },
        text = {
            Column {
                Text(
                    "只绑定到「${target.keyLabel}」。填写服务商实际接受的模型 ID，例如 gpt-image-1、flux-dev 或 gemini-2.5-flash-image。",
                    color = PaperDim,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                Spacer(Modifier.height(12.dp))
                FormTextField(
                    value = modelId,
                    onChange = { modelId = it },
                    placeholder = "模型 ID（必填）",
                )
                Spacer(Modifier.height(9.dp))
                FormTextField(
                    value = displayName,
                    onChange = { displayName = it },
                    placeholder = "显示名称（可选）",
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = Ember, fontSize = 11.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (modelId.isBlank()) error = "请输入模型 ID" else onSave(modelId, displayName)
            }) { Text("绑定到 Key", color = NikonYellow) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = PaperDim) } },
    )
}

@Composable
private fun RenameKeyDialog(
    key: AiKey,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var label by remember(key.id) { mutableStateOf(key.label) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = InkRaised,
        title = { Text("重命名 Key", color = Paper, fontSize = 16.sp) },
        text = {
            FormTextField(value = label, onChange = { label = it }, placeholder = "Key 名称")
        },
        confirmButton = {
            TextButton(onClick = { onSave(label) }) { Text("保存", color = NikonYellow) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = PaperDim) } },
    )
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = InkRaised,
        title = { Text(title, color = Paper, fontSize = 16.sp) },
        text = { Text(message, color = PaperDim, fontSize = 12.sp, lineHeight = 18.sp) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel, color = Ember) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = PaperDim) } },
    )
}

@Composable
private fun SmallAction(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val background = when {
        primary -> NikonYellow
        danger -> Ember.copy(alpha = 0.12f)
        else -> InkRaised
    }
    val content = when {
        primary -> Color(0xFF161200)
        danger -> Ember
        else -> Paper
    }
    Row(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(background)
            .border(1.dp, if (primary) NikonYellow else InkLine, RoundedCornerShape(11.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = content.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            text,
            color = content.copy(alpha = if (enabled) 1f else 0.4f),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun FormTextField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(placeholder, fontSize = 11.5.sp) },
        singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.5.sp),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun imageProtocolShort(protocol: AiImageProtocol): String = when (protocol) {
    AiImageProtocol.AUTO -> "自动"
    AiImageProtocol.OPENAI_IMAGES -> "OpenAI Images"
    AiImageProtocol.OPENAI_CHAT -> "Chat 多模态"
    AiImageProtocol.GEMINI_NATIVE -> "Gemini 原生"
    AiImageProtocol.STABILITY -> "Stability v1"
}

private fun String.hostLabel(): String {
    val trimmed = trim()
    if (trimmed.isEmpty()) return "未填写 Base URL"
    return trimmed.substringAfter("://").substringBefore("/")
}

private fun parseHeaderLines(raw: String): Map<String, String> {
    val headers = linkedMapOf<String, String>()
    raw.lineSequence().forEach { line ->
        val index = line.indexOf(':')
        if (index > 0) {
            val name = line.substring(0, index).trim()
            val value = line.substring(index + 1).trim()
            if (name.isNotBlank() && value.isNotBlank()) headers[name] = value
        }
    }
    return headers
}

private fun formatAiTime(timestamp: Long): String = runCatching {
    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(timestamp))
}.getOrDefault("刚刚")
