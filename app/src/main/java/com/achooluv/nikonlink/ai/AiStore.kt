package com.achooluv.nikonlink.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID

data class AiModelChoice(
    val provider: AiProvider,
    val model: AiModel,
    val fixedKeyId: String? = null,
) {
    val stableKey: String get() = provider.id + "::" + model.id
    val displayName: String get() = model.name.ifBlank { model.id }
}

data class AiGenerationResult(
    val bitmap: Bitmap,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val keyLabel: String,
)

/**
 * Stores providers, their keys and key-bound model bindings. Model records are
 * deduplicated per provider internally, but the UI reads them through a key id
 * so the shared union is never shown as a separate list.
 */
class AiStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("nikonlink.ai", Context.MODE_PRIVATE)
    private val lock = Any()

    private val _providers = MutableStateFlow(loadProviders())
    val providers: StateFlow<List<AiProvider>> = _providers

    private val _selection = MutableStateFlow(loadSelection())
    val selection: StateFlow<AiSelection?> = _selection

    init {
        normalizeSelection()
    }

    fun provider(id: String): AiProvider? = _providers.value.firstOrNull { it.id == id }

    fun modelChoices(): List<AiModelChoice> = modelChoices(_providers.value)

    fun addProvider(provider: AiProvider): AiProvider {
        synchronized(lock) {
            val clean = provider.copy(
                id = provider.id.ifBlank { UUID.randomUUID().toString() },
                name = provider.name.trim().ifBlank { "未命名服务商" },
                baseUrl = provider.baseUrl.trim(),
                keys = emptyList(),
                models = emptyList(),
                lastSyncAt = 0L,
            )
            publish(_providers.value + clean)
            return clean
        }
    }

    fun updateProvider(provider: AiProvider) {
        synchronized(lock) {
            publish(_providers.value.map {
                if (it.id == provider.id) {
                    provider.copy(
                        name = provider.name.trim().ifBlank { it.name },
                        baseUrl = provider.baseUrl.trim(),
                        keys = it.keys,
                        models = it.models,
                        lastSyncAt = it.lastSyncAt,
                    )
                } else it
            })
        }
    }

    fun removeProvider(providerId: String) {
        synchronized(lock) {
            publish(_providers.value.filterNot { it.id == providerId })
            if (_selection.value?.providerId == providerId) setSelectionLocked(null)
        }
    }

    /** Returns null on success, otherwise a short validation message. */
    fun addKey(providerId: String, label: String, secret: String): String? {
        val cleanSecret = secret.trim()
        if (cleanSecret.isBlank()) return "请输入 API Key"
        synchronized(lock) {
            val provider = _providers.value.firstOrNull { it.id == providerId } ?: return "服务商不存在"
            if (provider.keys.any { it.secret == cleanSecret }) return "这个 Key 已经添加过了"
            val key = AiKey(
                id = UUID.randomUUID().toString(),
                label = label.trim().ifBlank { "Key ${provider.keys.size + 1}" },
                secret = cleanSecret,
            )
            publish(_providers.value.map {
                if (it.id == providerId) it.copy(keys = it.keys + key) else it
            })
            return null
        }
    }

    fun updateKeyLabel(providerId: String, keyId: String, label: String) {
        synchronized(lock) {
            publish(_providers.value.map { provider ->
                if (provider.id != providerId) provider
                else provider.copy(keys = provider.keys.map {
                    if (it.id == keyId) it.copy(label = label.trim().ifBlank { it.label }) else it
                })
            })
        }
    }

    fun removeKey(providerId: String, keyId: String) {
        synchronized(lock) {
            val updated = _providers.value.map { provider ->
                if (provider.id != providerId) provider
                else provider.copy(
                    keys = provider.keys.filterNot { it.id == keyId },
                    models = provider.models.mapNotNull { model ->
                        val keyIds = model.keyIds - keyId
                        val manual = model.manualKeyIds - keyId
                        if (keyIds.isEmpty()) null else model.copy(keyIds = keyIds, manualKeyIds = manual)
                    },
                )
            }
            publish(updated)
        }
    }

    /** Returns null on success, otherwise a short validation message. */
    fun addManualModel(providerId: String, keyId: String, modelId: String, displayName: String = ""): String? {
        val id = modelId.trim()
        if (id.isBlank()) return "请输入模型 ID"
        synchronized(lock) {
            val provider = _providers.value.firstOrNull { it.id == providerId } ?: return "服务商不存在"
            if (provider.keys.none { it.id == keyId }) return "Key 不存在"
            val existing = provider.models.firstOrNull { it.id.equals(id, ignoreCase = true) }
            val updatedModel = existing?.copy(
                name = displayName.trim().takeIf { it.isNotBlank() } ?: existing.name,
                keyIds = existing.keyIds + keyId,
                manualKeyIds = existing.manualKeyIds + keyId,
            ) ?: AiModel(
                id = id,
                name = displayName.trim().ifBlank { id },
                keyIds = setOf(keyId),
                manualKeyIds = setOf(keyId),
            )
            val models = if (existing == null) provider.models + updatedModel
            else provider.models.map { if (it.id.equals(id, ignoreCase = true)) updatedModel else it }
            publish(_providers.value.map { if (it.id == providerId) it.copy(models = models) else it })
            return null
        }
    }

    fun removeModelFromKey(providerId: String, keyId: String, modelId: String) {
        synchronized(lock) {
            publish(_providers.value.map { provider ->
                if (provider.id != providerId) provider
                else provider.copy(models = provider.models.mapNotNull { model ->
                    if (!model.id.equals(modelId, ignoreCase = true)) model
                    else {
                        val ids = model.keyIds - keyId
                        val manual = model.manualKeyIds - keyId
                        if (ids.isEmpty()) null else model.copy(keyIds = ids, manualKeyIds = manual)
                    }
                })
            })
            normalizeSelectionLocked()
        }
    }

    fun selectModel(providerId: String, modelId: String, fixedKeyId: String? = null) {
        synchronized(lock) {
            setSelectionLocked(AiSelection(providerId, modelId, fixedKeyId))
        }
    }

    suspend fun syncKey(providerId: String, keyId: String): Result<Int> {
        val provider = provider(providerId) ?: return Result.failure(IllegalStateException("服务商不存在"))
        val key = provider.keys.firstOrNull { it.id == keyId }
            ?: return Result.failure(IllegalStateException("Key 不存在"))
        return try {
            val fetched = AiClient.fetchModels(provider, key)
            synchronized(lock) {
                val current = _providers.value.firstOrNull { it.id == providerId }
                    ?: return Result.failure(IllegalStateException("服务商已被删除"))
                val now = System.currentTimeMillis()
                val merged = mergeModels(current.models, fetched, keyId)
                val updated = current.copy(
                    keys = current.keys.map {
                        if (it.id == keyId) it.copy(
                            lastSyncAt = now,
                            lastError = null,
                            modelCount = fetched.size,
                        ) else it
                    },
                    models = merged,
                    lastSyncAt = now,
                )
                publish(_providers.value.map { if (it.id == providerId) updated else it })
                normalizeSelectionLocked()
                Result.success(fetched.size)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val message = e.message ?: "拉取模型失败"
            synchronized(lock) {
                publish(_providers.value.map { current ->
                    if (current.id != providerId) current
                    else current.copy(keys = current.keys.map {
                        if (it.id == keyId) it.copy(lastError = message) else it
                    })
                })
            }
            Result.failure(e)
        }
    }

    suspend fun syncAllKeys(providerId: String): AiSyncOutcome {
        val keys = provider(providerId)?.keys.orEmpty()
        if (keys.isEmpty()) return AiSyncOutcome(0, 0, 0, "还没有添加 Key")
        var ok = 0
        var failed = 0
        var lastError: String? = null
        for (key in keys) {
            val result = syncKey(providerId, key.id)
            if (result.isSuccess) ok++ else {
                failed++
                lastError = result.exceptionOrNull()?.message
            }
        }
        return AiSyncOutcome(
            successfulKeys = ok,
            failedKeys = failed,
            modelCount = provider(providerId)?.modelCount ?: 0,
            lastError = lastError,
        )
    }

    suspend fun generate(
        providerId: String,
        modelId: String,
        mode: AiGenerationMode,
        prompt: String,
        source: Bitmap?,
        size: String,
        extraSources: List<Bitmap> = emptyList(),
        maskPng: ByteArray? = null,
        fixedKeyId: String? = null,
    ): Result<AiGenerationResult> {
        val provider = provider(providerId) ?: return Result.failure(IllegalStateException("请先配置 AI 服务商"))
        val model = provider.models.firstOrNull { it.id == modelId }
            ?: return Result.failure(IllegalStateException("模型不在当前服务商的 Key 列表中，请重新拉取或手动添加"))
        val boundKeys = provider.keys.filter { it.id in model.keyIds && (fixedKeyId == null || fixedKeyId == it.id) }
        if (boundKeys.isEmpty()) {
            return Result.failure(IllegalStateException("这个模型没有绑定可用的 Key"))
        }
        val sourceJpegs = if (mode == AiGenerationMode.IMAGE_TO_IMAGE) {
            val sources = listOfNotNull(source) + extraSources
            if (sources.isEmpty()) {
                return Result.failure(IllegalStateException("图生图需要先选择一张图片"))
            }
            withContext(Dispatchers.Default) { sources.map(::bitmapToJpeg) }
        } else emptyList()
        val ordered = boundKeys.sortedBy { it.lastUsedAt }
        var lastError: Throwable? = null
        for (key in ordered) {
            try {
                val bytes = AiClient.generate(provider, key, model.id, mode, prompt, sourceJpegs, size, maskPng)
                val bitmap = withContext(Dispatchers.Default) {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                } ?: throw AiServiceException("服务商返回的图片无法解码")
                markKeySuccess(providerId, key.id)
                return Result.success(
                    AiGenerationResult(
                        bitmap = bitmap,
                        providerId = providerId,
                        providerName = provider.name,
                        modelId = model.id,
                        keyLabel = key.label,
                    ),
                )
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastError = e
                markKeyFailure(providerId, key.id, e.message ?: "调用失败")
                val retry = (e as? AiServiceException)?.retryWithAnotherKey ?: false
                if (!retry) break
            }
        }
        return Result.failure(lastError ?: IllegalStateException("生成失败"))
    }

    fun resolveChoice(selection: AiSelection?): AiModelChoice? {
        val providers = _providers.value
        if (selection != null) {
            val provider = providers.firstOrNull { it.id == selection.providerId }
            val model = provider?.models?.firstOrNull { it.id == selection.modelId && it.keyIds.isNotEmpty() }
            if (provider != null && model != null) return AiModelChoice(provider, model, selection.fixedKeyId)
        }
        return bestChoice(providers)
    }

    private fun mergeModels(existing: List<AiModel>, fetched: List<AiModel>, keyId: String): List<AiModel> {
        val merged = LinkedHashMap<String, AiModel>()
        for (model in existing) {
            val stillManual = keyId in model.manualKeyIds
            val keyIds = (model.keyIds - keyId) + if (stillManual) setOf(keyId) else emptySet()
            if (keyIds.isNotEmpty()) {
                merged[model.id.lowercase()] = model.copy(keyIds = keyIds, manualKeyIds = model.manualKeyIds)
            } else if (model.manualKeyIds.isNotEmpty()) {
                merged[model.id.lowercase()] = model.copy(keyIds = keyIds, manualKeyIds = model.manualKeyIds)
            }
        }
        for (model in fetched) {
            val id = model.id.lowercase()
            val old = merged[id]
            merged[id] = (old ?: model).copy(
                keyIds = (old?.keyIds ?: emptySet()) + keyId,
                manualKeyIds = old?.manualKeyIds ?: emptySet(),
            )
        }
        return merged.values.sortedWith(
            compareByDescending<AiModel> { it.capabilities.score }.thenBy { it.id.lowercase() },
        )
    }

    private fun markKeySuccess(providerId: String, keyId: String) {
        synchronized(lock) {
            publish(_providers.value.map { provider ->
                if (provider.id != providerId) provider
                else provider.copy(keys = provider.keys.map {
                    if (it.id == keyId) it.copy(lastUsedAt = System.currentTimeMillis(), lastError = null) else it
                })
            })
        }
    }

    private fun markKeyFailure(providerId: String, keyId: String, message: String) {
        synchronized(lock) {
            publish(_providers.value.map { provider ->
                if (provider.id != providerId) provider
                else provider.copy(keys = provider.keys.map {
                    if (it.id == keyId) it.copy(lastUsedAt = System.currentTimeMillis(), lastError = message) else it
                })
            })
        }
    }

    private fun publish(providers: List<AiProvider>) {
        _providers.value = providers
        prefs.edit().putString(KEY_PROVIDERS, encodeProviders(providers).toString()).apply()
        normalizeSelectionLocked()
    }

    private fun normalizeSelection() {
        synchronized(lock) { normalizeSelectionLocked() }
    }

    private fun normalizeSelectionLocked() {
        val current = _selection.value
        val valid = current?.let { selection ->
            _providers.value.any { provider ->
                provider.id == selection.providerId &&
                    provider.models.any { it.id == selection.modelId && it.keyIds.isNotEmpty() }
            }
        } == true
        if (valid) return
        val fallback = bestChoice(_providers.value)?.let { AiSelection(it.provider.id, it.model.id) }
        setSelectionLocked(fallback)
    }

    private fun setSelectionLocked(selection: AiSelection?) {
        _selection.value = selection
        prefs.edit().apply {
            if (selection == null) {
                remove(KEY_SELECTED_KEY)
                remove(KEY_SELECTED_PROVIDER)
                remove(KEY_SELECTED_MODEL)
            } else {
                putString(KEY_SELECTED_PROVIDER, selection.providerId)
                putString(KEY_SELECTED_MODEL, selection.modelId)
                putString(KEY_SELECTED_KEY, selection.fixedKeyId)
            }
        }.apply()
    }

    private fun loadSelection(): AiSelection? {
        val provider = prefs.getString(KEY_SELECTED_PROVIDER, null) ?: return null
        val model = prefs.getString(KEY_SELECTED_MODEL, null) ?: return null
        return AiSelection(provider, model, prefs.getString(KEY_SELECTED_KEY, null))
    }

    private fun bestChoice(providers: List<AiProvider>): AiModelChoice? {
        val choices = modelChoices(providers)
        return choices.maxWithOrNull(
            compareBy<AiModelChoice> { it.model.capabilities.score }
                .thenByDescending { it.model.capabilities.imageOutput }
                .thenByDescending { it.model.capabilities.imageInput },
        )
    }

    private fun modelChoices(providers: List<AiProvider>): List<AiModelChoice> =
        providers.flatMap { provider ->
            provider.models
                .filter { it.keyIds.isNotEmpty() }
                .map { AiModelChoice(provider, it) }
        }.sortedWith(
            compareByDescending<AiModelChoice> { it.model.capabilities.score }
                .thenBy { it.provider.name.lowercase() }
                .thenBy { it.model.id.lowercase() },
        )

    private fun encodeProviders(providers: List<AiProvider>): JSONArray {
        val root = JSONArray()
        for (provider in providers) {
            val headers = JSONArray()
            for ((name, value) in provider.extraHeaders) {
                headers.put(JSONObject().put("name", name).put("value", value))
            }
            val keys = JSONArray()
            for (key in provider.keys) {
                keys.put(
                    JSONObject()
                        .put("id", key.id)
                        .put("label", key.label)
                        .put("secret", key.secret)
                        .put("lastSyncAt", key.lastSyncAt)
                        .put("lastError", key.lastError ?: JSONObject.NULL)
                        .put("lastUsedAt", key.lastUsedAt)
                        .put("modelCount", key.modelCount),
                )
            }
            val models = JSONArray()
            for (model in provider.models) {
                models.put(
                    JSONObject()
                        .put("id", model.id)
                        .put("name", model.name)
                        .put("keyIds", JSONArray(model.keyIds.toList()))
                        .put("manualKeyIds", JSONArray(model.manualKeyIds.toList())),
                )
            }
            root.put(
                JSONObject()
                    .put("id", provider.id)
                    .put("name", provider.name)
                    .put("listProtocol", provider.listProtocol.key)
                    .put("imageProtocol", provider.imageProtocol.key)
                    .put("authMode", provider.authMode.key)
                    .put("baseUrl", provider.baseUrl)
                    .put("modelListPath", provider.modelListPath)
                    .put("textToImagePath", provider.textToImagePath)
                    .put("imageToImagePath", provider.imageToImagePath)
                    .put("chatPath", provider.chatPath)
                    .put("extraHeaders", headers)
                    .put("keys", keys)
                    .put("models", models)
                    .put("lastSyncAt", provider.lastSyncAt),
            )
        }
        return root
    }

    private fun loadProviders(): List<AiProvider> {
        val raw = prefs.getString(KEY_PROVIDERS, null) ?: return emptyList()
        return runCatching {
            val root = JSONArray(raw)
            val providers = ArrayList<AiProvider>()
            for (i in 0 until root.length()) {
                val obj = root.optJSONObject(i) ?: continue
                val keys = ArrayList<AiKey>()
                obj.optJSONArray("keys")?.let { array ->
                    for (k in 0 until array.length()) {
                        val item = array.optJSONObject(k) ?: continue
                        keys += AiKey(
                            id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                            label = item.optString("label").ifBlank { "Key ${k + 1}" },
                            secret = item.optString("secret"),
                            lastSyncAt = item.optLong("lastSyncAt", 0L),
                            lastError = item.optString("lastError").takeIf { it.isNotBlank() && it != "null" },
                            lastUsedAt = item.optLong("lastUsedAt", 0L),
                            modelCount = item.optInt("modelCount", 0),
                        )
                    }
                }
                val models = ArrayList<AiModel>()
                obj.optJSONArray("models")?.let { array ->
                    for (m in 0 until array.length()) {
                        val item = array.optJSONObject(m) ?: continue
                        val id = item.optString("id").trim()
                        if (id.isEmpty()) continue
                        models += AiModel(
                            id = id,
                            name = item.optString("name").ifBlank { id },
                            keyIds = readStringSet(item.optJSONArray("keyIds")),
                            manualKeyIds = readStringSet(item.optJSONArray("manualKeyIds")),
                        )
                    }
                }
                val headers = linkedMapOf<String, String>()
                obj.optJSONArray("extraHeaders")?.let { array ->
                    for (h in 0 until array.length()) {
                        val item = array.optJSONObject(h) ?: continue
                        val name = item.optString("name").trim()
                        if (name.isNotBlank()) headers[name] = item.optString("value")
                    }
                }
                val imageProtocol = AiImageProtocol.from(obj.optString("imageProtocol"))
                val defaultPaths = defaultPathsFor(imageProtocol)
                providers += AiProvider(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = obj.optString("name").ifBlank { "未命名服务商" },
                    listProtocol = AiModelListProtocol.from(obj.optString("listProtocol")),
                    imageProtocol = imageProtocol,
                    authMode = AiAuthMode.from(obj.optString("authMode")),
                    baseUrl = obj.optString("baseUrl"),
                    modelListPath = obj.optString("modelListPath").ifBlank { "/models" },
                    textToImagePath = obj.optString("textToImagePath").ifBlank { defaultPaths.first },
                    imageToImagePath = obj.optString("imageToImagePath").ifBlank { defaultPaths.second },
                    chatPath = obj.optString("chatPath").ifBlank { defaultPaths.third },
                    extraHeaders = headers,
                    keys = keys,
                    models = models,
                    lastSyncAt = obj.optLong("lastSyncAt", 0L),
                )
            }
            providers
        }.getOrDefault(emptyList())
    }

    private fun readStringSet(array: JSONArray?): Set<String> {
        if (array == null) return emptySet()
        val set = linkedSetOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i)
            if (value.isNotBlank()) set += value
        }
        return set
    }

    private fun bitmapToJpeg(bitmap: Bitmap): ByteArray {
        val maxSide = 2048
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
        val work = if (scale < 0.99f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else bitmap
        val out = ByteArrayOutputStream()
        check(work.compress(Bitmap.CompressFormat.JPEG, 92, out)) { "参考图编码失败" }
        if (work !== bitmap) work.recycle()
        return out.toByteArray()
    }

    private companion object {
        const val KEY_PROVIDERS = "providers_json_v1"
        const val KEY_SELECTED_PROVIDER = "selected_provider"
        const val KEY_SELECTED_KEY = "selected_key_id"
        const val KEY_SELECTED_MODEL = "selected_model"
    }
}
