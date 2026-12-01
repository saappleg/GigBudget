package com.steven.nightlybudget.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The reply parser is the only part of the Gemini call that can be checked without a key. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeminiReplyTest {

    @Test
    fun readsTheTextOfTheFirstCandidate() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"Drive until 9pm, then stop."}]}}]}"""
        assertEquals("Drive until 9pm, then stop.", GeminiReply.parse(body))
    }

    @Test
    fun joinsSeveralParts() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"One"},{},{"text":"two"}]}}]}"""
        assertEquals("One two", GeminiReply.parse(body))
    }

    @Test
    fun aBlockedPromptIsNotAReply() {
        assertNull(GeminiReply.parse("""{"promptFeedback":{"blockReason":"SAFETY"}}"""))
        assertNull(GeminiReply.parse("not json at all"))
    }

    @Test
    fun readsTheApiErrorMessageSoTheCoachCanSayWhatWentWrong() {
        val body = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key."}}"""
        assertEquals(
            "API key not valid. Please pass a valid API key.",
            GeminiReply.errorMessage(body),
        )
    }
}
