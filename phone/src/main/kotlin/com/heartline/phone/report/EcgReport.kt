// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.report

import com.heartline.phone.ui.history.drawSummary
import com.heartline.phone.ui.history.pages
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.heartline.phone.R
import com.heartline.shared.design.Palette
import com.heartline.shared.report.EcgStripLayout
import com.heartline.shared.report.EcgStripLayout.mm
import java.io.File

/** Everything printed on the ECG report, already localised. */
data class EcgReportData(
    val title: String,
    val result: String,
    val resultColor: Int,
    val recordedAt: String,
    val details: List<Pair<String, String>>,
    val explanation: String,
    val disclaimer: String,
    val footer: String,
    val samples: FloatArray,
    val sampleRateHz: Int,
    /** Recording details (usable/noise/HR range…) printed below the strips. */
    val recordingDetails: List<Pair<String, String>> = emptyList(),
    val noisySeconds: List<Int> = emptyList(),
    val waveNote: String? = null,
)

/** Draws the report page on any Canvas (PDF page, or a bitmap for screenshots). */
class EcgReportPainter(private val regular: Typeface = Typeface.DEFAULT, private val bold: Typeface = Typeface.DEFAULT_BOLD) {
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(17, 17, 20) }
    private val grid = Paint().apply { style = Paint.Style.STROKE }
    private val trace = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(17, 17, 20)
        strokeWidth = 0.7f
        strokeJoin = Paint.Join.ROUND
    }

    private val footerMargin = mm(7.0).toFloat()

    fun fits(data: EcgReportData) = requiredHeight(data) <= EcgStripLayout.PAGE_HEIGHT_PT

    fun requiredHeight(data: EcgReportData): Int {
        val strips = if (data.sampleRateHz > 0) EcgStripLayout.strips(data.samples.size, data.sampleRateHz) else emptyList()
        val left = mm(EcgStripLayout.MARGIN_MM).toFloat()
        val canvas = Canvas()
        var y = (strips.lastOrNull()?.let { it.top + it.height } ?: mm(60.0)).toFloat() + mm(5.0).toFloat()
        if (data.recordingDetails.isNotEmpty()) y = drawDetails(canvas, data.recordingDetails, left, y) + mm(2.5).toFloat()
        text.typeface = regular
        text.textSize = 9f
        val bottom = drawLines(canvas, data.explanation, left, y, EcgStripLayout.PAGE_WIDTH_PT - 2 * left)
        return kotlin.math.ceil(bottom + footerMargin + 28f).toInt()
    }

    fun draw(canvas: Canvas, data: EcgReportData, height: Int = EcgStripLayout.PAGE_HEIGHT_PT) {
        canvas.drawColor(Color.WHITE)
        val left = mm(EcgStripLayout.MARGIN_MM).toFloat()
        var y = mm(EcgStripLayout.MARGIN_MM).toFloat() + 14f

        text.typeface = bold
        text.textSize = 16f
        canvas.drawText(data.title, left, y, text)
        text.typeface = regular
        text.textSize = 9f
        text.color = Color.rgb(110, 110, 118)
        drawLines(canvas, data.recordedAt, left, y + 14f, EcgStripLayout.PAGE_WIDTH_PT - left * 2)

        // Result with a coloured dot.
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = data.resultColor }
        y += 40f
        canvas.drawCircle(left + 4f, y - 4f, 4f, dot)
        text.typeface = bold
        text.textSize = 13f
        text.color = Color.rgb(17, 17, 20)
        canvas.drawText(data.result, left + 14f, y, text)

        val step = (EcgStripLayout.PAGE_WIDTH_PT - 2 * left) / 4f
        var x = left
        data.details.forEachIndexed { index, (label, value) ->
            text.typeface = regular
            text.textSize = 8f
            text.color = Color.rgb(110, 110, 118)
            canvas.drawText(label, x, y + 26f, text)
            text.typeface = bold
            text.textSize = if (index == 2) 9f else 11f
            text.color = Color.rgb(17, 17, 20)
            val width = if (index == data.details.lastIndex) EcgStripLayout.PAGE_WIDTH_PT - left - x else step - 6f
            drawLines(canvas, value, x, y + 40f, width)
            x += step
        }

        data.waveNote?.let { note ->
            text.textSize = 9f
            text.typeface = bold
            text.color = Color.rgb(125, 64, 0)
            canvas.drawText(note, left, y + 12f, text)
        }
        val strips = if (data.sampleRateHz > 0) EcgStripLayout.strips(data.samples.size, data.sampleRateHz) else emptyList()
        strips.forEach { strip -> drawStrip(canvas, strip, data) }

        val bottom = height - footerMargin
        text.typeface = regular
        text.textSize = 9f
        text.color = Color.rgb(17, 17, 20)
        var belowStrips = (strips.lastOrNull()?.let { it.top + it.height } ?: mm(60.0)).toFloat() + mm(5.0).toFloat()
        if (data.recordingDetails.isNotEmpty()) belowStrips = drawDetails(canvas, data.recordingDetails, left, belowStrips) + mm(2.5).toFloat()
        text.typeface = regular
        text.textSize = 9f
        text.color = Color.rgb(17, 17, 20)
        drawLines(canvas, data.explanation, left, belowStrips, EcgStripLayout.PAGE_WIDTH_PT - 2 * left)
        text.textSize = 8f
        text.color = Color.rgb(110, 110, 118)
        drawWrapped(canvas, data.disclaimer, left, bottom - 14f, EcgStripLayout.PAGE_WIDTH_PT - 2 * left)
        text.textSize = 7f
        canvas.drawText(data.footer, left, bottom, text)
    }

    /** Recording details in two label/value columns; returns the y below them. */
    private fun drawDetails(canvas: Canvas, rows: List<Pair<String, String>>, left: Float, top: Float): Float {
        val columns = 2
        val colWidth = (EcgStripLayout.PAGE_WIDTH_PT - 2 * left) / columns
        val perColumn = (rows.size + columns - 1) / columns
        return rows.chunked(perColumn).mapIndexed { column, details ->
            var y = top
            val x = left + column * colWidth
            details.forEach { (label, value) ->
                text.typeface = regular
                text.textSize = 7.5f
                text.color = Color.rgb(80, 80, 88)
                val labelBottom = drawLines(canvas, label, x, y, colWidth * 0.34f)
                text.typeface = bold
                text.color = Color.rgb(17, 17, 20)
                val valueBottom = drawLines(canvas, value, x + colWidth * 0.36f, y, colWidth * 0.61f)
                y = maxOf(labelBottom, valueBottom) + 1f
            }
            y
        }.max()
    }

    private fun drawLines(canvas: Canvas, value: String, x: Float, y: Float, width: Float): Float {
        var baseline = y
        var rest = value
        while (rest.isNotEmpty()) {
            var end = text.breakText(rest, true, width, null).coerceIn(1, rest.length)
            if (end < rest.length) rest.lastIndexOf(' ', end).takeIf { it > 0 }?.let { end = it }
            canvas.drawText(rest.take(end), x, baseline, text)
            rest = rest.drop(end).trimStart()
            baseline += text.textSize + 2f
        }
        return baseline
    }

    private fun drawStrip(canvas: Canvas, strip: EcgStripLayout.Strip, data: EcgReportData) {
        val mm1 = mm(1.0).toFloat()
        val l = strip.left.toFloat()
        val t = strip.top.toFloat()
        val w = strip.width.toFloat()
        val h = strip.height.toFloat()
        // Seconds treated as noise by the analysis are shaded.
        val shade = Paint().apply { color = Color.argb(34, 255, 149, 0) }
        val xsShade = EcgStripLayout.xScale(data.sampleRateHz).toFloat()
        data.noisySeconds.forEach { s ->
            val from = s * data.sampleRateHz
            val to = from + data.sampleRateHz
            if (to <= strip.fromSample || from >= strip.toSample) return@forEach
            val x0 = l + (maxOf(from, strip.fromSample) - strip.fromSample) * xsShade
            val x1 = l + (minOf(to, strip.toSample) - strip.fromSample) * xsShade
            canvas.drawRect(x0, t, x1, t + h, shade)
        }
        val cols = (w / mm1).toInt()
        val rows = (h / mm1).toInt()
        for (i in 0..cols) {
            grid.color = (if (i % 5 == 0) Palette.Light.ECG_GRID_MAJOR else Palette.Light.ECG_GRID_MINOR).toInt()
            grid.strokeWidth = if (i % 5 == 0) 0.5f else 0.25f
            canvas.drawLine(l + i * mm1, t, l + i * mm1, t + rows * mm1, grid)
        }
        for (j in 0..rows) {
            grid.color = (if (j % 5 == 0) Palette.Light.ECG_GRID_MAJOR else Palette.Light.ECG_GRID_MINOR).toInt()
            grid.strokeWidth = if (j % 5 == 0) 0.5f else 0.25f
            canvas.drawLine(l, t + j * mm1, l + cols * mm1, t + j * mm1, grid)
        }
        // Clip so an unusually large deflection can't run into the neighbouring strip.
        canvas.save()
        canvas.clipRect(l, t, l + w, t + h)
        val baseline = t + h * 0.62f
        val xs = EcgStripLayout.xScale(data.sampleRateHz).toFloat()
        val ys = EcgStripLayout.yScale.toFloat()
        val path = Path()
        for (i in strip.fromSample until strip.toSample) {
            val px = l + (i - strip.fromSample) * xs
            val py = baseline - data.samples[i] * ys
            if (i == strip.fromSample) path.moveTo(px, py) else path.lineTo(px, py)
        }
        canvas.drawPath(path, trace)
        canvas.restore()
        text.typeface = regular
        text.textSize = 7f
        text.color = Color.rgb(110, 110, 118)
        canvas.drawText("${strip.index * EcgStripLayout.SECONDS_PER_STRIP} s", l, t - 2f, text)
    }

    private fun drawWrapped(canvas: Canvas, value: String, x: Float, y: Float, width: Float) {
        val words = value.split(' ')
        val lines = mutableListOf<String>()
        var line = ""
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (text.measureText(candidate) > width && line.isNotEmpty()) {
                lines += line
                line = word
            } else {
                line = candidate
            }
        }
        if (line.isNotEmpty()) lines += line
        lines.forEachIndexed { i, l -> canvas.drawText(l, x, y + i * (text.textSize + 2f) - (lines.size - 1) * (text.textSize + 2f), text) }
    }
}

