package com.steven.nightlybudget.ui

import android.content.ClipData
import androidx.compose.ui.platform.ClipEntry

/** The clipboard takes a ClipEntry now; this is the plain-text one every copy button posts. */
internal fun textEntry(label: String, text: String): ClipEntry =
    ClipEntry(ClipData.newPlainText(label, text))
