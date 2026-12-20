// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.components

import com.heartline.phone.ui.theme.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.ui.res.stringResource
import com.heartline.phone.R
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import com.heartline.phone.ui.theme.Dimens
import com.heartline.phone.ui.theme.pressScale
import com.heartline.phone.ui.theme.ink
import com.heartline.phone.ui.theme.HeartlineTheme

@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = HeartlineTheme.colors.primary, enabled: Boolean = true) {
    val source = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Button(
        interactionSource = source,
        enabled = enabled,
        onClick = onClick,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = color.ink()),
        // At least the usual height; taller rather than cut when a large font wraps the text.
        modifier = modifier.fillMaxWidth().heightIn(min = Dimens.buttonHeight).pressScale(source),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun TonalPillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = HeartlineTheme.colors.primary, enabled: Boolean = true) {
    val source = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Button(
        interactionSource = source,
        enabled = enabled,
        onClick = onClick,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, color.copy(alpha = 0.30f)),
        colors = ButtonDefaults.buttonColors(containerColor = HeartlineTheme.colors.surfaceVariant, contentColor = color),
        // At least the usual height; taller rather than cut when a large font wraps the text.
        modifier = modifier.fillMaxWidth().heightIn(min = Dimens.buttonHeight).pressScale(source),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = HeartlineTheme.colors.primary) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

/** Full-width outlined pill with an optional leading slot (e.g. an app icon). */
@Composable
fun OutlinedPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null) {
    val colors = HeartlineTheme.colors
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, colors.divider),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onBackground),
        modifier = modifier.heightIn(min = Dimens.buttonHeight),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            leading?.invoke()
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Top-bar share action. */
@Composable
fun ShareAction(onClick: () -> Unit) {
    FloatingIconButton(onClick = onClick) {
        Icon(
            Icons.Rounded.Share,
            contentDescription = stringResource(R.string.share_title),
            tint = HeartlineTheme.colors.onBackground,
        )
    }
}
