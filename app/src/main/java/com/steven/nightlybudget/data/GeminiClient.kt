package com.steven.nightlybudget.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * The model chain, newest first.
 *
 * Gemini 4 Hydrogen is the model the coach should use. On some accounts it is listed but never
 * answers — the request sits with no bytes until the socket gives up — while 3.x Flash answers,
 * sometimes only after Google has queued it for half a minute. So Hydrogen gets a short probe, and
 * the reply is streamed: a slow model renders text instead of timing out.
 */
object GeminiModels {
    const val PRIMARY = "gemini-4-hydrogen"
    const val STABLE = "gemini-3.8-flash"
    const val RELIABLE = "gemini-3.5-flash"

    val CHAIN: List<String> = listOf(PRIMARY, STABLE, RELIABLE)

    fun displayName(model: String): String = when (model) {
        PRIMARY -> "Gemini 4 Hydrogen"
        STABLE -> "Gemini 3.8 Flash"
        RELIABLE -> "Gemini 3.5 Flash"
        else -> model
    }

    /** A status worth trying the next model for: missing, overloaded or out of quota. */
    fun shouldTryNext(code: Int): Boolean =
        code == 404 || code == 429 || code >= 500
}

/** A reply and the model that produced it, so the card can say where the advice came from. */
data class GeminiAnswer(val text: String, val model: String)

/**
 * The Google Generative Language API, called straight from the phone with the driver's own key.
 * No SDK: one HTTPS request, so the app keeps its single dependency-free network path and the key
 * never passes through a server of ours — there isn't one.
 */
object GeminiClient {
    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val CONNECT_TIMEOUT_MS = 20_000
    /** Hydrogen is meant to be the fast model, so it gets a short leash before the fallback. */
    private const val PRIMARY_TIMEOUT_MS = 6_000
    /**
     * A queued free-tier request has been measured at ~35s before the first byte. The timeout is a
     * read timeout, not a total one, so a stream that keeps producing text is never cut short.
     */
    private const val READ_TIMEOUT_MS = 90_000

    /** A non-2xx answer, carrying the status so a retired model can be told from a bad key. */
    private class ApiFailure(val code: Int, message: String) : IllegalStateException(message)

    /**
     * Asks each model in turn. [onText] receives the reply as it streams, so the card can fill in
     * while a queued model is still thinking.
     */
    suspend fun ask(
        key: String,
        prompt: String,
        onText: (String) -> Unit = {},
    ): Result<GeminiAnswer> = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        for ((index, model) in GeminiModels.CHAIN.withIndex()) {
            val timeout = if (index == 0) PRIMARY_TIMEOUT_MS else READ_TIMEOUT_MS
            val result = request(key, prompt, model, timeout, onText)
            result.getOrNull()?.let { return@withContext Result.success(GeminiAnswer(it, model)) }

            val failure = result.exceptionOrNull() ?: continue
            lastError = failure
            val tryNext = when (failure) {
                is SocketTimeoutException -> true
                is ApiFailure -> GeminiModels.shouldTryNext(failure.code)
                else -> false
            }
            if (!tryNext) return@withContext Result.failure(failure)
        }
        Result.failure(
            when (val error = lastError) {
                is SocketTimeoutException -> IllegalStateException(
                    "Google is queuing requests right now and none of the models answered. " +
                        "Try again in a minute.",
                )
                null -> IllegalStateException("Gemini did not answer")
                else -> error
            },
        )
    }

    private fun request(
        key: String,
        prompt: String,
        model: String,
        readTimeoutMs: Int,
        onText: (String) -> Unit,
    ): Result<String> = runCatching {
        val url = "$ENDPOINT/$model:streamGenerateContent?alt=sse"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = readTimeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", key)
        }
        try {
            connection.outputStream.use { it.write(requestBody(prompt).toString().toByteArray()) }

            val code = connection.responseCode
            if (code !in 200..299) {
                val text = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw ApiFailure(code, GeminiReply.errorMessage(text) ?: "HTTP $code")
            }
            val reply = connection.inputStream.bufferedReader().use { readReply(it, onText) }
            reply.takeIf { it.isNotBlank() } ?: throw IllegalStateException("Gemini sent an empty reply")
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * Reads either the SSE stream the API sends for `alt=sse`, or a plain JSON body if the endpoint
 * ignored the parameter. Kept separate from the socket so it can be tested with fixed input.
 */
internal fun readReply(reader: BufferedReader, onText: (String) -> Unit): String {
    val streamed = StringBuilder()
    val raw = StringBuilder()
    var sse = false
    reader.forEachLine { line ->
        if (line.startsWith("data:")) {
            sse = true
            val payload = line.removePrefix("data:").trim()
            if (payload.isNotEmpty() && payload != "[DONE]") {
                GeminiReply.parseDelta(payload)?.takeIf { it.isNotEmpty() }?.let { delta ->
                    streamed.append(delta)
                    onText(delta)
                }
            }
        } else if (!sse) {
            raw.append(line).append('\n')
        }
    }
    if (!sse) return GeminiReply.parse(raw.toString()).orEmpty()
    return streamed.toString().trim()
}

/**
 * The JSON the API receives, kept out of the socket call so a test can check the request shape
 * without a network. Gemini 4 defaults to high thinking; low is what keeps this reply quick.
 */
internal fun requestBody(prompt: String): JSONObject = JSONObject().apply {
    put(
        "contents",
        JSONArray().put(
            JSONObject().put(
                "parts",
                JSONArray().put(JSONObject().put("text", prompt)),
            ),
        ),
    )
    put(
        "generationConfig",
        JSONObject()
            // Thinking tokens count against this budget. Measured: a short prompt spent 492 of
            // 512 on thoughts and truncated the advice mid-sentence, so the cap leaves real room.
            .put("maxOutputTokens", 2048)
            // Gemini 3 and later dropped temperature/top_p/top_k; thinking depth is the dial now.
            .put("thinkingConfig", JSONObject().put("thinkingLevel", "LOW")),
    )
}

/** Reads the reply out of the API's JSON, kept separate so it can be tested without a network. */
object GeminiReply {

    fun parse(body: String): String? = runCatching {
        val candidates = JSONObject(body).optJSONArray("candidates") ?: return@runCatching null
        val content = candidates.optJSONObject(0)?.optJSONObject("content") ?: return@runCatching null
        val parts = content.optJSONArray("parts") ?: return@runCatching null
        (0 until parts.length())
            .mapNotNull { index ->
                parts.optJSONObject(index)?.optString("text")?.takeIf { it.isNotBlank() }
            }
            .joinToString(" ")
            .trim()
            .takeIf { it.isNotBlank() }
    }.getOrNull()

    /** One streamed chunk: its text fragments are already word-sized, so they are joined as-is. */
    fun parseDelta(body: String): String? = runCatching {
        val candidates = JSONObject(body).optJSONArray("candidates") ?: return@runCatching null
        val content = candidates.optJSONObject(0)?.optJSONObject("content") ?: return@runCatching null
        val parts = content.optJSONArray("parts") ?: return@runCatching null
        buildString {
            for (index in 0 until parts.length()) {
                append(parts.optJSONObject(index)?.optString("text").orEmpty())
            }
        }
    }.getOrNull()

    fun errorMessage(body: String): String? = runCatching {
        JSONObject(body).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
    }.getOrNull()
}
