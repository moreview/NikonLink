package com.achooluv.nikonlink.ai

import java.util.UUID

/** How a provider exposes its model catalogue. */
enum class AiModelListProtocol(
    val key: String,
    val label: String,
) {
    OPENAI("openai", "OpenAI /models"),
    GEMINI("gemini", "Gemini /models");

    companion object {
        fun from(key: String?): AiModelListProtocol = entries.firstOrNull { it.key == key } ?: OPENAI
    }
}

/** How image requests are sent. Relay stations differ, so every provider can choose. */
enum class AiImageProtocol(
    val key: String,
    val label: String,
    val hint: String,
) {
    AUTO(
        "auto",
        "自动选择",
        "优先按服务商默认协议请求，失败时尝试备用生图协议",
    ),
    OPENAI_IMAGES(
        "openai_images",
        "OpenAI Images",
        "/images/generations 与 /images/edits，适合官方 OpenAI、多数 One API / New API 中转站",
    ),
    OPENAI_CHAT(
        "openai_chat",
        "Chat 多模态生图",
        "/chat/completions，通过 image_url 与 modalities 返回图片，适合只开放聊天接口的中转站",
    ),
    GEMINI_NATIVE(
        "gemini_native",
        "Gemini 原生",
        "generateContent / Imagen predict，直接使用 Google Generative Language 协议",
    ),
    STABILITY(
        "stability",
        "Stability AI v1",
        "/v1/generation/{model}/text-to-image 与 image-to-image",
    );

    companion object {
        fun from(key: String?): AiImageProtocol = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

enum class AiAuthMode(
    val key: String,
    val label: String,
) {
    BEARER("bearer", "Authorization: Bearer"),
    X_API_KEY("x_api_key", "x-api-key"),
    X_GOOGLE_API_KEY("x_google_api_key", "x-goog-api-key"),
    QUERY_KEY("query_key", "URL ?key= 参数（兼容部分中转站）"),
    NONE("none", "不鉴权");

    companion object {
        fun from(key: String?): AiAuthMode = entries.firstOrNull { it.key == key } ?: BEARER
    }
}

data class AiKey(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val secret: String,
    val lastSyncAt: Long = 0L,
    val lastError: String? = null,
    val lastUsedAt: Long = 0L,
    val modelCount: Int = 0,
)

/**
 * A model record is shared internally by provider id and may be bound to several
 * keys. The settings UI only reveals the slice bound to one key; the editor reads
 * the deduplicated union.
 */
data class AiModel(
    val id: String,
    val name: String = id,
    val keyIds: Set<String> = emptySet(),
    val manualKeyIds: Set<String> = emptySet(),
) {
    val capabilities: AiModelCapabilities get() = inferModelCapabilities(id)
}

data class AiModelCapabilities(
    val imageOutput: Boolean,
    val imageInput: Boolean,
    val chat: Boolean,
) {
    val labels: List<String>
        get() = buildList {
            if (imageOutput) add("生图")
            if (imageInput) add("图生图")
            if (chat && !imageOutput) add("对话")
            if (isEmpty()) add("通用")
        }

    val score: Int
        get() = (if (imageOutput) 100 else 0) + (if (imageInput) 40 else 0) + (if (chat) 5 else 0)
}

fun inferModelCapabilities(modelId: String): AiModelCapabilities {
    val id = modelId.lowercase()
    val imageOutput = listOf(
        "gpt-image", "dall-e", "imagen", "flux", "stable-diffusion", "stable-image",
        "sdxl", "sd3", "seedream", "kolors", "cogview", "recraft", "ideogram",
        "wanx", "image-preview", "flash-image", "image-1", "image-alpha",
        "qwen-image", "hunyuan-image", "doubao-seededit", "seededit", "stability",
    ).any { it in id }
    val imageInput = listOf(
        "vision", "gpt-4o", "gpt-4.1", "gpt-5", "gemini", "claude-3", "claude-4",
        "qwen-vl", "qwen2.5-vl", "qwen3-vl", "llava", "pixtral", "internvl",
        "omni", "-vl-", "vl-", "flash-image", "gpt-image", "seededit", "kontext",
        "step-1x", "step1x", "doubao-seedream", "doubao-seededit",
    ).any { it in id }
    val chat = listOf(
        "gpt", "claude", "gemini", "deepseek", "qwen", "llama", "mistral", "glm",
        "moonshot", "kimi", "doubao", "baichuan", "hunyuan", "ernie", "step",
    ).any { it in id }
    return AiModelCapabilities(imageOutput = imageOutput, imageInput = imageInput, chat = chat)
}

data class AiProvider(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val listProtocol: AiModelListProtocol = AiModelListProtocol.OPENAI,
    val imageProtocol: AiImageProtocol = AiImageProtocol.AUTO,
    val authMode: AiAuthMode = AiAuthMode.BEARER,
    val baseUrl: String = "",
    val modelListPath: String = "/models",
    val textToImagePath: String = "/images/generations",
    val imageToImagePath: String = "/images/edits",
    val chatPath: String = "/chat/completions",
    val extraHeaders: Map<String, String> = emptyMap(),
    val keys: List<AiKey> = emptyList(),
    val models: List<AiModel> = emptyList(),
    val lastSyncAt: Long = 0L,
) {
    val keyCount: Int get() = keys.size
    val modelCount: Int get() = models.size

    fun modelsFor(keyId: String): List<AiModel> =
        models.filter { keyId in it.keyIds }.sortedWith(compareByDescending<AiModel> { it.capabilities.score }.thenBy { it.id })
}

data class AiProviderTemplate(
    val id: String,
    val name: String,
    val listProtocol: AiModelListProtocol,
    val imageProtocol: AiImageProtocol,
    val authMode: AiAuthMode,
    val baseUrl: String,
    val modelListPath: String = "/models",
    val textToImagePath: String = "/images/generations",
    val imageToImagePath: String = "/images/edits",
    val chatPath: String = "/chat/completions",
)

val AI_PROVIDER_TEMPLATES = listOf(
    AiProviderTemplate(
        id = "openai",
        name = "OpenAI",
        listProtocol = AiModelListProtocol.OPENAI,
        imageProtocol = AiImageProtocol.OPENAI_IMAGES,
        authMode = AiAuthMode.BEARER,
        baseUrl = "https://api.openai.com/v1",
    ),
    AiProviderTemplate(
        id = "openrouter",
        name = "OpenRouter",
        listProtocol = AiModelListProtocol.OPENAI,
        imageProtocol = AiImageProtocol.OPENAI_CHAT,
        authMode = AiAuthMode.BEARER,
        baseUrl = "https://openrouter.ai/api/v1",
    ),
    AiProviderTemplate(
        id = "siliconflow",
        name = "硅基流动",
        listProtocol = AiModelListProtocol.OPENAI,
        imageProtocol = AiImageProtocol.OPENAI_IMAGES,
        authMode = AiAuthMode.BEARER,
        baseUrl = "https://api.siliconflow.cn/v1",
    ),
    AiProviderTemplate(
        id = "gemini",
        name = "Google Gemini",
        listProtocol = AiModelListProtocol.GEMINI,
        imageProtocol = AiImageProtocol.GEMINI_NATIVE,
        authMode = AiAuthMode.X_GOOGLE_API_KEY,
        baseUrl = "https://generativelanguage.googleapis.com/v1beta",
        textToImagePath = "/models/{model}:generateContent",
        imageToImagePath = "/models/{model}:generateContent",
        chatPath = "/models/{model}:generateContent",
    ),
    AiProviderTemplate(
        id = "relay-chat",
        name = "中转站 · Chat 生图",
        listProtocol = AiModelListProtocol.OPENAI,
        imageProtocol = AiImageProtocol.OPENAI_CHAT,
        authMode = AiAuthMode.BEARER,
        baseUrl = "https://your-relay.example.com/v1",
    ),
    AiProviderTemplate(
        id = "stability",
        name = "Stability AI",
        listProtocol = AiModelListProtocol.OPENAI,
        imageProtocol = AiImageProtocol.STABILITY,
        authMode = AiAuthMode.BEARER,
        baseUrl = "https://api.stability.ai",
        modelListPath = "/v1/engines/list",
        textToImagePath = "/v1/generation/{model}/text-to-image",
        imageToImagePath = "/v1/generation/{model}/image-to-image",
    ),
    AiProviderTemplate(
        id = "custom",
        name = "自定义服务商",
        listProtocol = AiModelListProtocol.OPENAI,
        imageProtocol = AiImageProtocol.AUTO,
        authMode = AiAuthMode.BEARER,
        baseUrl = "",
    ),
)

data class AiSelection(
    val providerId: String,
    val modelId: String,
    val fixedKeyId: String? = null,
)

enum class AiOutputResolution(
    val key: String,
    val label: String,
) {
    STANDARD("1k", "标准 1K"),
    HIGH("2k", "高清 2K"),
    ULTRA("4k", "超清 4K");
}

fun encodeAiSize(aspectRatio: String, resolution: AiOutputResolution): String =
    "${aspectRatio.trim()}@${resolution.key}"

data class AiSyncOutcome(
    val successfulKeys: Int,
    val failedKeys: Int,
    val modelCount: Int,
    val lastError: String? = null,
)

fun maskSecret(secret: String): String {
    val value = secret.trim()
    if (value.isEmpty()) return "未填写"
    if (value.length <= 8) return "••••" + value.takeLast(2)
    return value.take(3) + "••••••" + value.takeLast(4)
}

fun providerPathWithModel(path: String, modelId: String): String =
    if ("{model}" in path) path.replace("{model}", modelId.trim().removePrefix("models/"))
    else path

fun defaultPathsFor(protocol: AiImageProtocol): Triple<String, String, String> = when (protocol) {
    AiImageProtocol.OPENAI_IMAGES, AiImageProtocol.OPENAI_CHAT, AiImageProtocol.AUTO ->
        Triple("/images/generations", "/images/edits", "/chat/completions")
    AiImageProtocol.GEMINI_NATIVE ->
        Triple("/models/{model}:generateContent", "/models/{model}:generateContent", "/models/{model}:generateContent")
    AiImageProtocol.STABILITY ->
        Triple("/v1/generation/{model}/text-to-image", "/v1/generation/{model}/image-to-image", "/chat/completions")
}
