// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.wear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HelpStatusTest {
    @Test
    fun lateRepliesDoNotReplaceAnotherRequestOrDowngradeDelivery() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("help", 0)
        HelpActivity.receive(ctx, "end|abc|Submitting")
        HelpActivity.receive(ctx, "end|abc|Delivered|5")
        HelpActivity.receive(ctx, "end|xyz|Failed|4")
        HelpActivity.receive(ctx, "end|abc|Submitted|2")
        assertEquals("Delivered", prefs.getString("result:abc", null))
        assertEquals("Failed", prefs.getString("result:xyz", null))
    }
}