/** Writes the report to a PDF in the cache and builds a share intent via FileProvider. */
class EcgPdfExporter(private val context: Context) {
    private fun painter() = EcgReportPainter(
        ResourcesCompat.getFont(context, R.font.inter_regular) ?: Typeface.DEFAULT,
        ResourcesCompat.getFont(context, R.font.inter_semibold) ?: Typeface.DEFAULT_BOLD,
    )

    private fun target(fileName: String) = File(File(context.cacheDir, "reports").apply { mkdirs() }, fileName)

    /** The same page as a PNG image, [scale]× the PDF size (3× ≈ 250 dpi, sharp on any phone). */
    fun exportImage(data: EcgReportData, fileName: String, scale: Float = 3f): File {
        val painter = painter()
        val height = maxOf(EcgStripLayout.PAGE_HEIGHT_PT, painter.requiredHeight(data))
        val bitmap = Bitmap.createBitmap((EcgStripLayout.PAGE_WIDTH_PT * scale).toInt(), (height * scale).toInt(), Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            painter.draw(canvas, data, height)
            val file = target(fileName)
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            return file
        } finally {
            bitmap.recycle()
        }
    }

    fun export(data: EcgReportData, fileName: String): File {
        val painter = painter()
        val document = PdfDocument()
        try {
            painter.appendTo(document, data, context)
            val file = target(fileName)
            file.outputStream().use(document::writeTo)
            return file
        } finally {
            document.close()
        }
    }

