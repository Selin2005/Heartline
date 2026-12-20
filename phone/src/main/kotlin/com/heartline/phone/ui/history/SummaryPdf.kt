// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.heartline.phone.R
import com.heartline.phone.ui.components.label
import com.heartline.phone.ui.share.ShareFormat
import com.heartline.phone.ui.share.ShareRequest
import java.io.File

/** The same immutable text that the user previews, with identity fields opt-in per export. */
fun summaryRequest(context: Context, kind: String, title: String, summary: String, trend: com.heartline.phone.ui.share.ExportTrend? = null) = ShareRequest(
    kind = kind,
    readingText = summary.removeSuffix(context.getString(R.string.not_a_diagnosis)).trim(),
    title = title,
    subtitle = trend?.title?.let { "${summary.lineSequence().first()} · $it" } ?: summary.lineSequence().take(2).joinToString(" · "),
    trend = trend,
    formats = listOf(summaryPdf(context, title, summary, trend)),
    text = { prompt, person -> listOfNotNull(prompt.takeIf { it.isNotBlank() }, title, person, summary).joinToString("\n") },
)

fun summaryPdf(context: Context, title: String, summary: String, trend: com.heartline.phone.ui.share.ExportTrend? = null): ShareFormat =
    ShareFormat("pdf", "application/pdf", R.string.share_format_pdf) { filename, name, profile ->
        val age = profile?.age()?.let { context.resources.getQuantityString(R.plurals.profile_age, it, it) }
        val subject = listOfNotNull(name, age).joinToString(" · ")
        val file = File(File(context.cacheDir, "reports").apply { mkdirs() }, filename)
        val document = PdfDocument()
        try {
            drawSummary(document, title, listOf(subject, summary).filter { it.isNotBlank() }.joinToString("\n\n"))
            trend?.appendTo(document)
            file.outputStream().use { document.writeTo(it) }
        } catch (failure: Exception) {
            file.delete()
            throw failure
        } finally { document.close() }
        file
    }

/** A4 portrait. Wrap at measured width and paginate before drawing each line, including long notes. */
internal fun drawSummary(document: PdfDocument, title: String, body: String) {
    var page: PdfDocument.Page? = null
    try {
        paintSummary(title, body, document.pages.size) { number ->
            page?.let(document::finishPage)
            page = null
            document.startPage(PdfDocument.PageInfo.Builder(595, 842, number).create()).also { page = it }.canvas
        }
    } finally {
        page?.let(document::finishPage)
    }
}

internal fun paintSummary(title: String, body: String, start: Int, next: (Int) -> android.graphics.Canvas) {
    val ink = Color.rgb(27, 38, 57)
    val blue = Color.rgb(27, 77, 161)
    val gray = Color.rgb(65, 81, 103)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val margin = 40f
    val width = 595
    val height = 842
    var number = start

    fun startPage(): android.graphics.Canvas {
        val page = next(++number)
        with(page) {
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.color = blue
            paint.textSize = 11f
            drawText("Heartline", margin, 42f, paint)
            paint.color = ink
            paint.textSize = 18f
            drawText(title, margin, 71f, paint)
            paint.color = Color.rgb(211, 221, 238)
            drawLine(margin, 88f, width - margin, 88f, paint)
            drawLine(margin, height - 57f, width - margin, height - 57f, paint)
            paint.typeface = Typeface.DEFAULT
            paint.color = gray
            paint.textSize = 9f
            drawText("Heartline   ·   $number", margin, height - 35f, paint)
        }
        return page
    }

    var page = startPage()
    var y = 112f
    var heading = false
    for (paragraph in body.lineSequence()) {
        if (paragraph.isBlank()) {
            y += 9f
            heading = true
            continue
        }
        var rest = paragraph
        while (rest.isNotEmpty()) {
            if (y + (if (heading) 20f else 0f) > height - 76f) {
                page = startPage()
                y = 112f
            }
            paint.textSize = if (heading) 12f else 10.5f
            paint.typeface = if (heading) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.color = if (heading) blue else ink
            var end = paint.breakText(rest, true, width - 2 * margin, null).coerceAtLeast(1)
            if (end < rest.length) {
                val space = rest.lastIndexOf(' ', end)
                if (space > 0) end = space
            }
            page.drawText(rest.substring(0, end), margin, y, paint)
            rest = rest.substring(end).trimStart()
            y += 17f
        }
        heading = false
    }
}

/** Keep the record's measured values separate from the app's quality and safety notes. */
@androidx.compose.runtime.Composable
internal fun readingRequest(
    context: Context,
    metric: com.heartline.shared.model.Metric,
    summary: com.heartline.shared.model.RecordSummary,
    at: String?,
    fahrenheit: Boolean,
    details: List<String> = summary.details(context.resources, fahrenheit),
): ShareRequest {
    val res = context.resources
    val badge = summary.badge(res)
    val measurements = listOfNotNull(at, summary.displayValue(res, fahrenheit))
    val reason = guidanceFor(summary)
    val assessment = listOfNotNull(reason?.let { res.getString(it.titleFor(summary)) }, badge).distinct()
    val key = when (summary) {
        is com.heartline.shared.model.RecordSummary.BloodPressure -> setOf(res.getString(R.string.bp_safety_high), res.getString(R.string.bp_safety_low))
        is com.heartline.shared.model.RecordSummary.Stress -> setOf(details.firstOrNull())
        else -> emptySet()
    }
    val extra = details.filter { it in key }
    val facts = details.filterNot { it in key || it in assessment }
    val full = (measurements + listOfNotNull(badge) + details + res.getString(R.string.not_a_diagnosis)).distinct()
    return summaryRequest(context, metric.name, res.getString(metric.label), full.joinToString("\n")).copy(
        readingText = if (metric == com.heartline.shared.model.Metric.ECG) null else (measurements + facts).joinToString("\n"),
        assessment = (assessment + extra).distinct().joinToString("\n").ifBlank { null },
    )
}
