// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.share

import com.heartline.phone.data.SettingsRepository.SharingPrefs
import com.heartline.phone.ui.share.ShareRequest
import com.heartline.shared.model.Metric
import java.util.Locale

/** Only an explicitly selected reading may be embedded. Reports stay in the reviewed attachment. */
internal object HealthPromptBuilder {
    fun build(request: ShareRequest, prefs: SharingPrefs, device: Locale = Locale.getDefault()): String = buildString {
        val subject = request.metric
        val language = if (prefs.language in setOf("auto", "device")) device else Locale.forLanguageTag(prefs.language)
        val target = language.getDisplayName(Locale.ENGLISH).ifBlank { device.getDisplayName(Locale.ENGLISH) }
        val single = request.readingText
        if (single != null) {
            appendLine("SMARTWATCH MEASUREMENT · " + request.title)
            appendLine(single)
            appendLine("HEARTLINE ASSESSMENT")
            appendLine(request.assessment ?: "No additional assessment available. Do not assume the reading is normal.")
        } else {
            appendLine("Review the attached Heartline PDF. Start with the recorded values and the app’s assessment. If the file is unavailable, say so and do not infer its contents.")
        }
        appendLine(when {
            request.kind == "AfterGettingUp" -> "Discuss the pulse rise, timing, symptoms if provided and whether standing was confirmed. A rise alone cannot establish a condition. Suggest safe follow-up."
            request.kind == "Overview" -> "Prioritize important trends and flagged results across the selected period. Cite dates. Distinguish isolated readings from recurring patterns, and note gaps. Correlation is not causation. Address ECG findings if present."
            subject == Metric.ECG -> "Compare the watch and phone findings, rhythm, signal quality and intervals where available. Explain disagreements and single-lead limitations. Do not claim to verify a diagnosis from a trace."
            subject == Metric.BLOOD_PRESSURE -> "This is a watch estimate. Explain uncertainty and calibration. Explain safe confirmation with an upper-arm cuff and when to seek care."
            subject == Metric.SPO2 -> "Consider signal quality, movement and circulation. Explain how to confirm with a fingertip oximeter and when a low result or symptoms require help."
            subject == Metric.HEART_RATE -> "Consider rest versus activity, personal limits if supplied, duration and rhythm symptoms. Explain how to recheck the pulse."
            subject == Metric.STRESS -> "Explain the limits of an HRV-based stress estimate, how activity and sleep affect it and practical recovery steps."
            subject == Metric.SKIN_TEMPERATURE -> "Skin temperature is not core temperature. Consider environment and baseline. Explain when to check with a thermometer."
            subject == Metric.BODY_COMPOSITION -> "Interpret muscle, fat and water together. Explain BIA limitations, hydration effects, sustainable next steps and what to track. Do not assume goals, age or sex. BMR is not a calorie target."
            else -> "Discuss changes, measurement limitations and useful next steps."
        })
        prefs.prompt?.trim()?.takeIf { it.isNotEmpty() }?.let { appendLine("Additional question: " + it) }
        appendLine("Lead with the most useful takeaway. Avoid repeating the data. Give short prioritized steps, what to recheck, and when to contact a clinician. Flag urgent symptoms first when relevant. Distinguish possibilities from facts. Do not diagnose or recommend medication changes.")
        append(if (prefs.language == "auto") "Use my usual conversation language if known. Otherwise respond in " else "Respond in ")
        append(target + ".")
    }
}
