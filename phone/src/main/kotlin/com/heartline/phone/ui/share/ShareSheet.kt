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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import com.heartline.phone.ui.theme.ink
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.annotation.DrawableRes
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.heartline.phone.R
import com.heartline.phone.share.AiTarget
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import com.heartline.phone.ui.settings.OneUiSwitch
import com.heartline.phone.ui.theme.HeartlineTheme

data class FormatOption(val label: String, val extension: String, val raw: Boolean = false)

data class ShareSelection(val index: Int, val fileName: String, val includeName: Boolean, val includeAge: Boolean, val editedText: String? = null, val assistant: Boolean = false)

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
    title: String = "",
    subtitle: String = "",
    initialFormat: Int = 0,
    accent: Color = HeartlineTheme.colors.primary,
    draft: ((Boolean, String?) -> String)? = null,
    overview: Boolean = false,
) {
    val colors = HeartlineTheme.colors
    val haptic = LocalHapticFeedback.current
    var format by rememberSaveable { mutableIntStateOf(initialFormat) }
    var includeName by rememberSaveable { mutableStateOf(false) }
    var includeAge by rememberSaveable { mutableStateOf(false) }
    var edited by rememberSaveable { mutableStateOf<String?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var personal by rememberSaveable { mutableStateOf(false) }
    var assistant by rememberSaveable { mutableStateOf(false) }
    var plainDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var aiDraft by rememberSaveable { mutableStateOf<String?>(null) }
    fun clearDrafts() {
        plainDraft = null
        aiDraft = null
    }
    val raw = formats[format].raw
    val identified = !raw && person != null && includeName
    val name = edited ?: if (identified) personalName else defaultName
    val textMode = formats[format].extension == "txt"
    val ageText = if (includeAge && age != null) androidx.compose.ui.res.pluralStringResource(R.plurals.profile_age, age, age) else null
    val identity = listOfNotNull(person?.takeIf { identified }, ageText).joinToString(", ").ifBlank { null }
    val original = remember(assistant, identity, textMode, draft) { if (textMode) draft?.invoke(assistant, identity) else null }
    val body = if (textMode) (if (assistant) aiDraft else plainDraft) ?: original else null
    fun select(index: Int, ai: Boolean = false) {
        if (index == format && ai == assistant) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (formats[index].raw != raw) edited = null
        format = index
        assistant = ai
    }
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(stringResource(R.string.share_title), style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
        if (title.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = accent)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
        val simple = formats.indices.filterNot { formats[it].raw }
        if (simple.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                simple.forEach { index ->
                    val active = format == index && !assistant
                    val background by animateColorAsState(if (active) accent else colors.surfaceVariant, tween(180), label = "format")
                    Box(Modifier.weight(1f).heightIn(min = 54.dp).clip(RoundedCornerShape(16.dp)).background(background)
                        .selectable(active, role = Role.RadioButton) { select(index) }.padding(10.dp), contentAlignment = Alignment.Center) {
                        Text(formats[index].label, color = if (active) accent.ink() else colors.onBackground, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        if (overview) Text(stringResource(if (formats[format].extension == "pdf") R.string.result_full else R.string.result_overview), color = colors.onSurfaceVariant)
        val textIndex = formats.indexOfFirst { it.extension == "txt" }
        if (raw) {
            Text(stringResource(R.string.review_raw_hint), style = MaterialTheme.typography.bodyMedium, color = colors.statusWarn)
        } else if (person != null || age != null) {
            Disclosure(stringResource(R.string.result_personal), personal, { personal = !personal }, identity ?: stringResource(R.string.result_private))
            if (personal) {
                if (person != null) Option(stringResource(R.string.review_name, person), identified) {
                    includeName = it
                    if (!it) edited = null
                    clearDrafts()
                }
                if (age != null) Option(stringResource(R.string.review_age, age), includeAge) {
                    includeAge = it
                    clearDrafts()
                    if (!it) edited = null
                }
            }
        }
        if (body != null) {
            if (assistant) Text(stringResource(R.string.guide_privacy), color = colors.onSurfaceVariant)
            OutlinedTextField(body, {
                if (it.length <= 100_000) {
                    if (assistant) aiDraft = it else plainDraft = it
                }
            }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(if (assistant) R.string.guide_question else R.string.result_text)) }, maxLines = 7)
        }
        HorizontalDivider(color = colors.divider)
        Disclosure(stringResource(R.string.result_advanced), advanced, { advanced = !advanced }, "$name.${formats[format].extension}")
        if (advanced) {
            OutlinedTextField(
                value = name,
                onValueChange = { edited = it.take(80) },
                label = { Text(stringResource(R.string.share_file_name)) },
                suffix = { Text(".${formats[format].extension}", color = colors.onSurfaceVariant) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            formats.forEachIndexed { index, option ->
                if (option.raw) TextButton(onClick = { select(index) }) {
                    Text((if (format == index) "✓ " else "") + option.label, color = colors.statusWarn)
                }
            }
        }
        HorizontalDivider(color = colors.divider)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (textIndex >= 0 && draft != null && !raw) Arrangement.SpaceBetween else Arrangement.End,
        ) {
            if (textIndex >= 0 && draft != null && !raw) {
                TextButton(onClick = { select(textIndex, !assistant) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp), tint = if (assistant) accent else colors.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (assistant) R.string.review_text else R.string.result_ai), color = colors.onBackground)
                }
            }
            TextButton(
                onClick = { onReview(ShareSelection(format, name, identified, !raw && includeAge, body, assistant)) },
                enabled = body == null || body.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                val ink = if (body == null || body.isNotBlank()) accent else colors.onSurfaceVariant
                Text(stringResource(R.string.review_preview), color = ink, style = MaterialTheme.typography.titleSmall)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ink)
            }
        }
    }
}

@Composable
private fun Disclosure(label: String, open: Boolean, toggle: () -> Unit, summary: String) {
    val colors = HeartlineTheme.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, color = colors.onBackground, style = MaterialTheme.typography.titleSmall)
            Text(summary, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
        }
        Text(if (open) "−" else "+", color = colors.onBackground, style = MaterialTheme.typography.titleLarge)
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
fun AiConsentDialog(appLabel: String, text: String, attached: Boolean, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var message by remember(text) { mutableStateOf(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_consent_title, appLabel)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.ai_consent_body, appLabel))
                Text(stringResource(if (attached) R.string.review_ai_file else R.string.review_ai_text))
                OutlinedTextField(message, { if (it.length <= 100_000) message = it }, maxLines = 8)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(message) }, enabled = message.isNotBlank()) { Text(stringResource(R.string.ai_consent_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