    fun shareIntent(file: File, subject: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.reports", file)
        return Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

internal fun EcgReportPainter.appendTo(document: PdfDocument, data: EcgReportData, context: Context, appendix: Int? = null) {
    var overflow = false
    val sheets = if (data.samples.isEmpty() || data.sampleRateHz <= 0) sequenceOf(data) else data.pages()
    for (sheet in sheets) {
        val printable = if (fits(sheet)) sheet else {
            overflow = true
            sheet.copy(recordingDetails = emptyList(), explanation = context.getString(com.heartline.datalayer.R.string.ecg_continue))
        }
        val page = document.startPage(PdfDocument.PageInfo.Builder(EcgStripLayout.PAGE_WIDTH_PT, EcgStripLayout.PAGE_HEIGHT_PT, document.pages.size + 1).create())
        try {
            draw(page.canvas, printable)
            if (appendix != null) {
                page.canvas.drawText("ECG   /   " + appendix + "     ·     " + page.info.pageNumber, 458f, 29f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.DKGRAY })
            }
        } finally { document.finishPage(page) }
    }
    if (overflow) drawSummary(document, data.title, buildString {
        appendLine(data.recordedAt)
        appendLine(data.result)
        appendLine(data.explanation)
        appendLine()
        data.recordingDetails.forEach { (key, value) -> appendLine("$key · $value") }
        appendLine(data.disclaimer)
    })
}
