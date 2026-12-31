package com.achooluv.nikonlink.ai

import org.junit.Assert.*
import org.junit.Test

class AiConfigCodecTest {
    private val input = checkNotNull(javaClass.getResourceAsStream("/nikonlink-ai-v1.json"))
        .bufferedReader().use { it.readText() }

    @Test fun sharedWindowsFixtureRoundTrips() {
        val result = AiConfigCodec.parse("\uFEFF$input")
        val (providers, selection) = result
        assertEquals("b", selection?.fixedKeyId)
        val provider = providers.single()
        assertEquals("fake-b", provider.keys.last().secret)
        assertEquals("example", provider.extraHeaders["X-Studio"])
        assertEquals(setOf("b"), provider.models.single().manualKeyIds)
        assertEquals(result, AiConfigCodec.parse(AiConfigCodec.export(providers, selection)))
    }

    @Test fun refuseUnknownProtocolsAndDanglingBindings() {
        for (bad in listOf(input.replace("openai_images", "unknown"),
            input.replace("\"id\": \"b\"", "\"id\": \"c\""), input.replace("nikonlink.ai", "unknown"))) {
            assertThrows(IllegalArgumentException::class.java) { AiConfigCodec.parse(bad) }
        }
    }
}
