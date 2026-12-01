package com.steven.nightlybudget.data

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Reads the words off an offer screenshot with the recogniser bundled in the app. The image goes
 * straight from the picked file into on-device text recognition: nothing is uploaded, and the
 * picture is not copied into the app's storage.
 */
object ScreenshotTextReader {
    suspend fun read(context: Context, uri: Uri): String? = suspendCancellableCoroutine { cont ->
        val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrNull()
        if (image == null) {
            if (cont.isActive) cont.resume(null)
            return@suspendCancellableCoroutine
        }
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(image)
            .addOnCompleteListener { task ->
                recognizer.close()
                val text = if (task.isSuccessful) task.result.text else null
                if (cont.isActive) cont.resume(text)
            }
    }
}
