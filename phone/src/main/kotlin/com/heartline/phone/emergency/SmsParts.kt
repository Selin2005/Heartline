// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

private const val BASIC = "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà"
private const val EXTENDED = "\u000C^{}\\[~]|€"

/** GSM 03.38 septets or UTF-16 code units. No SIM identity queries, even for long Persian text. */
internal fun smsParts(body: String): ArrayList<String> {
    require(body.isNotBlank())
    val gsm = body.all { it in BASIC || it in EXTENDED }
    fun cost(c: Char) = if (gsm && c in EXTENDED) 2 else 1
    val single = if (gsm) 160 else 70
    if (body.sumOf { cost(it) } <= single) return arrayListOf(body)
    val limit = if (gsm) 153 else 67
    val result = arrayListOf<String>()
    var start = 0
    var i = 0
    var used = 0
    while (i < body.length) {
        val width = Character.charCount(body.codePointAt(i))
        val units = if (width == 2) 2 else cost(body[i])
        if (used + units > limit) {
            result.add(body.substring(start, i))
            start = i
            used = 0
        }
        used += units
        i += width
    }
    result.add(body.substring(start))
    return result
}
