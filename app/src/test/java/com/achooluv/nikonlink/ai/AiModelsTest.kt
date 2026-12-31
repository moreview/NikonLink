package com.achooluv.nikonlink.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiModelsTest {

    @Test
    fun `maskSecret never exposes the full key`() {
        assertEquals("未填写", maskSecret(""))
        assertEquals("••••cd", maskSecret("abcd"))
        assertEquals("sk-••••••7890", maskSecret("sk-1234567890"))
    }

    @Test
    fun `provider path replaces a full model prefix once`() {
        assertEquals(
            "/models/imagen-3.0:predict",
            providerPathWithModel("/models/{model}:predict", "models/imagen-3.0"),
        )
        assertEquals("/images/generations", providerPathWithModel("/images/generations", "gpt-image-1"))
    }

    @Test
    fun `protocol defaults keep relay paths separate`() {
        assertEquals(
            Triple("/images/generations", "/images/edits", "/chat/completions"),
            defaultPathsFor(AiImageProtocol.OPENAI_IMAGES),
        )
        assertEquals(
            Triple(
                "/models/{model}:generateContent",
                "/models/{model}:generateContent",
                "/models/{model}:generateContent",
            ),
            defaultPathsFor(AiImageProtocol.GEMINI_NATIVE),
        )
        assertEquals(
            "/v1/generation/{model}/image-to-image",
            defaultPathsFor(AiImageProtocol.STABILITY).second,
        )
    }

    @Test
    fun `model capabilities separate image generation from chat vision`() {
        assertTrue(inferModelCapabilities("gpt-image-1").imageOutput)
        assertTrue(inferModelCapabilities("gpt-image-1").imageInput)
        assertTrue(inferModelCapabilities("gpt-image-1").labels.contains("生图"))

        val vision = inferModelCapabilities("gpt-4o")
        assertFalse(vision.imageOutput)
        assertTrue(vision.imageInput)
        assertTrue(vision.chat)
        assertTrue(vision.labels.contains("对话"))

        val flux = inferModelCapabilities("flux-1.1-pro")
        assertTrue(flux.imageOutput)
        assertFalse(flux.imageInput)
        assertFalse(flux.chat)
    }

    @Test
    fun `openai multipart field switches for multiple reference images`() {
        assertEquals("image", AiClient.openAiImageFieldName(1))
        assertEquals("image[]", AiClient.openAiImageFieldName(2))
        assertEquals("image[]", AiClient.openAiImageFieldName(4))
    }

    @Test
    fun `stability dimensions preserve output orientation`() {
        assertEquals(1024 to 576, AiClient.dimensionsForSize("16:9"))
        assertEquals(1024 to 768, AiClient.dimensionsForSize("4:3"))
        assertEquals(576 to 1024, AiClient.dimensionsForSize("9:16"))
        assertEquals(1024 to 1024, AiClient.dimensionsForSize("1:1"))
    }

    @Test
    fun `encoded output resolution maps to predictable dimensions`() {
        assertEquals("16:9@2k", encodeAiSize("16:9", AiOutputResolution.HIGH))
        assertEquals("1:1@4k", encodeAiSize(" 1:1 ", AiOutputResolution.ULTRA))
        assertEquals(2048 to 1152, AiClient.dimensionsForSize("16:9@2k"))
        assertEquals(4096 to 4096, AiClient.dimensionsForSize("1:1@4k"))
        assertEquals(4096 to 2731, AiClient.dimensionsForSize("3:2@4k"))
        assertEquals(2731 to 4096, AiClient.dimensionsForSize("2:3@4k"))
        assertEquals(2304 to 4096, AiClient.dimensionsForSize("9:16@4k"))
    }

    @Test
    fun `provider model view only exposes models bound to one key`() {
        val provider = AiProvider(
            name = "Relay",
            models = listOf(
                AiModel(id = "gpt-image-1", keyIds = setOf("key-a", "key-b")),
                AiModel(id = "flux-dev", keyIds = setOf("key-b")),
            ),
        )
        assertEquals(listOf("gpt-image-1"), provider.modelsFor("key-a").map { it.id })
        assertEquals(setOf("gpt-image-1", "flux-dev"), provider.modelsFor("key-b").map { it.id }.toSet())
    }

    @Test fun relayRatiosMatchSelectors() {
        for (ratio in listOf("1:1", "4:3", "3:4", "2:3", "3:2", "9:16", "16:9")) {
            for (res in AiOutputResolution.entries) {
                val size = encodeAiSize(ratio, res)
                assertEquals(ratio, AiClient.aspectRatioForSize(size))
                val (width, height) = AiClient.dimensionsForSize(size)
                val (w, h) = ratio.split(":").map(String::toInt)
                assertTrue(kotlin.math.abs(width * h - height * w) <= 8)
            }
        }
    }
}
