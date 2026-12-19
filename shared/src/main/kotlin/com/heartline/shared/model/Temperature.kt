// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared.model

import java.util.Locale

/** Stored values are Celsius. A change of one degree Celsius is 1.8°F in either direction. */
object Temperature {
    fun unit(fahrenheit: Boolean) = if (fahrenheit) "°F" else "°C"

    fun value(celsius: Double, fahrenheit: Boolean, delta: Boolean = false) =
        if (fahrenheit) celsius * 1.8 + (if (delta) 0.0 else 32.0) else celsius

    fun number(celsius: Double, fahrenheit: Boolean, delta: Boolean = false): String =
        String.format(Locale.getDefault(), if (delta) "%+.1f" else "%.1f", value(celsius, fahrenheit, delta))

    fun format(celsius: Double, fahrenheit: Boolean, delta: Boolean = false): String =
        number(celsius, fahrenheit, delta) + " " + unit(fahrenheit)
}
