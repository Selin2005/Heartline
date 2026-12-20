// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.heartline.phone.ui.history.pages
import com.heartline.phone.ui.history.paintSummary
import com.heartline.phone.ui.history.Period
import com.heartline.phone.ui.history.ExportSnapshot
import com.heartline.phone.ui.history.compact
import com.heartline.phone.ui.history.TimelineEntry
import com.heartline.phone.data.RecordEntity
import com.heartline.phone.data.StoredRecord
import com.heartline.shared.model.RecordSummary
import com.heartline.shared.model.RecordKind
import java.time.LocalDate
import java.time.ZoneOffset
import com.heartline.phone.report.EcgReportBuilder
import com.heartline.phone.report.EcgReportPainter
import com.heartline.shared.report.EcgStripLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import com.heartline.phone.ui.history.badge
import com.heartline.phone.ui.history.details

/**
 * Robolectric has no native PdfDocument, so this checks the report content and paints the page
 * onto a real bitmap canvas (the same painter the PDF uses). PDF bytes are checked on device (P10).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportExportTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun editorDraftOnlyChangesExportWhenApplied() {
        val period = com.heartline.phone.ui.history.Period(java.time.LocalDate.of(2026, 9, 24), 7, java.time.ZoneOffset.UTC)
        val snapshot = com.heartline.phone.ui.history.ExportSnapshot(period,
            listOf(TimelineEntry(com.heartline.shared.model.Metric.HEART_RATE, 0L)), false)
        val editor = com.heartline.phone.ui.history.ReportEditor(snapshot, null)
        editor.beginEditing()
        requireNotNull(editor.draft).waves = false
        assertTrue(editor.waves)
        editor.beginEditing()
        val second = requireNotNull(editor.draft)
        assertTrue(second.waves)
        second.symptoms = false
        editor.applyFrom(second)
        assertTrue(!editor.symptoms)
    }

    @Test
    fun pressureSafetyOverridesCategory() {
        val low = com.heartline.shared.model.RecordSummary.BloodPressure(85, 53, 68, 7)
        assertTrue(low.badge(context.resources)!!.contains("Low"))
        assertTrue("Normal" !in low.details(context.resources, false))
    }

    @Test
    fun phoneFindingsRespectSignalQuality() {
        val record = SampleData.fastEcg
        val builder = EcgReportBuilder(context)
        fun text(result: com.heartline.shared.model.EcgResult?, score: Double?) = builder.data(
            record.copy(metrics = requireNotNull(record.metrics).copy(secondOpinion = result, secondOpinionAfProbability = score)),
        ).explanation
        assertTrue("No phone assessment" in text(null, null))
        assertTrue("model score" !in text(com.heartline.shared.model.EcgResult.POOR_RECORDING, 0.0))
        assertTrue("model score" !in text(record.result, Double.NaN))
        assertTrue("same classification" in text(record.result, .1))
        assertTrue("model score" in text(com.heartline.shared.model.EcgResult.SINUS_RHYTHM, .1))
    }

    @Test
    fun structuredReportWithDailyRowsAndAppendix() = kotlinx.coroutines.runBlocking {
        val period = Period(LocalDate.of(2026, 9, 24), 7, ZoneOffset.UTC)
        val ecg = SampleData.ecgRecords[1]
        val entries = buildList {
            fun row(kind: RecordKind, time: Long, summary: RecordSummary) {
                val entity = RecordEntity(kind.name + time, kind, time, 30000, 500, 15000, "", null, receivedAtMs = time)
                add(TimelineEntry(kind.metric, time, StoredRecord(entity, summary)))
            }
            row(RecordKind.ECG, period.from + 7200000, RecordSummary.Ecg(ecg.summaryBpm, ecg.result, 0f, ecg.symptoms, ecg.metrics))
            repeat(7) { i ->
                val time = period.from + 3600000 * (24L * i + 9)
                val bpm = listOf(70, 75, 69, 73, 78, 71, 72)[i]
                row(RecordKind.HEART_RATE, time, RecordSummary.HeartRate(bpm, bpm-4, bpm+6,30))
                row(RecordKind.SPO2, time, RecordSummary.Spo2(96 + i%3,bpm,false))
                row(RecordKind.BLOOD_PRESSURE, time, RecordSummary.BloodPressure(50+bpm,80-i%4,bpm,7))
                row(RecordKind.STRESS,time,RecordSummary.Stress(bpm-40,54.0))
                row(RecordKind.SKIN_TEMPERATURE,time,RecordSummary.SkinTemperature(33f+i%3*.45f,22f))
            }
            row(RecordKind.BODY_COMPOSITION,period.from+8000000,RecordSummary.BodyComposition(
                31.3f,35.144066f,47.789734f,1778,95f,173f,29.779598f,36.993755f,65.2204f,68.65305f,496.0493f,8.6f))
        }
        val snapshot = ExportSnapshot(period,entries,false)
        val lines = entries.last().record!!.summary.details(context.resources,false)
        assertTrue(lines.any { "35.1 kg" in it })
        assertTrue(lines.none { "35.144066" in it })
        val directory = java.io.File("build/reports/health-sample").apply { mkdirs() }
        directory.listFiles { file -> file.name.matches(Regex("page-[0-9]+[.]png")) }?.forEach { it.delete() }
        var image: Bitmap? = null
        var pages = 0
        fun save() {
            image?.let { bitmap ->
                java.io.File(directory, "page-" + pages + ".png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
        }
        fun next(number: Int): Canvas {
            save()
            assertEquals(++pages,number)
            val bitmap = Bitmap.createBitmap(1190,1684,Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            image = bitmap
            return Canvas(bitmap).apply { scale(2f,2f) }
        }
        val report = com.heartline.phone.ui.history.ReportDocument(context,snapshot,"Health overview","Alex   /   Sample data", "36 years")
        val count = report.render(::next)
        assertEquals(pages,count)
        assertTrue(pages in 3..8)
        EcgReportPainter().draw(next(count+1),EcgReportBuilder(context).data(ecg.copy(startedAtMs = entries.first().at)))
        save()
        val longReport = com.heartline.phone.ui.history.ReportDocument(context,snapshot.copy(detail = com.heartline.phone.ui.history.Detail.EACH),
            "Overview", "نام آزمایشی ".repeat(8), null)
        assertTrue(longReport.render { Canvas() } >= 2)
    }

    @Test
    fun reportDataIsLocalisedAndComplete() {
        val data = EcgReportBuilder(context).data(SampleData.ecgRecords[1])
        assertEquals("Heartline ECG report", data.title)
        assertEquals("Signs of AFib", data.result)
        assertTrue(data.details.any { it.second == "94 bpm" })
        assertTrue(data.details.any { it.second.contains("Fatigue") })
        assertTrue(data.footer.contains("500 Hz"))
        assertEquals(15_000, data.samples.size)
    }

    @Test
    fun findingsExplainClassificationWithoutOverridingIt() {
        val record = SampleData.fastEcg
        val builder = EcgReportBuilder(context)
        val data = builder.data(record)
        assertEquals("Inconclusive", data.result)
        assertTrue("P waves" in data.explanation)
        assertTrue("100 bpm" in data.explanation)
        assertTrue(data.recordingDetails.any { it.second == "99/100" })
        val painter = EcgReportPainter()
        assertTrue(!painter.fits(data.copy(explanation = data.explanation.repeat(20))))
        val failed = record.copy(result = com.heartline.shared.model.EcgResult.POOR_RECORDING)
        assertTrue("P waves" !in builder.data(failed).explanation)
        assertTrue(builder.data(failed).recordingDetails.none { "Fast regular" in it.second })
        val missing = builder.data(record.copy(samples = null))
        assertTrue(missing.samples.isEmpty() && missing.waveNote != null)
    }

    @Test
    fun painterDrawsTraceInsideEachStrip() {
        val data = EcgReportBuilder(context).data(SampleData.ecgRecords[0])
        val bitmap = Bitmap.createBitmap(EcgStripLayout.PAGE_WIDTH_PT, EcgStripLayout.PAGE_HEIGHT_PT, Bitmap.Config.ARGB_8888)
        EcgReportPainter().draw(Canvas(bitmap), data)
        EcgStripLayout.strips(data.samples.size, data.sampleRateHz).forEach { strip ->
            val y0 = strip.top.toInt()
            val y1 = (strip.top + strip.height).toInt()
            val left = strip.left.toInt()
            val right = (strip.left + strip.width).toInt()
            fun hasTrace(x: Int) = (y0 until y1).any { y -> Color.red(bitmap.getPixel(x, y)) < 120 }
            // The thin (0.7 pt) antialiased trace must run from the start to the end of the strip.
            assertTrue("strip ${strip.index} start", (left until left + 30).any(::hasTrace))
            assertTrue("strip ${strip.index} end", (right - 30 until right).any(::hasTrace))
            assertTrue("strip ${strip.index}", (left until right step 3).count(::hasTrace) > 60)
        }
    }

    @Test
    fun imageExportIsASharpPngOfThePage() {
        val file = EcgReportBuilder(context).exportImage(SampleData.ecgRecords[0], name = "Sara", fileName = "ecg.png")
        val bitmap = android.graphics.BitmapFactory.decodeFile(file.path)
        assertEquals(EcgStripLayout.PAGE_WIDTH_PT * 3, bitmap.width)
        assertEquals(EcgStripLayout.PAGE_HEIGHT_PT * 3, bitmap.height)
        assertEquals(Color.WHITE, bitmap.getPixel(2, 2))
    }

    @Test
    fun nameFollowsTheSettingsChoice() {
        val profile = com.heartline.shared.profile.UserProfile("Sara", "Karimi", "Sari", "1990-06-12")
        val builder = EcgReportBuilder(context)
        assertTrue(builder.data(SampleData.ecgRecords[0], profile, "Sari").recordedAt.startsWith("Sari, "))
        assertTrue(!builder.data(SampleData.ecgRecords[0], profile, null).recordedAt.contains("Sar"))
    }

    @Test
    fun posturalReportContinuesUntilEveryRiseIsPrinted() {
        val builder = com.heartline.phone.report.PosturalReportBuilder(context, "test")
        val empty = builder.data(com.heartline.phone.ui.model.PosturalReportUi())
        assertEquals("No repeated pattern detected", empty.status)
        val data = builder.data(SampleData.posturalReport)
        val rows = List(80) { data.rows.first().toMutableList().apply { this[5] = "Dizziness and fatigue ".repeat(6) } }
        val report = data.copy(rows = rows)
        val painter = com.heartline.phone.report.PosturalReportPainter()
        val canvas = Canvas(Bitmap.createBitmap(595, 842, Bitmap.Config.ARGB_8888))
        var row = 0
        var pages = 0
        while (row < rows.size) {
            val next = painter.draw(canvas, report, row)
            assertTrue(next > row)
            row = next
            pages++
        }
        assertTrue(pages > 1)
        assertEquals(rows.size, row)
    }

    @Test
    fun waveformPaginationRetainsRemainderAndShiftsNoiseMarkers() {
        val data = EcgReportBuilder(context).data(SampleData.ecgRecords[1])
        val samples = data.samples + data.samples + floatArrayOf(42f)
        val pages = data.copy(samples = samples, noisySeconds = listOf(0, 29, 30, 45, 60)).pages().toList()
        assertEquals(listOf(15000, 15000, 1), pages.map { it.samples.size })
        assertEquals(listOf(0, 15), pages[1].noisySeconds)
        assertEquals(42f, pages.last().samples.single(), 0f)
        assertTrue(data.copy(samples = floatArrayOf()).pages().none())
    }

    @Test
    fun selectedOverviewAndDetailPagesUseTheSameRecords() {
        val period = Period(LocalDate.of(2026, 12, 19), 1, ZoneOffset.UTC)
        val ecg = SampleData.ecgRecords[1]
        fun row(kind: RecordKind, time: Long, summary: RecordSummary): TimelineEntry {
            val entity = RecordEntity(kind.name, kind, time, 30000, 500, 15000, "", null, receivedAtMs = time)
            return TimelineEntry(kind.metric, time, StoredRecord(entity, summary))
        }
        val oxygen = row(RecordKind.SPO2, period.from + 7200000, RecordSummary.Spo2(97, 64, false))
        val rhythm = row(RecordKind.ECG, period.from + 3600000, RecordSummary.Ecg(ecg.summaryBpm, ecg.result, 0f, ecg.symptoms, ecg.metrics))
        val snapshot = ExportSnapshot(period, listOf(oxygen, rhythm), false)
        val edited = snapshot.excluding(setOf(oxygen.key))
        assertTrue("97%" in snapshot.overview(context))
        assertTrue("97%" !in edited.overview(context))
        assertTrue("Signs of AFib" in edited.overview(context))
        assertTrue("Fatigue" in edited.details(context, edited.rows))
        assertTrue("Fatigue" !in edited.copy(symptoms = false).details(context, edited.rows))
        assertTrue("02:00" in snapshot.compact(context, listOf(oxygen)))
        assertTrue("02:00" !in snapshot.copy(period = period.copy(days = 7)).compact(context, listOf(oxygen)))

        var count = 0
        fun canvas(width: Int = 595, height: Int = 842): Canvas {
            val bitmap = Bitmap.createBitmap(width * 2, height * 2, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            count++
            return Canvas(bitmap).apply { scale(2f, 2f) }
        }
        fun section(title: String, text: String) = paintSummary(title, text, count) { number ->
            assertEquals(count + 1, number)
            canvas()
        }
        section("Overview", snapshot.overview(context))
        section("Blood oxygen", snapshot.details(context, listOf(oxygen)))
        section("ECG", snapshot.details(context, listOf(rhythm)))
        EcgReportPainter().draw(canvas(), EcgReportBuilder(context).data(ecg.copy(startedAtMs = rhythm.at)))
        assertEquals(4, count)
        section("Extended", "Long note ".repeat(1200))
        assertTrue(count > 5)
    }
}
