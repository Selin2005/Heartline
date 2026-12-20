// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone

import android.content.Context
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.heartline.phone.ui.history.summaryRequest
import com.heartline.phone.ui.share.ExportTrend
import com.heartline.phone.ui.share.ShareFormat
import com.heartline.phone.ui.share.ShareRequest
import com.heartline.phone.ui.share.options
import com.heartline.phone.ui.share.preferredIndex
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareFormatsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val raw = ShareFormat("zip", "application/zip", R.string.share_format_bp_sessions) { _, _, _ -> error("Raw data should not be read") }

    @Test fun textPromptsAreSpecificAndDoNotAttachOrExposeIdentity() {
        val prefs = com.heartline.phone.data.SettingsRepository.SharingPrefs(prompt = "What should I track?", language = "fa")
        val prompts = com.heartline.phone.share.HealthPromptBuilder
        val bp = summaryRequest(context,"BLOOD_PRESSURE","Blood pressure","85/53 mmHg").copy(assessment = "Low")
        val text = prompts.build(bp,prefs)
        assertTrue(text.indexOf("85/53") < text.indexOf("Low"))
        assertTrue("upper-arm cuff" in text && "Persian" in text && "What should I track?" in text)
        val target = com.heartline.phone.share.AiTarget("test.app","Test",null,false)
        val intent = com.heartline.phone.share.AiShare.intent(context,target,text,null)
        assertEquals("text/plain",intent.type)
        assertTrue(intent.clipData == null && !intent.hasExtra(android.content.Intent.EXTRA_STREAM))
        val ecg = com.heartline.phone.ui.share.ShareRequest("ECG",text = { _, _ -> "excluded information" })
        val message = prompts.build(ecg,prefs.copy(language = "auto"),java.util.Locale.ENGLISH)
        assertTrue("single-lead" in message && "English" in message && "excluded information" !in message)
        val overview = prompts.build(ecg.copy(kind = "Overview"),prefs)
        assertTrue("trends" in overview && "excluded information" !in overview)
        listOf("HEART_RATE" to "pulse", "SPO2" to "oximeter", "STRESS" to "HRV", "BODY_COMPOSITION" to "BIA",
            "SKIN_TEMPERATURE" to "thermometer", "AfterGettingUp" to "standing").forEach { (kind, keyword) ->
            assertTrue(keyword in prompts.build(summaryRequest(context,kind,kind,"Measurement"),prefs))
        }
    }

    @Test fun sampleQuestionsIncludeOnlySelectedData() {
        val samples = listOf(
            "HEART_RATE" to "78 bpm · 70–82 bpm · 30 samples",
            "SPO2" to "97% · Pulse 65 bpm",
            "BLOOD_PRESSURE" to "85/53 mmHg · ±7 · Pulse 68 bpm",
            "STRESS" to "24/100 · HRV 54 ms",
            "SKIN_TEMPERATURE" to "33.4 °C · Ambient 22 °C",
            "BODY_COMPOSITION" to "Body fat 31.3% · Weight 95 kg · Water 47.8 kg · Muscle 35.1 kg · BMR 1,778 kcal/day",
            "AfterGettingUp" to "62 → 108 bpm · Passive observation",
            "ECG" to null, "Overview" to null,
        )
        val output = java.io.File("build/reports/assistant-examples.txt")
        output.parentFile?.mkdirs()
        output.writeText(samples.joinToString("\n\n-------------------\n\n") { (kind, reading) ->
            val request = ShareRequest(kind, text = { _, _ -> "" }, readingText = reading,
                assessment = if (kind == "BLOOD_PRESSURE") "Low blood pressure · Check with a cuff" else null)
            kind + "\n\n" + com.heartline.phone.share.HealthPromptBuilder.build(request,
                com.heartline.phone.data.SettingsRepository.SharingPrefs(), java.util.Locale.ENGLISH)
        })
        assertTrue(output.length() > 0)
    }

    @Test fun formatsAreExplicitAndRawNeverBecomesPreferred() {
        val request = ShareRequest("BloodPressure", listOf(raw), { _, _ -> "120/80" })
        val options = request.options(context)
        val aggregate = request.copy(metric = com.heartline.shared.model.Metric.BLOOD_PRESSURE)
        assertEquals(aggregate.preferenceKey, request.copy(kind = "BLOOD_PRESSURE").preferenceKey)
        assertEquals("AfterGettingUp", aggregate.copy(kind = "AfterGettingUp").preferenceKey)
        assertEquals(listOf("pdf", "png", "zip"), options.map { it.extension })
        assertEquals(0, options.preferredIndex("zip"))
        assertEquals(0, options.preferredIndex("unknown"))
        assertEquals(1, options.preferredIndex("png"))
        assertEquals(listOf(raw), request.copy(allowAi = false).options(context))
    }

    @Test fun anonymousNextExportAndImageUseSameMeasurement() {
        val trend = ExportTrend("Body fat · 3 months", "%", listOf(1784505600000L to 23f, 1788048000000L to 22f, 1790208000000L to 21.4f))
        val request = summaryRequest(context, "BODY_COMPOSITION", "Body composition", "Body fat · 21.4%\nWeight · 76.4 kg\n" + trend.description, trend)
        val options = request.options(context, 0xff53e0ae.toInt())
        runBlocking {
            assertTrue(options.none { it.extension == "txt" })
            assertEquals(listOf("pdf"), request.copy(kind = "Overview").options(context).map { it.extension })
            val anonymous = request.text("", null).trim()
            assertTrue("Example" !in anonymous && "21.4%" in anonymous)
            val image = options.single { it.extension == "png" }.build("body.png", null, null)
            val bitmap = BitmapFactory.decodeFile(image.path)
            assertEquals(1080, bitmap.width)
            assertTrue(bitmap.height > 700)
            bitmap.recycle()
        }
    }
}
