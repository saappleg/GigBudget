package com.steven.nightlybudget.reminders

import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Tonight
import com.steven.nightlybudget.domain.TonightNumber
import java.time.LocalDate

/** The three lines the ongoing notification shows, word for word. */
data class ShadeLines(val title: String, val body: String, val subtext: String)

/**
 * The words in the ongoing notification.
 *
 * They are not decided here any more: [Tonight] works the number out once and every surface quotes
 * it, so the shade, the widget, the hero and the pace card cannot drift apart again. This object
 * only picks the three lines out of that answer.
 */
object ShadeText {
    fun of(state: AppState, today: LocalDate, onBreak: Boolean = false): ShadeLines =
        of(Tonight.of(state, today, onBreak))

    /** The same three lines from a number that has already been worked out, so a caller that also
     * needs the bar and the chip figure does not ask the engine twice. */
    fun of(number: TonightNumber): ShadeLines = ShadeLines(
        title = number.title,
        body = number.detail,
        subtext = number.split,
    )
}
