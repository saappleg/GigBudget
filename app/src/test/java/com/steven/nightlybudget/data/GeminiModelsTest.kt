package com.steven.nightlybudget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Hydrogen is the model the coach should use, but on some accounts it is listed and never answers,
 * and when a model is queued the reply can take half a minute. These tests hold the routing, the
 * streaming reader, and the request shape.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeminiModelsTest {

    @Test
    fun hydrogenIsAskedFirst() {
        assertEquals("gemini-4-hydrogen", GeminiModels.CHAIN.first())
    }

    @Test
    fun theChainEndsWithAModelThatAnsweredInTesting() {
        assertEquals(listOf("gemini-4-hydrogen", "gemini-3.8-flash", "gemini-3.5-flash"), GeminiModels.CHAIN)
    }

    @Test
    fun overloadedAndMissingModelsMoveToTheNextOne() {
        assertTrue(GeminiModels.shouldTryNext(503))
        assertTrue(GeminiModels.shouldTryNext(404))
        assertTrue(GeminiModels.shouldTryNext(429))
    }

    @Test
    fun aBadKeyOrBadRequestDoesNotBurnThroughTheChain() {
        assertFalse(GeminiModels.shouldTryNext(400))
        assertFalse(GeminiModels.shouldTryNext(403))
    }

    @Test
    fun theAnswerNamesTheModelThatReplied() {
        assertEquals("Gemini 4 Hydrogen", GeminiModels.displayName("gemini-4-hydrogen"))
        assertEquals("Gemini 3.5 Flash", GeminiModels.displayName("gemini-3.5-flash"))
    }

    @Test
    fun theRequestAsksForLowThinkingAndSendsNoTemperature() {
        val config = requestBody("What should I do tonight?").getJSONObject("generationConfig")
        assertEquals("LOW", config.getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertFalse("Gemini 3 and later reject temperature", config.has("temperature"))
        assertEquals(2048, config.getInt("maxOutputTokens"))
    }

    @Test
    fun streamedChunksAreJoinedAndPassedToTheCardAsTheyArrive() {
        val sse = listOf(
            """data: {"candidates":[{"content":{"parts":[{"text":"Drive "}]}}]}""",
            """data: {"candidates":[{"content":{"parts":[{"text":"the busy "}]}}]}""",
            """data: {"candidates":[{"content":{"parts":[{"text":"hours."}]}}]}""",
            "data: [DONE]",
        ).joinToString("\n")

        val shown = StringBuilder()
        val text = readReply(sse.reader().buffered()) { delta -> shown.append(delta) }

        assertEquals("Drive the busy hours.", text)
        assertEquals("the card saw every delta", text, shown.toString())
    }

    @Test
    fun aPlainJsonBodyIsStillReadWhenTheEndpointSkipsSse() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}"""
        assertEquals("OK", readReply(body.reader().buffered()) {})
    }
}
