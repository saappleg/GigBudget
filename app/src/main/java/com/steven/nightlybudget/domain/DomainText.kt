package com.steven.nightlybudget.domain

import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The language used by display text the pure domain objects build themselves, such as dates,
 * verdicts and notification lines. The Application sets it from the app's current locale, so the
 * same text reaches the screen, notifications and the widget in the driver's language.
 *
 * The default is US English so plain unit tests keep the exact English strings the engine has
 * always produced.
 */
object DomainText {
    @Volatile
    private var current: Locale = Locale.US

    val locale: Locale get() = current

    val isSpanish: Boolean get() = current.language == "es"

    private val formatters = ConcurrentHashMap<String, DateTimeFormatter>()

    fun setLocale(locale: Locale) {
        current = locale
    }

    /** English for the default locale, Spanish for any Spanish locale. */
    fun t(english: String, spanish: String): String = if (isSpanish) spanish else english

    /** A date formatter for the current language, cached per language and pattern. */
    fun formatter(pattern: String): DateTimeFormatter {
        val key = "${current.toLanguageTag()}|$pattern"
        return formatters.getOrPut(key) { DateTimeFormatter.ofPattern(pattern, current) }
    }
}
