// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.shared.design

/**
 * One UI-inspired colour tokens shared by the phone and watch themes (ARGB).
 * See docs/DESIGN.md.
 */
object Palette {
    object Light {
        const val BACKGROUND = 0xFFF6F6F8
        const val SURFACE = 0xFFFFFFFF
        const val SURFACE_VARIANT = 0xFFEDEDF0
        const val ON_BACKGROUND = 0xFF171719
        const val ON_SURFACE_VARIANT = 0xFF56565E
        const val DIVIDER = 0xFFE3E3E6
        const val PRIMARY = 0xFF202024
        const val ECG = 0xFFC02142
        const val BP = 0xFF6739BD
        const val SPO2 = 0xFF006F7A
        const val TEMP = 0xFFA64309
        const val BODY = 0xFF006B43
        const val STRESS = 0xFF815700
        const val HEART_RATE = 0xFFBC204D
        const val STATUS_NORMAL = 0xFF006B43
        const val STATUS_WARN = 0xFF8B5000
        const val STATUS_ALERT = 0xFFBE2533
        const val ECG_GRID_MAJOR = 0xFFF4B6BE
        const val ECG_GRID_MINOR = 0xFFFBE3E6
        const val ECG_TRACE = 0xFF1B1B1F
    }

    object Dark {
        const val BACKGROUND = 0xFF000000
        const val SURFACE = 0xFF101012
        const val SURFACE_VARIANT = 0xFF202023
        const val ON_BACKGROUND = 0xFFF7F7F8
        const val ON_SURFACE_VARIANT = 0xFFB8B8BF
        const val DIVIDER = 0xFF29292D
        const val PRIMARY = 0xFFF2F2F4
        const val ECG = 0xFFFF435C
        const val BP = 0xFFAC82FF
        const val SPO2 = 0xFF22D8C3
        const val TEMP = 0xFFFF8649
        const val BODY = 0xFF45D99B
        const val STRESS = 0xFFFFC14D
        const val HEART_RATE = 0xFFFF5277
        const val STATUS_NORMAL = 0xFF49DA9D
        const val STATUS_WARN = 0xFFFFBC52
        const val STATUS_ALERT = 0xFFFF6472
        const val ECG_GRID_MAJOR = 0xFF5A2A31
        const val ECG_GRID_MINOR = 0xFF2E1A1D
        const val ECG_TRACE = 0xFFF5F5F7
    }

    /** Watch surfaces on the OLED black background. */
    object Watch {
        const val BACKGROUND = 0xFF000000
        const val SURFACE = 0xFF171719
        const val SURFACE_HIGH = 0xFF2A2A2E
    }
}

/** Accent colours the user can pick for the watch (dark theme values, ARGB). */
enum class Accent(val argb: Long) {
    BLUE(0xFF5C91FF),
    VIOLET(0xFFBA9AFF),
    TEAL(0xFF2BD0DC),
    ROSE(0xFFFF7A94),
    AMBER(0xFFFFB84D),
    GREEN(0xFF45D487)
}
