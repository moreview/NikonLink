package com.achooluv.nikonlink.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class AiGenerationMode { TEXT_TO_IMAGE, IMAGE_TO_IMAGE }

internal class AiServiceException(
    message: String,
    val statusCode: Int? = null,
    val retryWithAnotherKey: Boolean = statusCode == null ||
        statusCode == 401 || statusCode == 403 || statusCode == 408 ||
        statusCode == 409 || statusCode == 429 || statusCode in 500..599,
) : IOException(message)

/** Minimal dependency-free HTTP client for model discovery and image generation. */
internal object AiClient {

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val MODEL_READ_TIMEOUT_MS = 30_000
    private const val IMAGE_READ_TIMEOUT_MS = 180_000
    private const val MAX_IMAGE_BYTES = 40 * 1024 * 1024

    private data class HttpResponse(val code: Int, val body: ByteArray) {
        val text: String get() = body.toString(StandardCharsets.UTF_8)
    }

    suspend fun fetchModels(provider: AiProvider, key: AiKey): List<AiModel> = withContext(Dispatchers.IO) {
        when (provider.listProtocol) {
            AiModelListProtocol.GEMINI -> fetchGeminiModels(provider, key)
            AiModelListProtocol.OPENAI -> fetchOpenAiModels(provider, key)
        }
    }

    suspend fun generate(
        provider: AiProvider,
        key: AiKey,
        modelId: String,
        mode: AiGenerationMode,
        prompt: String,
        sourceJpegs: List<ByteArray>,
        size: String,
        maskPng: ByteArray? = null,
    ): ByteArray = withContext(Dispatchers.IO) {
        if (prompt.isBlank()) throw AiServiceException("请先填写画面描述")
        if (mode == AiGenerationMode.IMAGE_TO_IMAGE && sourceJpegs.isEmpty()) {
            throw AiServiceException("图生图需要先选择一张图片")
        }
        require(maskPng == null || (provider.imageProtocol == AiImageProtocol.OPENAI_IMAGES && mode == AiGenerationMode.IMAGE_TO_IMAGE))
        when (provider.imageProtocol) {
            AiImageProtocol.OPENAI_IMAGES -> generateOpenAiImages(provider, key, modelId, mode, prompt, sourceJpegs, size, maskPng)
            AiImageProtocol.OPENAI_CHAT -> generateOpenAiChat(provider, key, modelId, mode, prompt, sourceJpegs, size)
            AiImageProtocol.GEMINI_NATIVE -> generateGemini(provider, key, modelId, mode, prompt, sourceJpegs, size)
            AiImageProtocol.STABILITY -> generateStability(provider, key, modelId, mode, prompt, sourceJpegs, size)
            AiImageProtocol.AUTO -> generateAuto(provider, key, modelId, mode, prompt, sourceJpegs, size)
        }
    }

    private fun generateAuto(
        provider: AiProvider,
        key: AiKey,
        modelId: String,
        mode: AiGenerationMode,
        prompt: String,
        sourceJpegs: List<ByteArray>,
        size: String,
    ): ByteArray {
        val order = when {
            modelId.lowercase().contains("imagen") -> listOf(
                AiImageProtocol.GEMINI_NATIVE,
                AiImageProtocol.OPENAI_IMAGES,
            )
            provider.listProtocol == AiModelListProtocol.GEMINI -> listOf(
                AiImageProtocol.GEMINI_NATIVE,
                AiImageProtocol.OPENAI_CHAT,
            )
            else -> listOf(
                AiImageProtocol.OPENAI_IMAGES,
                AiImageProtocol.OPENAI_CHAT,
            )
        }
        var last: AiServiceException? = null
        for (protocol in order) {
            try {
                return when (protocol) {
                    AiImageProtocol.OPENAI_IMAGES -> generateOpenAiImages(provider, key, modelId, mode, prompt, sourceJpegs, size)
                    AiImageProtocol.OPENAI_CHAT -> generateOpenAiChat(provider, key, modelId, mode, prompt, sourceJpegs, size)
                    AiImageProtocol.GEMINI_NATIVE -> generateGemini(provider, key, modelId, mode, prompt, sourceJpegs, size)
                    AiImageProtocol.STABILITY -> generateStability(provider, key, modelId, mode, prompt, sourceJpegs, size)
                    AiImageProtocol.AUTO -> error("unreachable")
                }
            } catch (e: AiServiceException) {
                last = e
                if (!canTryFallback(e)) throw e
            }
        }
        throw last ?: AiServiceException("服务商没有返回图片")
    }

