// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.history

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.heartline.phone.R
import com.heartline.phone.ui.components.label
import com.heartline.shared.body.BodyComposition
import com.heartline.shared.model.Metric
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.Temperature
import com.heartline.shared.bp.BpSafety
import com.heartline.shared.profile.StressIndex
import com.heartline.shared.profile.StressLevel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One immutable, already filtered selection drives both passes. Waveforms stream afterwards. */
internal class ReportDocument(
    private val context: Context,
    private val source: ExportSnapshot,
    private val title: String,
    private val name: String?,
    private val age: String?,
) {
    private val res = context.resources
    private val groups = source.rows.groupBy { it.metric }.toMutableMap().apply {
        if (!source.rises?.events.isNullOrEmpty()) putIfAbsent(Metric.HEART_RATE, emptyList())
    }
    private val hourly = source.detail == Detail.HOUR || source.detail == Detail.AUTO && source.period.days == 1
    private val dates = source.period.label() + "  ·  " + source.period.zone.id
    private val ink = Color.rgb(24, 29, 34)
    private val muted = Color.rgb(83, 93, 102)
    private val wash = Color.rgb(245, 247, 248)
    private val line = Color.rgb(222, 227, 230)
    private val warning = Color.rgb(154, 57, 34)
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val accents = mapOf(
        Metric.ECG to 0xffc63557.toInt(), Metric.HEART_RATE to 0xffb93461.toInt(),
        Metric.BLOOD_PRESSURE to 0xff7652b8.toInt(), Metric.SPO2 to 0xff007c8a.toInt(),
        Metric.SKIN_TEMPERATURE to 0xffb95619.toInt(), Metric.STRESS to 0xff926313.toInt(),
        Metric.BODY_COMPOSITION to 0xff107957.toInt(),
    )
    private var page = 0
    private var y = 0f
    private var total = 0
    private var canvas: Canvas? = null
    private var start: ((Int) -> Canvas)? = null
    private var section = ""
    private var accent = ink

    private fun box(x: Float, top: Float, width: Float, height: Float, color: Int, radius: Float = 0f) {
        brush.color = color
        brush.style = Paint.Style.FILL
        canvas?.drawRoundRect(x, top, x + width, top + height, radius, radius, brush)
    }

    private fun label(value: String, x: Float, baseline: Float, size: Float, color: Int = ink, bold: Boolean = false) {
        text.color = color
        text.textSize = size
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        canvas?.drawText(value, x, baseline, text)
    }

    private fun lines(value: String, width: Int, color: Int = ink, size: Float = 10f): StaticLayout {
        val style = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color }
        return StaticLayout.Builder.obtain(value, 0, value.length, style, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setLineSpacing(2f, 1f).build()
    }

    private fun draw(layout: StaticLayout, x: Float, top: Float) {
        canvas?.let { it.save(); it.translate(x, top); layout.draw(it); it.restore() }
    }

    private fun newPage() {
        page++
        canvas = start?.invoke(page)
        canvas?.drawColor(Color.WHITE)
        box(36f, 32f, 22f, 22f, accents.getValue(Metric.ECG), 7f)
        brush.color = Color.WHITE
        brush.strokeWidth = 1.6f
        canvas?.drawLines(floatArrayOf(39f,43f,43f,43f,43f,43f,46f,38f,46f,38f,49f,48f,49f,48f,51f,43f,51f,43f,55f,43f),brush)
        label("Heartline", 66f, 48f, 15f, ink, true)
        label(if (page == 1) "HEALTH  /  OVERVIEW" else "HEALTH  /  DETAILS", 437f, 47f, 9f, muted, true)
        box(36f, 786f, 523f, 1f, line)
        label("Heartline    /    Wellness report", 36f, 807f, 9f, muted)
        label("Report    " + page + " / " + total, 476f, 807f, 9f, muted)
        y = 72f
        if (page > 1) {
            label(dates,36f,y+4,10f,muted)
            y += 24
        }
    }

    private fun heading(continued: Boolean = false) {
        box(36f,y,4f,17f,accent,2f)
        label(section + if (continued) "   /   continued" else "",48f,y+13,14f,ink,true)
        y += 26
        box(36f,y,523f,23f,wash,5f)
        label("TIME  /  SOURCE",46f,y+15,8.5f,muted,true)
        label("OBSERVATIONS",198f,y+15,8.5f,muted,true)
        y += 24
    }

    private fun row(key: String, content: String, alert: Boolean = false) {
        if (content.isBlank()) return
        val left = lines(key, 139, muted, 9.5f)
        val right = lines(content, 350, if (alert) warning else ink)
        val height = maxOf(left.height, right.height) + 10f
        if (height > 594f) {
            val split = right.getLineStart(30.coerceAtMost(right.lineCount - 1))
            if (split > 0) {
                row(key, content.take(split), alert)
                row(key, content.drop(split), alert)
                return
            }
        }
        if (y + height > 774f) { newPage(); heading(true) }
        draw(left,46f,y+5)
        draw(right,198f,y+5)
        y += height
        box(36f,y-1,523f,.6f,line)
    }

    private fun chart(points: List<Point>, x: Float, top: Float, w: Float, h: Float, color: Int, detailed: Boolean) {
        if (canvas == null) return
        val ordered = points.sortedBy { it.at }
        val good = ordered.filter { it.value != null }
        if (good.size < 2 || good.first().at == good.last().at) return
        val low = good.minOf { it.second?.toDouble() ?: requireNotNull(it.value) }
        val high = good.maxOf { requireNotNull(it.value) }
        val from = ordered.first().at
        val duration = (ordered.last().at-from).toFloat()
        if (detailed) repeat(3) { box(x,top+it*h/2,w,.6f,line) }
        fun series(lower: Boolean) {
            val path = Path()
            var connected = false
            for (p in ordered) {
                val value = if (lower && p.value != null) p.second?.toDouble() else p.value
                if (value == null) { connected = false; continue }
                val px = x+(p.at-from)/duration*w
                val py = top + if (high == low) h/2 else h*((high-value)/(high-low)).toFloat()
                if (connected) path.lineTo(px,py) else path.moveTo(px,py)
                connected = true
            }
            brush.style = Paint.Style.STROKE
            brush.strokeWidth = 1.6f
            brush.color = if (lower) muted else color
            brush.pathEffect = if (lower) DashPathEffect(floatArrayOf(4f,3f),0f) else null
            canvas?.drawPath(path,brush)
            brush.pathEffect = null
        }
        series(false)
        if (good.any { it.second != null }) series(true)
        if (detailed) {
            val axis = java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(source.period.zone)
            label(axis.format(java.time.Instant.ofEpochMilli(from)),x,top+h+15,8.5f,muted)
            label(axis.format(java.time.Instant.ofEpochMilli(ordered.last().at)),x+w-74,top+h+15,8.5f,muted)
        }
    }

    private fun headline(metric: Metric, rows: List<TimelineEntry>, points: List<Point>): String {
        if (metric == Metric.ECG) {
            val count = rows.count { it.record != null }
            return count.toString() + if (count == 1) " recording" else " recordings"
        }
        val valid = points.filter { it.value != null }
        val values = valid.mapNotNull { it.value }
        if (values.isEmpty()) return if (points.isEmpty()) "Events only" else "Check signal"
        val mean = values.average()
        return when (metric) {
            Metric.BLOOD_PRESSURE -> "%.0f/%.0f mmHg".format(mean,valid.mapNotNull { it.second }.average())
            Metric.SKIN_TEMPERATURE -> Temperature.format(mean,source.fahrenheit)
            Metric.SPO2 -> "%.1f%%".format(mean)
            Metric.BODY_COMPOSITION -> "%.1f%% fat".format(mean)
            Metric.STRESS -> "%.1f / 100".format(mean)
            else -> "%.0f bpm".format(mean)
        }
    }

    private fun cover() {
        label(title,36f,96f,25f,ink,true)
        label(dates,36f,118f,11f,muted)
        y = 134f
        val identity = listOfNotNull(name,age).joinToString("    ·    ")
        if (identity.isNotBlank()) {
            val info = lines(identity,490,ink,12f)
            box(36f,y,523f,info.height+22f,wash,9f)
            draw(info,51f,y+10)
            y += info.height+37f
        }
        label("SUMMARY    /    MEAN OF VALID READINGS",36f,y+10,9f,muted,true)
        y += 22
        groups.entries.chunked(2).forEach { pair ->
            if (y + 96 > 774) newPage()
            pair.forEachIndexed { index, (metric, rows) ->
                val x = 36f + index*267
                val points = rows.points()
                val color = accents.getValue(metric)
                box(x,y,256f,88f,wash,12f)
                box(x+14,y+14,8f,8f,color,4f)
                label(context.getString(metric.label),x+29,y+22,11f,color,true)
                label(headline(metric,rows,points),x+14,y+49,17f,ink,true)
                if (source.charts && metric != Metric.ECG) chart(points,x+162,y+29,78f,21f,color,false)
                val count = rows.count { it.record != null }
                val auto = rows.sumOf { it.automatic.size }
                val excluded = points.count { it.value == null }
                label("Manual  " + count + "    ·    Auto  " + auto + if (excluded > 0) "    ·    Excluded  " + excluded else "",x+14,y+72,9.5f,muted)
            }
            y += 99
        }
        val notes = groups.mapNotNull { (metric,rows) ->
            val alerts = rows.count { it.alert != null }
            val flags = rows.mapNotNull { it.record?.summary?.badge(res) }.distinct()
            val ecg = if (metric == Metric.ECG) rows.mapNotNull { (it.record?.summary as? RecordSummary.Ecg)?.result?.let { result -> res.getString(result.label) } }.groupingBy { it }.eachCount().map { it.key + " × " + it.value } else emptyList()
            val facts = flags + ecg + listOfNotNull(if (alerts > 0) "Notifications · " + alerts else null)
            if (facts.isEmpty()) null else res.getString(metric.label) + "   /   " + facts.joinToString("   ·   ")
        }
        if (source.waves && groups[Metric.ECG].orEmpty().any { it.record != null }) {
            label("ECG waveforms follow the report in a separate appendix.",36f,y+10,10f,muted)
            y += 21
        }
        if (notes.isNotEmpty()) {
            if (y+60 > 774) newPage()
            label("KEY OBSERVATIONS",36f,y+16,9f,muted,true)
            y+=26
            notes.forEach {
                val block = lines(it,511)
                if (y+block.height>774) newPage()
                draw(block,36f,y)
                y += block.height+6
            }
        }
        val note = lines(res.getString(R.string.not_a_diagnosis),523,muted,9f)
        if (y+note.height+16>774) newPage()
        draw(note,36f,y+12)
    }

    private fun body(group: List<TimelineEntry>) {
        val latest = group.sortedByDescending { it.at }.firstOrNull {
            val value = it.record?.summary as? RecordSummary.BodyComposition
            value != null && !com.heartline.shared.body.BodyCompositionCheck.unreliable(value)
        } ?: return
        val report = BodyComposition.report(latest.record!!.summary as RecordSummary.BodyComposition,null,null)
        val shares = report.shares ?: return
        if (y+118>774) { newPage(); heading(true) }
        val colors = listOf(0xffcc7d20.toInt(),accent,0xff85819f.toInt())
        val labels = listOf(R.string.body_fat_mass,R.string.body_trend_muscle,R.string.body_remaining)
        var angle = -90f
        shares.forEachIndexed { index, part ->
            brush.style = Paint.Style.STROKE
            brush.strokeWidth = 13f
            brush.color = colors[index]
            canvas?.drawArc(61f,y+19,135f,y+93,angle,(part*360-2).coerceAtLeast(0f),false,brush)
            angle += part*360
            label(res.getString(labels[index]),198f,y+45+index*21,10f,muted)
            label("%.1f kg    ·    %.1f%%".format(part*requireNotNull(report.weightKg),part*100),375f,y+45+index*21,11f,ink,true)
        }
        label("Latest valid reading    /    " + displayInstant(latest.at,source.period.zone),198f,y+21,9f,accent,true)
        y += 114
    }

    private suspend fun section(metric: Metric, rows: List<TimelineEntry>) = with(source) {
        section = res.getString(metric.label)
        accent = accents.getValue(metric)
        val points = rows.points()
        val plot = charts && metric != Metric.ECG && points.filter { it.value != null }.distinctBy { it.at }.size > 1
        val hasBody = metric == Metric.BODY_COMPOSITION
        if (y + 156 + (if (metric == Metric.BLOOD_PRESSURE) 46 else 0) + (if (plot) 99 else 0) + (if (hasBody) 114 else 0) > 774) newPage()
        heading()
        if (hasBody && charts) body(rows)
        if (metric != Metric.ECG && points.isNotEmpty()) row("Selected period",stats(points,metric,fahrenheit))
        if (metric == Metric.BLOOD_PRESSURE) row("Watch estimate","Confirm with a cuff. Solid line: systolic. Dashed line: diastolic. Uncertain readings are excluded from averages.")
        if (plot) {
            if (y+95>774) { newPage(); heading(true) }
            val good = points.filter { it.value != null }
            fun axis(value: Double) = if (metric == Metric.SKIN_TEMPERATURE) Temperature.format(value,fahrenheit) else "%.1f".format(value)
            val lo = good.minOf { it.second?.toDouble() ?: requireNotNull(it.value) }
            val hi = good.maxOf { requireNotNull(it.value) }
            if (hi != lo) {
                label(axis(hi),44f,y+14,8f,muted)
                label(axis(lo),44f,y+68,8f,muted)
            } else label(axis(hi),44f,y+39,8f,muted)
            chart(points,94f,y+10,451f,58f,accent,true)
            y += 95
        }
        val prior = previous.filter { it.metric == metric }.points()
        if (prior.any { it.value != null } && metric != Metric.ECG) row("Previous period",stats(prior,metric,fahrenheit))
        val individual = detail == Detail.EACH || metric == Metric.ECG
        if (!individual) {
            val readings = rows.filter { it.record != null || it.automatic.isNotEmpty() }
            for ((manual, subset) in readings.groupBy { it.record != null }) {
                val origin = res.getString(if (manual) R.string.timeline_manual else R.string.timeline_auto)
                for ((time, bucket) in buckets(subset.points(),hourly)) {
                    currentCoroutineContext().ensureActive()
                    val flags = buildList {
                        if (metric == Metric.BLOOD_PRESSURE) for (safety in listOf(BpSafety.LOW,BpSafety.VERY_HIGH)) {
                            val count = bucket.count { it.safety == safety }
                            if (count > 0) add(res.getString(if (safety == BpSafety.LOW) R.string.result_low else R.string.result_high) + " × " + count)
                        }
                        if (metric == Metric.STRESS) {
                            val count = bucket.mapNotNull { it.value }.count { StressIndex.level(it.toInt()) == StressLevel.HIGH }
                            if (count > 0) add("High stress · " + count + " samples")
                        }
                    }
                    row(time + (if (hourly) "\n" else "   ·   ") + origin, (listOf(stats(bucket,metric,fahrenheit)) + flags).joinToString("\n"),flags.isNotEmpty())
                    if (hasBody) subset.firstOrNull { it.at == bucket.last().at }?.record?.summary?.let { value ->
                        row("Last measurement",value.details(res,fahrenheit).joinToString("   ·   "))
                    }
                }
            }
            rows.flatMap { it.attempts }.groupBy { period.date(it.tsMs) }.forEach { (date,checks) ->
                row(date.toString(),checks.groupingBy { res.getString(it.outcome.historyLabel()) }.eachCount().entries.joinToString { it.key + " × " + it.value })
            }
        }
        for (entry in rows) {
            currentCoroutineContext().ensureActive()
            if (!individual && (entry.record != null || entry.automatic.isNotEmpty() || entry.attempts.isNotEmpty())) continue
            if (entry.automatic.isNotEmpty()) {
                for (value in entry.automatic) {
                    currentCoroutineContext().ensureActive()
                    row(displayInstant(value.at,period.zone),value.describe(res,metric,fahrenheit))
                }
            } else {
                val body = details(context,listOf(entry)).lineSequence().drop(1).filter { it.isNotBlank() }.toList()
                row(body.firstOrNull().orEmpty(),body.drop(1).joinToString("\n"))
            }
        }
        if (metric == Metric.HEART_RATE && rises != null && rises.events.isNotEmpty()) {
            row(res.getString(R.string.postural_report_title), rises.lines(context,period,symptoms).joinToString("\n"))
        }
        y+=20
    }

    suspend fun render(next: (Int) -> Canvas): Int {
        for (measure in listOf(true,false)) {
            start = if (measure) null else next
            page = 0
            newPage()
            cover()
            if (groups.isNotEmpty()) newPage()
            for ((metric, entries) in groups) section(metric,entries)
            total = page
        }
        canvas = null
        start = null
        return total
    }

    suspend fun write(document: PdfDocument) {
        var current: PdfDocument.Page? = null
        try {
            render { number ->
                current?.let(document::finishPage)
                current = null
                document.startPage(PdfDocument.PageInfo.Builder(595,842,number).create()).also { current = it }.canvas
            }
        } finally { current?.let(document::finishPage) }
    }
}
