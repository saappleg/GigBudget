package com.steven.nightlybudget.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.steven.nightlybudget.domain.YearEndTaxSummary
import com.steven.nightlybudget.domain.YearEndTaxSummaryBuilder
import java.io.ByteArrayOutputStream

/** Writes the year-end summary as a simple one-column PDF a preparer can open or print. */
object TaxSummaryPdf {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 48f
    private const val LINE_HEIGHT = 16f

    fun bytes(summary: YearEndTaxSummary): ByteArray {
        val document = PdfDocument()
        val body = Paint().apply {
            color = Color.BLACK
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            isAntiAlias = true
        }
        val heading = Paint(body).apply {
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val lines = YearEndTaxSummaryBuilder.lines(summary)
        var lineIndex = 0
        var pageNumber = 1
        while (lineIndex < lines.size) {
            val page = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create(),
            )
            var y = MARGIN
            while (lineIndex < lines.size && y <= PAGE_HEIGHT - MARGIN) {
                val line = lines[lineIndex]
                page.canvas.drawText(line, MARGIN, y, if (lines[lineIndex].startsWith("Gig Budget")) heading else body)
                lineIndex += 1
                y += LINE_HEIGHT
            }
            document.finishPage(page)
            pageNumber += 1
        }
        return ByteArrayOutputStream().use { output ->
            document.writeTo(output)
            document.close()
            output.toByteArray()
        }
    }
}