    private fun canTryFallback(error: AiServiceException): Boolean =
        error.statusCode == 400 || error.statusCode == 404 || error.statusCode == 405 ||
            error.statusCode == 422 || error.statusCode == 501

    private fun fetchOpenAiModels(provider: AiProvider, key: AiKey): List<AiModel> {
        val path = provider.modelListPath.ifBlank { "/models" }
        val response = request(provider, key, path, "GET", readTimeout = MODEL_READ_TIMEOUT_MS)
        ensureSuccess(response, "拉取模型失败")
        val root = parseJson(response.text)
        val entries = ArrayList<JSONObject>()
        root.optJSONArray("data")?.let { array ->
            for (i in 0 until array.length()) array.optJSONObject(i)?.let(entries::add)
        }
        root.optJSONArray("models")?.let { array ->
            for (i in 0 until array.length()) array.optJSONObject(i)?.let(entries::add)
        }
        root.optJSONArray("engines")?.let { array ->
            for (i in 0 until array.length()) array.optJSONObject(i)?.let(entries::add)
        }
        root.optJSONObject("data")?.optJSONArray("models")?.let { array ->
            for (i in 0 until array.length()) array.optJSONObject(i)?.let(entries::add)
        }
        if (entries.isEmpty() && root.has("id")) entries += root

        val seen = LinkedHashMap<String, AiModel>()
        for (entry in entries) {
            val id = firstNonBlank(
                entry.optString("id"),
                entry.optString("model"),
                entry.optString("name"),
            ) ?: continue
            val display = firstNonBlank(
                entry.optString("display_name"),
                entry.optString("displayName"),
                entry.optString("name"),
            )?.takeIf { it != id && !it.startsWith("/") } ?: id
            seen.putIfAbsent(id, AiModel(id = id, name = display, keyIds = setOf(key.id)))
        }
        return seen.values.sortedBy { it.id.lowercase() }
    }

