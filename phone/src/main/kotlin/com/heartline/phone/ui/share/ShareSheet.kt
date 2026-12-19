// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.share

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.heartline.phone.ui.components.Chip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.annotation.DrawableRes
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.heartline.phone.R
import com.heartline.phone.share.AiTarget
import com.heartline.phone.ui.components.PillButton
import com.heartline.phone.ui.settings.OneUiSwitch
import com.heartline.phone.ui.theme.HeartlineTheme

data class FormatOption(val label: String, val extension: String, val raw: Boolean = false)

data class ShareSelection(val index: Int, val fileName: String, val includeName: Boolean, val includeAge: Boolean)

/** A single set of choices applies to preview, save, Android sharing and AI. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShareSheetContent(
    defaultName: String,
    formats: List<FormatOption>,
    onReview: (ShareSelection) -> Unit,
    person: String? = null,
    personalName: String = defaultName,
    age: Int? = null,
) {
    val colors = HeartlineTheme.colors
    var format by rememberSaveable { mutableIntStateOf(0) }
    var includeName by rememberSaveable { mutableStateOf(person != null) }
    var includeAge by rememberSaveable { mutableStateOf(false) }
    var edited by rememberSaveable { mutableStateOf<String?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val raw = formats[format].raw
    val identified = !raw && person != null && includeName
    val name = edited ?: if (identified) personalName else defaultName
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(stringResource(R.string.share_title), style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
        if (formats.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                formats.forEachIndexed { index, option ->
                    if (!option.raw || advanced) {
                        Chip(option.label, format == index) {
                            if (raw != option.raw) edited = null
                            format = index
                        }
                    }
                }
            }
            if (formats.any { it.raw } && !advanced) {
                TextButton(onClick = { advanced = true }) { Text(stringResource(R.string.review_raw)) }
            }
        }
        if (raw) {
            Text(stringResource(R.string.review_raw_hint), style = MaterialTheme.typography.bodyMedium, color = colors.onBackground)
        } else {
            if (person != null) {
                Option(stringResource(R.string.review_name, person), includeName) {
                    includeName = it
                    if (!it && edited?.contains(person, ignoreCase = true) == true) edited = null
                }
            }
            if (age != null) Option(stringResource(R.string.review_age, age), includeAge) { includeAge = it }
        }
        OutlinedTextField(
            value = name,
            onValueChange = { edited = it.take(80) },
            label = { Text(stringResource(R.string.share_file_name)) },
            suffix = { Text(".${formats[format].extension}", color = colors.onSurfaceVariant) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.review_hint), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        PillButton(stringResource(R.string.review_preview), onClick = {
            onReview(ShareSelection(format, name, identified, !raw && includeAge))
        })
    }
}

@Composable
private fun Option(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = HeartlineTheme.colors.onBackground, modifier = Modifier.weight(1f))
        OneUiSwitch(checked, onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssistantTargets(targets: List<AiTarget>, onAi: (AiTarget) -> Unit) {
    if (targets.isEmpty()) return
    Text(stringResource(R.string.share_ai_title), style = MaterialTheme.typography.titleMedium, color = HeartlineTheme.colors.onBackground)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        maxItemsInEachRow = 3,
        modifier = Modifier.fillMaxWidth(),
    ) {
        targets.forEach { target -> AiTile(target, Modifier.width(92.dp)) { onAi(target) } }
    }
}

/** An assistant as its own app icon on a soft tile, with its name below. */
@Composable
private fun AiTile(target: AiTarget, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = HeartlineTheme.colors
    val description = stringResource(R.string.share_with, target.label)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceVariant)
            .clickable(onClickLabel = description, onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        val icon = target.icon
        val logo = aiLogo(target.packageName)
        if (logo != null) {
            Image(painterResource(logo), contentDescription = null, modifier = Modifier.size(44.dp))
        } else if (icon != null) {
            val bitmap = remember(icon) { icon.toBitmap(144, 144).asImageBitmap() }
            Image(bitmap, contentDescription = null, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)))
        } else {
            // Unknown app without an icon: a monogram in the app's colour.
            val (background, foreground) = monogramColors(target.packageName)
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(background), contentAlignment = Alignment.Center) {
                Text(target.label.take(1), style = MaterialTheme.typography.titleMedium, color = foreground)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(target.label, style = MaterialTheme.typography.labelMedium, color = colors.onBackground)
    }
}

/** The assistant's own logo, bundled so the tile looks the same on every phone. */
@DrawableRes
private fun aiLogo(packageName: String): Int? = when (packageName) {
    "com.anthropic.claude" -> R.drawable.ai_logo_claude
    "com.openai.chatgpt" -> R.drawable.ai_logo_chatgpt
    "com.google.android.apps.bard" -> R.drawable.ai_logo_gemini
    "ai.x.grok" -> R.drawable.ai_logo_grok
    else -> null
}

private fun monogramColors(packageName: String): Pair<Color, Color> = when (packageName) {
    "com.anthropic.claude" -> Color(0xFFD97757) to Color.White
    "com.openai.chatgpt" -> Color(0xFF10A37F) to Color.White
    "com.google.android.apps.bard" -> Color(0xFF4285F4) to Color.White
    "ai.x.grok" -> Color(0xFF111114) to Color.White
    else -> Color(0xFF3E7BFA) to Color.White
}

/** Always show the exact message and attachment policy before crossing into another app. */
@Composable
fun AiConsentDialog(appLabel: String, text: String, attached: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_consent_title, appLabel)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.ai_consent_body, appLabel))
                Text(stringResource(if (attached) R.string.review_ai_file else R.string.review_ai_text))
                Text(text)
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.ai_consent_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
