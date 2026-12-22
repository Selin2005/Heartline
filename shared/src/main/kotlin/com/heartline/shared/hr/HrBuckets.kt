// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared.hr

import kotlin.math.roundToInt

/** Minimum–maximum heart rate within one interval (a bar of the range chart). */
data class RangeBucket(val index: Int, val min: Int, val max: Int, val avg: Int)

/**
 * Groups per-minute heart rate into fixed intervals, keeping each interval's lowest and highest
 * value (Samsung Health style range bars) and the time-weighted average.
 */
object HrBuckets {
    /** [minutes]: (slot, min, max, avg) where slot is e.g. the minute of the day or the day index. */
    fun of(values: List<Slot>, bucketSize: Int): List<RangeBucket> =
        values.groupBy { it.position / bucketSize }.toSortedMap().map { (index, group) ->
            RangeBucket(index, group.minOf { it.min }, group.maxOf { it.max }, group.map { it.avg }.average().roundToInt())
        }

    data class Slot(val position: Int, val min: Int, val max: Int, val avg: Int)

    /** Round axis bounds: 10-bpm steps with a little headroom, at least 40 bpm tall. */
    fun axis(buckets: List<RangeBucket>): IntRange {
        if (buckets.isEmpty()) return 40..120
        val lo = ((buckets.minOf { it.min } - 5) / 10 * 10).coerceAtLeast(20)
        val hi = (buckets.maxOf { it.max } + 5 + 9) / 10 * 10
        if (hi - lo >= 40) return lo..hi

        // Center on a tick, then shift the whole span up if it would cross the floor.
        val mid = (lo + hi) / 2
        val start = (mid / 10 * 10 - 20).coerceAtLeast(20)
        return start..(start + 40)
    }
}
