// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared.model

enum class TrendSource { MANUAL, AUTOMATIC }

data class TrendPoint(
    val at: Long,
    val value: Float?,
    val unit: String,
    val source: TrendSource = TrendSource.MANUAL,
    val quality: MeasurementQuality = MeasurementQuality.USABLE,
    val lower: Float? = null,
    val label: String? = null
) {
    val usable get() = value?.isFinite() == true &&
        quality == MeasurementQuality.USABLE &&
        (lower == null || lower.isFinite())

    fun position(start: Long, end: Long) = if (end <= start) {
        0.5f
    } else {
        ((at - start).toDouble() / (end - start)).toFloat().coerceIn(0f, 1f)
    }
}
