// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.time.Instant
import java.time.ZoneId

/** The same oldest-first series and span that were visible when Share was tapped. */
data class ExportTrend(val title: String, val unit: String, val points: List<Pair<Long, Float>>) {
    init {
        require(points.size >= 2 && points.all { it.second.isFinite() })
        require(points.zipWithNext().all { (first, next) -> first.first <= next.first })
    }

    private val zone = ZoneId.systemDefault()
    private fun date(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    private fun value(v: Float) = "%.1f %s".format(v, unit)
    val description get() = "$title\n${date(points.first().first)} · ${value(points.first().second)} → ${date(points.last().first)} · ${value(points.last().second)}"

    fun draw(canvas: Canvas, color: Int, ink: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 25f; this.color = ink }
        val low = points.minOf { it.second }
        val high = points.maxOf { it.second }
        val start = points.first().first
        val span = (points.last().first - start).coerceAtLeast(1)
        canvas.drawText(title, 0f, 27f, paint)
        canvas.drawText(value(high), 0f, 80f, paint)
        if (high > low) canvas.drawText(value(low), 0f, 266f, paint)
        canvas.drawText(date(start).toString(), 144f, 311f, paint)
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText(date(points.last().first).toString(), 936f, 311f, paint)
        paint.color = color
        paint.strokeWidth = 5f
        var px = 0f
        var py = 0f
        points.forEachIndexed { index, (at, v) ->
            val x = 144f + (at - start).toFloat() / span * 792f
            val y = if (low == high) 164f else 260f - (v - low) / (high - low) * 190f
            if (index > 0) canvas.drawLine(px, py, x, y, paint)
            canvas.drawCircle(x, y, 7f, paint)
            px = x
            py = y
        }
    }

    fun appendTo(document: PdfDocument) {
        val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, document.pages.size + 1).create())
        try {
            page.canvas.translate(44f, 60f)
            page.canvas.scale(0.54f, 0.54f)
            draw(page.canvas, Color.rgb(0, 115, 86), Color.BLACK)
        } finally { document.finishPage(page) }
    }
}

internal fun resultImage(file: File, title: String, body: String, accent: Int, trend: ExportTrend?) {
    fun layout(value: String, size: Float, color: Int, bold: Boolean = false): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        return StaticLayout.Builder.obtain(value, 0, value.length, paint, 936)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(7f, 1f).build()
    }
    val heading = layout(title, 58f, Color.WHITE, true)
    val lines = body.removePrefix("$title\n").trim()
    val content = layout(if (trend == null) lines else lines.replace(trend.description, "").trim(), 33f, Color.rgb(230, 230, 230))
    val height = 245 + heading.height + content.height + if (trend == null) 0 else 370
    require(height <= 8192)
    val bitmap = Bitmap.createBitmap(1080, height, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        canvas.drawRoundRect(28f, 28f, 1052f, height - 28f, 48f, 48f, Paint().apply { color = Color.rgb(16, 16, 16) })
        canvas.translate(72f, 64f)
        layout("Heartline", 32f, accent, true).draw(canvas)
        canvas.translate(0f, 64f)
        heading.draw(canvas)
        canvas.translate(0f, heading.height + 30f)
        content.draw(canvas)
        canvas.translate(0f, content.height + 36f)
        trend?.draw(canvas, accent, Color.WHITE)
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    } catch (failure: Exception) {
        file.delete()
        throw failure
    } finally { bitmap.recycle() }
}
