package com.steven.nightlybudget.domain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/** The domain builds some display text itself; it must follow the app language too. */
class SpanishDomainTextTest {
    private val spanish = Locale.forLanguageTag("es")

    @Before
    fun useSpanish() {
        DomainText.setLocale(spanish)
    }

    @After
    fun restoreEnglish() {
        DomainText.setLocale(Locale.US)
    }

    private fun plain(text: String): String = text.replace('\u00A0', ' ')

    @Test
    fun datesAndRelativeLabelsFollowSpanish() {
        val day = LocalDate.of(2026, 12, 28)

        assertEquals("lun, dic 28", Dates.short(day))
        assertEquals("dic 28, 2026", Dates.withYear(day))
        assertEquals("Esta noche", Dates.relative(day, day))
        assertEquals("Mañana por la noche", Dates.relative(day.plusDays(1), day))
        assertEquals("4:30 p. m.", plain(Dates.clockLabel(LocalTime.of(16, 30))))
        assertEquals("4 p. m.", plain(Hours.label(16)))
    }

    @Test
    fun labelsAndCountsAreSpanish() {
        assertEquals("Todas", NightRange.ALL.label)
        assertEquals("Esta semana", NightRange.WEEK.label)
        assertEquals("30 noches", NightRange.MONTH.label)
        assertEquals("Ambas", NightPlatform.ANY.label)
        assertEquals("1 noche", Nights.label(NightPlatform.ANY, 1))
        assertEquals("3 noches · Uber", Nights.label(NightPlatform.UBER, 3))
        assertEquals("Mensual", Recurrence.MONTHLY.label)
        assertEquals("Cada 2 semanas", Recurrence.BIWEEKLY.label)
        assertEquals("Llantas", CarCostKind.TYRES.label)
        assertEquals("Menos de 5 mi", TripBand.SHORT.label)
    }

    @Test
    fun proCopyAndBackupStatusAreSpanish() {
        assertEquals("Pro mensual", ProPlan.MONTHLY.title)
        assertEquals("Copia cifrada", ProFeature.ENCRYPTED_SYNC.title)
        val status = BackupHealth.read(
            folderSet = false,
            passphraseSet = false,
            lastWrittenMillis = 0L,
            lastCheckMillis = 0L,
            lastCheckOk = null,
            nowMillis = 0L,
        )
        assertEquals("Sin carpeta de copia de seguridad", status.headline)
    }

    @Test
    fun settingsSearchFindsSpanishTitlesAndKeywords() {
        assertEquals("Datos", SettingsSearch.sections["data"])

        val backup = SettingsSearch.find("respaldo")
        assertTrue(backup.any { it.title == "Copia de seguridad y restauración" })

        val weekly = SettingsSearch.find("carpeta")
        assertTrue(weekly.any { it.title == "Copia semanal sellada" })
    }

    @Test
    fun dateFormattersFollowSpanishForWeekLabelsAndRestorePoints() {
        val day = LocalDate.of(2026, 11, 20)

        assertEquals("nov 20", DomainText.formatter("MMM d").format(day))
        assertTrue(
            plain(DomainText.formatter("MMM d, h:mm a").format(day.atTime(15, 15)))
                .startsWith("nov 20"),
        )

        DomainText.setLocale(Locale.US)
        assertEquals("Nov 20", DomainText.formatter("MMM d").format(day))
    }

    @Test
    fun englishIsUnchangedForTheDefaultLocale() {
        DomainText.setLocale(Locale.US)

        assertEquals("Mon, Dec 28", Dates.short(LocalDate.of(2026, 12, 28)))
        assertEquals("Tonight", Dates.relative(LocalDate.of(2026, 12, 28), LocalDate.of(2026, 12, 28)))
        assertEquals("Monthly", Recurrence.MONTHLY.label)
        assertEquals("Pro monthly", ProPlan.MONTHLY.title)
        assertEquals("Encrypted backup", ProFeature.ENCRYPTED_SYNC.title)
    }
}
