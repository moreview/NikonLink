package com.achooluv.nikonlink.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AiPromptPreset(
    val id: String,
    val name: String,
    val prompt: String,
    val builtIn: Boolean = false,
)

val builtInAiPromptPresets = listOf(
    AiPromptPreset("portrait", "自然人像", "自然清透的人像写真，柔和棚拍光，真实肤质，眼神有光，背景干净", true),
    AiPromptPreset("cinema", "电影感", "电影感画面，低饱和青橙色调，浅景深，柔和逆光，细腻氛围", true),
    AiPromptPreset("anime", "日系动漫", "日系动漫插画，干净线条，通透色彩，精致光影，高完成度", true),
    AiPromptPreset("guofeng", "新中式", "新中式国风画面，留白构图，柔和宣纸质感，典雅配色", true),
    AiPromptPreset("cyber", "赛博霓虹", "赛博朋克霓虹夜景，蓝紫与暖橙对比光，未来都市，雨后反光", true),
    AiPromptPreset("product", "商业棚拍", "简洁商品棚拍，纯色背景，商业摄影柔光，细节清晰，高级质感", true),
    AiPromptPreset("restore", "修复增强", "保持原图主体、构图和真实感，修复瑕疵并提升清晰度与光影层次", true),
    AiPromptPreset("travel", "清透旅拍", "清透旅拍质感，通透蓝天与自然肤色，轻胶片色彩，层次干净", true),
)

/** Persists user-defined prompt presets; built-in presets stay read-only. */
class AiPromptPresetStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("nikonlink.ai.prompts", Context.MODE_PRIVATE)

    var customPresets by mutableStateOf(load())
        private set

    val presets: List<AiPromptPreset>
        get() = builtInAiPromptPresets + customPresets

    fun save(name: String, prompt: String): AiPromptPreset? {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) return null
        val label = name.trim().ifBlank { "自定义 ${customPresets.size + 1}" }
        val existing = customPresets.firstOrNull { it.name == label }
        val preset = AiPromptPreset(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = label,
            prompt = cleanPrompt,
        )
        customPresets = if (existing == null) customPresets + preset else customPresets.map { if (it.id == existing.id) preset else it }
        persist()
        return preset
    }

    fun remove(id: String) {
        if (customPresets.none { it.id == id }) return
        customPresets = customPresets.filterNot { it.id == id }
        persist()
    }

    private fun load(): List<AiPromptPreset> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    if (id.isBlank()) continue
                    val name = item.optString("name").ifBlank { "自定义预设" }
                    val prompt = item.optString("prompt").trim()
                    if (prompt.isNotBlank()) add(AiPromptPreset(id, name, prompt))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persist() {
        val array = JSONArray()
        customPresets.forEach { preset ->
            array.put(
                JSONObject()
                    .put("id", preset.id)
                    .put("name", preset.name)
                    .put("prompt", preset.prompt),
            )
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    private companion object {
        const val KEY = "custom_presets"
    }
}
