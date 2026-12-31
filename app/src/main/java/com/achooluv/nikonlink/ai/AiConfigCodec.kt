package com.achooluv.nikonlink.ai

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Same provider records in preferences and in the versioned Windows transfer file. */
internal object AiConfigCodec {
    fun encodeProviders(providers: List<AiProvider>): JSONArray {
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

    fun export(providers: List<AiProvider>, current: AiSelection?): String {
        require(providers.isNotEmpty())
        return JSONObject().put("format", "nikonlink.ai").put("version", 1)
            .put("providers", encodeProviders(providers))
            .put("selectedProvider", current?.providerId.orEmpty())
            .put("selectedModel", current?.modelId.orEmpty())
            .put("selectedKey", current?.fixedKeyId.orEmpty()).toString(2)
    }

    fun parse(text: String): Pair<List<AiProvider>, AiSelection?> {
        val root = JSONObject(text.removePrefix("\uFEFF"))
        require(root.getString("format") == "nikonlink.ai" && root.getInt("version") == 1)
        val rows = root.getJSONArray("providers")
        require(rows.length() > 0)
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            require(row.getString("id").isNotBlank() && row.getString("name").isNotBlank())
            row.getString("baseUrl")
            require(AiAuthMode.entries.any { it.key == row.getString("authMode") })
            require(AiImageProtocol.entries.any { it.key == row.getString("imageProtocol") })
            require(AiModelListProtocol.entries.any { it.key == row.getString("listProtocol") })
            val headers = row.getJSONArray("extraHeaders")
            for (h in 0 until headers.length()) {
                headers.getJSONObject(h).getString("name")
                headers.getJSONObject(h).getString("value")
            }
            for (field in listOf("modelListPath", "textToImagePath", "imageToImagePath", "chatPath")) {
                row.getString(field)
            }
            val keys = row.getJSONArray("keys")
            for (j in 0 until keys.length()) {
                val key = keys.getJSONObject(j)
                require(key.getString("id").isNotBlank())
                key.getString("secret")
            }
            val models = row.getJSONArray("models")
            for (j in 0 until models.length()) {
                val model = models.getJSONObject(j)
                require(model.getString("id").isNotBlank())
                model.getJSONArray("keyIds")
            }
        }
        val next = decodeProviders(rows.toString())
        require(next.size == rows.length() && next.distinctBy { it.id }.size == next.size)
        for (provider in next) {
            val ids = provider.keys.map { it.id }.toSet()
            require(provider.models.distinctBy { it.id }.size == provider.models.size)
            require(ids.size == provider.keys.size && provider.models.all {
                ids.containsAll(it.keyIds) && it.keyIds.containsAll(it.manualKeyIds)
            })
        }
        val selection = AiSelection(root.optString("selectedProvider"), root.optString("selectedModel"),
            root.optString("selectedKey").takeIf { it.isNotBlank() })
        val valid = next.any { p -> p.id == selection.providerId && p.models.any { m ->
            m.id == selection.modelId && m.keyIds.isNotEmpty() &&
                (selection.fixedKeyId == null || selection.fixedKeyId in m.keyIds)
        } }
        return next to selection.takeIf { valid }
    }

    fun decodeProviders(raw: String): List<AiProvider> {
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
}
