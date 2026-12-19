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

    @Test fun formatsAreExplicitAndRawNeverBecomesPreferred() {
        val request = ShareRequest("BloodPressure", listOf(raw), { _, _ -> "120/80" })
        val options = request.options(context)
        val aggregate = request.copy(metric = com.heartline.shared.model.Metric.BLOOD_PRESSURE)
        assertEquals(aggregate.preferenceKey, request.copy(kind = "BLOOD_PRESSURE").preferenceKey)
        assertEquals("AfterGettingUp", aggregate.copy(kind = "AfterGettingUp").preferenceKey)
        assertEquals(listOf("pdf", "png", "txt", "zip"), options.map { it.extension })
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
            val text = options.single { it.extension == "txt" }
            assertTrue(text.build("named.txt", "Example", null).readText().contains("Example"))
            val anonymous = text.build("private.txt", null, null).readText()
            assertEquals(request.text("", null).trim(), anonymous)
            assertTrue("Example" !in anonymous && "21.4%" in anonymous)
            val image = options.single { it.extension == "png" }.build("body.png", null, null)
            val bitmap = BitmapFactory.decodeFile(image.path)
            assertEquals(1080, bitmap.width)
            assertTrue(bitmap.height > 700)
            bitmap.recycle()
        }
    }
}