    private fun fetchGeminiModels(provider: AiProvider, key: AiKey): List<AiModel> {
        val seen = LinkedHashMap<String, AiModel>()
        var pageToken: String? = null
        for (page in 0 until 6) {
            val query = linkedMapOf("pageSize" to "1000")
            if (!pageToken.isNullOrBlank()) query["pageToken"] = pageToken!!
            val path = provider.modelListPath.ifBlank { "/models" }
            val response = request(
                provider, key, path, "GET", query = query, readTimeout = MODEL_READ_TIMEOUT_MS,
            )
            ensureSuccess(response, "拉取模型失败")
            val root = parseJson(response.text)
            val array = root.optJSONArray("models") ?: JSONArray()
            for (i in 0 until array.length()) {
                val entry = array.optJSONObject(i) ?: continue
                val raw = entry.optString("name").ifBlank { entry.optString("id") }
                val id = raw.trim().removePrefix("models/")
                if (id.isEmpty()) continue
                val display = firstNonBlank(
                    entry.optString("displayName"),
                    entry.optString("display_name"),
                    id,
                ) ?: id
                seen.putIfAbsent(id, AiModel(id = id, name = display, keyIds = setOf(key.id)))
            }
            pageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() }
            if (pageToken == null) break
        }
        return seen.values.sortedBy { it.id.lowercase() }
    }

    private fun generateOpenAiImages(
        provider: AiProvider,
        key: AiKey,
        modelId: String,
        mode: AiGenerationMode,
        prompt: String,
        sourceJpegs: List<ByteArray>,
        size: String,
        maskPng: ByteArray? = null,
    ): ByteArray {
        val path = if (mode == AiGenerationMode.TEXT_TO_IMAGE) {
            provider.textToImagePath.ifBlank { "/images/generations" }
        } else {
            provider.imageToImagePath.ifBlank { "/images/edits" }
        }
        val response = if (mode == AiGenerationMode.TEXT_TO_IMAGE) {
            val body = JSONObject()
                .put("model", modelId)
                .put("prompt", prompt)
                .put("n", 1)
                .put("size", normalizeOpenAiSize(size))
            if (modelId.lowercase().contains("dall-e")) body.put("response_format", "b64_json")
            requestJson(provider, key, path, "POST", body, IMAGE_READ_TIMEOUT_MS)
        } else {
            val fields = linkedMapOf(
                "model" to modelId,
                "prompt" to prompt,
                "n" to "1",
                "size" to normalizeOpenAiSize(size),
            )
            if (modelId.lowercase().contains("dall-e")) fields["response_format"] = "b64_json"
            // OpenAI-compatible relays accept repeated image[] fields for
            // multi-reference edits; keep the single-image field for widest
            // compatibility and retry repeated "image" fields when a relay
            // rejects the bracketed variant.
            val fieldName = openAiImageFieldName(sourceJpegs.size)
            val maskFiles = maskPng?.let { listOf("mask" to it) }.orEmpty()
            val files = sourceJpegs.map { fieldName to it } + maskFiles
            val firstResponse = requestMultipart(
                provider, key, path, fields, files, IMAGE_READ_TIMEOUT_MS,
            )
            if (sourceJpegs.size > 1 && firstResponse.code in setOf(400, 415, 422) &&
                firstResponse.text.contains("image", ignoreCase = true)
            ) {
                requestMultipart(
                    provider, key, path, fields,
                    sourceJpegs.map { "image" to it } + maskFiles,
                    IMAGE_READ_TIMEOUT_MS,
                )
            } else {
                firstResponse
            }
        }
        if (response.code !in 200..299) throw apiError(response.code, response.text, "图片生成失败")
        return extractImageBytes(response.text)
            ?: throw AiServiceException("服务商返回成功，但响应里没有图片数据", response.code)
    }

    private fun generateOpenAiChat(
        provider: AiProvider,
        key: AiKey,
        modelId: String,
        mode: AiGenerationMode,
        prompt: String,
        sourceJpegs: List<ByteArray>,
        size: String,
    ): ByteArray {
        val parts = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
        if (mode == AiGenerationMode.IMAGE_TO_IMAGE) {
            sourceJpegs.forEach { source ->
                val dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(source, Base64.NO_WRAP)
                parts.put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", dataUrl)),
                )
            }
        }
        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", parts))
        val body = JSONObject()
            .put("model", modelId)
            .put("messages", messages)
            .put("modalities", JSONArray().put("image").put("text"))
            .put("image_config", JSONObject().put("aspect_ratio", aspectRatioForSize(size))
                .put("image_size", parseSizeSpec(size).resolution.uppercase()))
            .put("stream", false)
        val path = provider.chatPath.ifBlank { "/chat/completions" }
        val response = requestJson(provider, key, path, "POST", body, IMAGE_READ_TIMEOUT_MS)
        if (response.code !in 200..299) throw apiError(response.code, response.text, "图片生成失败")
        return extractImageBytes(response.text)
            ?: throw AiServiceException("服务商只返回了文字，没有返回图片；请确认该模型支持图像输出", response.code)
    }

    private fun generateGemini(
        provider: AiProvider,
        key: AiKey,
        modelId: String,
        mode: AiGenerationMode,
        prompt: String,
        sourceJpegs: List<ByteArray>,
        size: String,
    ): ByteArray {
        if (modelId.lowercase().contains("imagen")) {
            if (mode == AiGenerationMode.IMAGE_TO_IMAGE) {
                throw AiServiceException("Imagen 模型暂不支持图生图，请切换到 Gemini 图像模型", 400)
            }
            val body = JSONObject()
                .put("instances", JSONArray().put(JSONObject().put("prompt", prompt)))
                .put(
                    "parameters",
                    JSONObject()
                        .put("sampleCount", 1)
                        .put("aspectRatio", aspectRatioForSize(size)),
                )
            val configured = provider.textToImagePath
            val path = if (configured.isBlank() || configured.startsWith("/images") || configured.startsWith("/chat")) {
                "/models/{model}:predict"
            } else {
                configured
            }
            val response = requestJson(
                provider, key, providerPathWithModel(path, modelId), "POST", body, IMAGE_READ_TIMEOUT_MS,
            )
            if (response.code !in 200..299) throw apiError(response.code, response.text, "Imagen 生成失败")
            return extractImageBytes(response.text)
                ?: throw AiServiceException("Imagen 响应里没有图片数据", response.code)
        }

        val contentParts = JSONArray().put(JSONObject().put("text", prompt))
        if (mode == AiGenerationMode.IMAGE_TO_IMAGE) {
            sourceJpegs.forEach { source ->
                contentParts.put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", Base64.encodeToString(source, Base64.NO_WRAP)),
                    ),
                )
            }
        }
        val generationConfig = JSONObject()
            .put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
        val parsedSize = parseSizeSpec(size)
        run {
            val imageConfig = JSONObject().put("aspectRatio", aspectRatioForSize(size))
            if (parsedSize.resolution != "1k") imageConfig.put("imageSize", parsedSize.resolution.uppercase())
            generationConfig.put("imageConfig", imageConfig)
        }
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", contentParts)))
            .put("generationConfig", generationConfig)
        val configured = if (mode == AiGenerationMode.TEXT_TO_IMAGE) provider.textToImagePath else provider.imageToImagePath
        val path = if (configured.isBlank() || configured.startsWith("/images") || configured.startsWith("/chat")) {
            "/models/{model}:generateContent"
        } else {
            configured
        }
        val response = requestJson(
            provider, key, providerPathWithModel(path, modelId), "POST", body, IMAGE_READ_TIMEOUT_MS,
        )
        if (response.code !in 200..299) throw apiError(response.code, response.text, "Gemini 图片生成失败")
        return extractImageBytes(response.text)
            ?: throw AiServiceException("Gemini 响应里没有图片；请确认模型支持图像输出", response.code)
    }

    private fun generateStability(
        provider: AiProvider,
        key: AiKey,
        modelId: String,
        mode: AiGenerationMode,
        prompt: String,
        sourceJpegs: List<ByteArray>,
        size: String,
    ): ByteArray {
        if (mode == AiGenerationMode.IMAGE_TO_IMAGE && sourceJpegs.size > 1) {
            throw AiServiceException("Stability AI v1 协议仅支持单张参考图", 400)
        }
        val (width, height) = dimensionsForSize(size)
        val path = if (mode == AiGenerationMode.TEXT_TO_IMAGE) {
            provider.textToImagePath.ifBlank { "/v1/generation/{model}/text-to-image" }
        } else {
            provider.imageToImagePath.ifBlank { "/v1/generation/{model}/image-to-image" }
        }
        val response = if (mode == AiGenerationMode.TEXT_TO_IMAGE) {
            val body = JSONObject()
                .put("text_prompts", JSONArray().put(JSONObject().put("text", prompt)))
                .put("cfg_scale", 7)
                .put("height", height)
                .put("width", width)
                .put("samples", 1)
                .put("steps", 30)
            requestJson(provider, key, providerPathWithModel(path, modelId), "POST", body, IMAGE_READ_TIMEOUT_MS)
        } else {
            val fields = linkedMapOf(
                "text_prompts[0][text]" to prompt,
                "cfg_scale" to "7",
                "samples" to "1",
                "steps" to "30",
            )
            requestMultipart(
                provider, key, providerPathWithModel(path, modelId), fields,
                listOf("init_image" to sourceJpegs.first()), IMAGE_READ_TIMEOUT_MS,
            )
        }
        if (response.code !in 200..299) throw apiError(response.code, response.text, "Stability 图片生成失败")
        return extractImageBytes(response.text)
            ?: throw AiServiceException("Stability 响应里没有图片数据", response.code)
    }

    private fun requestJson(
        provider: AiProvider,
        key: AiKey,
        path: String,
        method: String,
        body: JSONObject,
        readTimeout: Int,
    ): HttpResponse = request(
        provider, key, path, method,
        body = body.toString().toByteArray(StandardCharsets.UTF_8),
        contentType = "application/json; charset=utf-8",
        readTimeout = readTimeout,
    )

    private fun requestMultipart(
        provider: AiProvider,
        key: AiKey,
        path: String,
        fields: Map<String, String>,
        files: List<Pair<String, ByteArray>>,
        readTimeout: Int,
    ): HttpResponse {
        val boundary = "----NikonLink" + System.nanoTime()
        val out = ByteArrayOutputStream()
        for ((name, value) in fields) {
            out.write(
                ("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
                    .toByteArray(StandardCharsets.UTF_8),
            )
        }
        files.forEachIndexed { index, (name, bytes) ->
            val mime = if (name == "mask") "image/png" else "image/jpeg"
            val filename = if (name == "mask") "mask.png" else if (files.size == 1) "source.jpg" else "source-${index + 1}.jpg"
            out.write(
                ("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"; filename=\"$filename\"\r\n" +
                    "Content-Type: $mime\r\n\r\n").toByteArray(StandardCharsets.UTF_8),
            )
            out.write(bytes)
            out.write("\r\n".toByteArray(StandardCharsets.UTF_8))
        }
        out.write("--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8))
        return request(
            provider, key, path, "POST",
            body = out.toByteArray(),
            contentType = "multipart/form-data; boundary=$boundary",
            readTimeout = readTimeout,
        )
    }

    private fun request(
        provider: AiProvider,
        key: AiKey,
        path: String,
        method: String,
        body: ByteArray? = null,
        contentType: String? = null,
        query: Map<String, String> = emptyMap(),
        readTimeout: Int = MODEL_READ_TIMEOUT_MS,
    ): HttpResponse {
        if (provider.baseUrl.isBlank() && !path.startsWith("http://") && !path.startsWith("https://")) {
            throw AiServiceException("请先在设置里填写服务商 Base URL")
        }
        var urlString = if (path.startsWith("http://") || path.startsWith("https://")) {
            path
        } else {
            provider.baseUrl.trimEnd('/') + "/" + path.trimStart('/')
        }
        val allQuery = linkedMapOf<String, String>()
        allQuery.putAll(query)
        if (provider.authMode == AiAuthMode.QUERY_KEY) allQuery["key"] = key.secret
        if (allQuery.isNotEmpty()) {
            val joiner = if ('?' in urlString) "&" else "?"
            urlString += joiner + allQuery.entries.joinToString("&") {
                urlEncode(it.key) + "=" + urlEncode(it.value)
            }
        }
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            this.readTimeout = readTimeout
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("Accept", "application/json")
            when (provider.authMode) {
                AiAuthMode.BEARER -> setRequestProperty("Authorization", "Bearer ${key.secret}")
                AiAuthMode.X_API_KEY -> setRequestProperty("x-api-key", key.secret)
                AiAuthMode.X_GOOGLE_API_KEY -> setRequestProperty("x-goog-api-key", key.secret)
                AiAuthMode.QUERY_KEY, AiAuthMode.NONE -> Unit
            }
            for ((name, value) in provider.extraHeaders) {
                if (name.isNotBlank() && value.isNotBlank()) setRequestProperty(name.trim(), value.trim())
            }
            if (contentType != null) setRequestProperty("Content-Type", contentType)
            if (body != null) {
                doOutput = true
                setFixedLengthStreamingMode(body.size)
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_IMAGE_BYTES) throw AiServiceException("服务商返回的数据过大")
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            } ?: ByteArray(0)
            return HttpResponse(code, bytes)
        } catch (e: AiServiceException) {
            throw e
        } catch (_: IOException) {
            throw AiServiceException("网络请求失败：请检查网络；连接相机 Wi-Fi 时需切换到可上网的 Wi-Fi")
        } finally {
            connection.disconnect()
        }
    }

    private fun ensureSuccess(response: HttpResponse, prefix: String) {
        if (response.code !in 200..299) throw apiError(response.code, response.text, prefix)
        if (response.body.isEmpty()) throw AiServiceException("模型列表返回了空响应", response.code)
    }

    private fun parseJson(text: String): JSONObject {
        if (text.isBlank()) throw AiServiceException("模型列表返回了空响应")
        return try {
            val trimmed = text.trim()
            if (trimmed.startsWith("[")) JSONObject().put("data", JSONArray(trimmed)) else JSONObject(trimmed)
        } catch (_: Exception) {
            throw AiServiceException("模型列表不是有效的 JSON 响应")
        }
    }

    private fun apiError(code: Int, responseText: String, prefix: String): AiServiceException {
        val detail = extractErrorDetail(responseText)
        val base = when (code) {
            400, 422 -> "请求参数不被服务商接受，请检查模型 ID、生图协议和接口路径"
            401 -> "API Key 无效或已失效"
            403 -> "API Key 没有调用该模型/接口的权限"
            404 -> "接口或模型不存在，请检查 Base URL、协议与模型 ID"
            405 -> "该接口不支持当前请求方式，请切换生图协议或路径"
            408 -> "服务商请求超时"
            429 -> "请求过于频繁或账户额度不足"
            in 500..599 -> "服务商暂时不可用（HTTP $code）"
            else -> "$prefix（HTTP $code）"
        }
        val extra = detail.takeIf { it.isNotBlank() }?.let { "：${it.take(180)}" }.orEmpty()
        return AiServiceException(base + extra, statusCode = code)
    }

    private fun extractErrorDetail(text: String): String {
        if (text.isBlank()) return ""
        return runCatching {
            val trimmed = text.trim()
            val root = if (trimmed.startsWith("[")) JSONArray(trimmed).optJSONObject(0) else JSONObject(trimmed)
            val error = root?.opt("error")
            when (error) {
                is JSONObject -> firstNonBlank(
                    error.optString("message"),
                    error.optString("detail"),
                    error.optString("type"),
                ).orEmpty()
                is String -> error
                else -> firstNonBlank(
                    root?.optString("message"),
                    root?.optString("detail"),
                    root?.optString("msg"),
                ).orEmpty()
            }
        }.getOrDefault(text.take(180)).trim()
    }

    private fun extractImageBytes(responseText: String): ByteArray? {
        extractFromJson(responseText)?.let { return it }
        val dataUri = Regex("data:image/[^;]+;base64,([A-Za-z0-9+/=\\r\\n]+)")
            .find(responseText)?.groupValues?.getOrNull(1)
        return dataUri?.let(::decodeBase64)
    }

    private fun extractFromJson(responseText: String): ByteArray? {
        val root = runCatching {
            val trimmed = responseText.trim()
            if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
        }.getOrNull() ?: return null
        val json = root as? JSONObject ?: return null

        json.optJSONArray("data")?.let { data ->
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                resolveReference(
                    firstNonBlank(item.optString("b64_json"), item.optString("base64"), item.optString("image")),
                )?.let { return it }
                resolveReference(item.optString("url"))?.let { return it }
            }
        }
        json.optJSONArray("artifacts")?.let { artifacts ->
            for (i in 0 until artifacts.length()) {
                val item = artifacts.optJSONObject(i) ?: continue
                resolveReference(firstNonBlank(item.optString("base64"), item.optString("b64_json")))
                    ?.let { return it }
            }
        }
        json.optJSONArray("predictions")?.let { predictions ->
            for (i in 0 until predictions.length()) {
                val item = predictions.optJSONObject(i) ?: continue
                resolveReference(
                    firstNonBlank(item.optString("bytesBase64Encoded"), item.optString("imageBytes")),
                )?.let { return it }
            }
        }
        extractFromGemini(json)?.let { return it }
        extractFromChoices(json)?.let { return it }
        resolveReference(
            firstNonBlank(json.optString("b64_json"), json.optString("image"), json.optString("base64")),
        )?.let { return it }
        json.optJSONObject("image")?.let { nested ->
            resolveReference(
                firstNonBlank(nested.optString("b64_json"), nested.optString("base64"), nested.optString("url")),
            )?.let { return it }
        }
        return null
    }

    private fun extractFromGemini(root: JSONObject): ByteArray? {
        val candidates = root.optJSONArray("candidates") ?: return null
        for (i in 0 until candidates.length()) {
            val content = candidates.optJSONObject(i)?.optJSONObject("content") ?: continue
            val parts = content.optJSONArray("parts") ?: continue
            for (p in 0 until parts.length()) {
                val part = parts.optJSONObject(p) ?: continue
                val inline = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data") ?: continue
                resolveReference(firstNonBlank(inline.optString("data"), inline.optString("base64")))
                    ?.let { return it }
            }
        }
        return null
    }

    private fun extractFromChoices(root: JSONObject): ByteArray? {
        val choices = root.optJSONArray("choices") ?: return null
        for (i in 0 until choices.length()) {
            val message = choices.optJSONObject(i)?.optJSONObject("message") ?: continue
            message.optJSONArray("images")?.let { images ->
                for (j in 0 until images.length()) {
                    val image = images.optJSONObject(j) ?: continue
                    val imageUrl = image.opt("image_url")
                    val ref = when (imageUrl) {
                        is JSONObject -> firstNonBlank(imageUrl.optString("url"), imageUrl.optString("b64_json"))
                        is String -> imageUrl
                        else -> firstNonBlank(
                            image.optString("url"), image.optString("b64_json"), image.optString("data"),
                        )
                    }
                    resolveReference(ref)?.let { return it }
                }
            }
            when (val content = message.opt("content")) {
                is String -> {
                    extractDataUri(content)?.let { return it }
                    Regex("https?://[^\\s)\"']+").find(content)?.value?.let { url ->
                        fetchImageUrl(url)?.let { return it }
                    }
                    if (content.length > 200 && content.none { it == ' ' || it == '\n' }) {
                        runCatching { Base64.decode(content, Base64.DEFAULT) }.getOrNull()
                            ?.takeIf { it.size > 128 }?.let { return it }
                    }
                }
                is JSONArray -> {
                    for (j in 0 until content.length()) {
                        val part = content.optJSONObject(j) ?: continue
                        val imageUrl = part.opt("image_url")
                        val ref = when (imageUrl) {
                            is JSONObject -> firstNonBlank(imageUrl.optString("url"), imageUrl.optString("b64_json"))
                            is String -> imageUrl
                            else -> null
                        }
                        if (ref != null) resolveReference(ref)?.let { return it }
                        extractDataUri(part.optString("text"))?.let { return it }
                        val type = part.optString("type")
                        if (type == "output_image" || type == "image") {
                            resolveReference(part.optString("data"))?.let { return it }
                        }
                    }
                }
            }
        }
        return null
    }

    private fun resolveReference(ref: String?): ByteArray? {
        val value = ref?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value.startsWith("data:image", ignoreCase = true)) return extractDataUri(value)
        if (value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)) {
            return fetchImageUrl(value)
        }
        return decodeBase64(value)
    }

    private fun extractDataUri(text: String): ByteArray? {
        val value = text.trim()
        val comma = value.indexOf(',')
        if (comma < 0 || !value.startsWith("data:image", ignoreCase = true)) return null
        return decodeBase64(value.substring(comma + 1))
    }

    private fun decodeBase64(value: String): ByteArray? {
        val clean = value.trim().replace("\r", "").replace("\n", "").replace(" ", "")
        if (clean.length < 32) return null
        return runCatching { Base64.decode(clean, Base64.DEFAULT) }.getOrNull()?.takeIf { it.size > 128 }
    }

    private fun fetchImageUrl(url: String): ByteArray? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = IMAGE_READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "image/*,*/*;q=0.8")
            }
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_IMAGE_BYTES) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray().takeIf { it.size > 128 }
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private data class ParsedSize(
        val aspect: String,
        val resolution: String,
    )

    private fun parseSizeSpec(size: String): ParsedSize {
        val parts = size.trim().lowercase().split('@', limit = 2)
        val aspect = parts.getOrNull(0).orEmpty().ifBlank { "1:1" }
        val resolution = parts.getOrNull(1)?.takeIf { it in setOf("1k", "2k", "4k") } ?: "1k"
        return ParsedSize(aspect, resolution)
    }

    private fun normalizeOpenAiSize(size: String): String {
        val raw = size.trim().lowercase()
        if (Regex("\\d+x\\d+").matches(raw)) return raw
        val (width, height) = dimensionsForSize(size)
        return "${width}x${height}"
    }

    internal fun openAiImageFieldName(imageCount: Int): String =
        if (imageCount <= 1) "image" else "image[]"

    internal fun dimensionsForSize(size: String): Pair<Int, Int> {
        val raw = size.trim().lowercase()
        if (Regex("\\d+x\\d+").matches(raw)) {
            val pieces = raw.split('x')
            val width = pieces.getOrNull(0)?.toIntOrNull()?.coerceIn(64, 8192) ?: 1024
            val height = pieces.getOrNull(1)?.toIntOrNull()?.coerceIn(64, 8192) ?: 1024
            return width to height
        }
        val parsed = parseSizeSpec(raw)
        val (w, h) = aspectRatioForSize(size).split(":").map { it.toInt() }
        val edge = when (parsed.resolution) {
            "4k" -> 4096
            "2k" -> 2048
            else -> 1024
        }
        // Round the short edge, never merge portrait or landscape ratios.
        val major = maxOf(w, h)
        return (edge * w + major / 2) / major to (edge * h + major / 2) / major
    }

    internal fun aspectRatioForSize(size: String): String = parseSizeSpec(size).aspect
        .takeIf { it in setOf("1:1", "3:4", "4:3", "3:2", "2:3", "16:9", "9:16") } ?: "1:1"

    private fun firstNonBlank(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }?.trim()

    private fun urlEncode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
}
