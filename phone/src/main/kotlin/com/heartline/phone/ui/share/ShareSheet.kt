// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.share

import androidx.annotation.DrawableRes
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.heartline.phone.R
import com.heartline.phone.share.AiTarget
import com.heartline.phone.ui.history.*
import com.heartline.phone.ui.settings.OneUiSwitch
import com.heartline.phone.ui.theme.*

data class FormatOption(val label: String, val extension: String, val raw: Boolean = false)
data class ShareSelection(val index: Int, val fileName: String, val includeName: Boolean, val includeAge: Boolean)

private enum class Step { COVER, SETTINGS, CONTENTS }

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
    editor: ReportEditor? = null,
    trend: ExportTrend? = null,
    creating: Boolean = false,
    error: Int? = null,
    dismiss: () -> Unit = {},
    cancel: () -> Unit = {},
    editSettings: Boolean = false,
    initiallyExpanded: Boolean = false,
) {
    val colors = HeartlineTheme.colors
    val reduced = LocalReduceMotion.current || LocalInspectionMode.current
    var format by rememberSaveable { mutableIntStateOf(initialFormat) }
    var includeName by rememberSaveable { mutableStateOf(false) }
    var includeAge by rememberSaveable { mutableStateOf(false) }
    var edited by rememberSaveable { mutableStateOf<String?>(null) }
    var draftName by rememberSaveable { mutableStateOf(false) }
    var draftAge by rememberSaveable { mutableStateOf(false) }
    var draftFile by rememberSaveable { mutableStateOf<String?>(null) }
    var draftFormat by rememberSaveable { mutableIntStateOf(initialFormat) }
    var step by rememberSaveable { mutableStateOf(Step.COVER) }
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val raw = formats[format].raw
    val name = edited ?: if (!raw && includeName) personalName else defaultName
    fun settings() {
        editor?.beginEditing()
        draftAge = includeAge
        draftName = includeName
        draftFile = edited
        draftFormat = format
        step = Step.SETTINGS
    }
    LaunchedEffect(editSettings) { if (editSettings && step == Step.COVER) settings() }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        val density = LocalDensity.current
        val short = maxHeight < 630.dp || density.fontScale > 1.25f || maxWidth > maxHeight
        val compact = minOf(maxHeight * .65f, if (formats.size > 1) 512.dp else 468.dp)
        val travel = with(density) { (maxHeight - compact).toPx().coerceAtLeast(1f) }
        var dragged by remember { mutableStateOf<Float?>(null) }
        val open = expanded || short || step != Step.COVER
        val value = dragged ?: if (open) 1f else 0f
        val progress by animateFloatAsState(value, tween(if (reduced || dragged != null) 0 else 260), label = "sheet")
        fun back() {
            when {
                creating -> cancel()
                step == Step.CONTENTS -> step = Step.SETTINGS
                step == Step.SETTINGS -> { editor?.draft = null; step = Step.COVER }
                expanded && !short -> expanded = false
                else -> dismiss()
            }
        }
        if (!LocalInspectionMode.current) androidx.activity.compose.BackHandler { back() }
        val shape = RoundedCornerShape(topStart = 32.dp*(1-progress), topEnd = 32.dp*(1-progress))
        val height = compact + (maxHeight-compact)*progress
        Spacer(Modifier.fillMaxWidth().height(maxHeight-height).align(Alignment.TopCenter)
            .background(Color.Black.copy(alpha = .14f * progress)).clickable(onClick = ::back))
        Column(
            Modifier.fillMaxWidth().height(height).depth(shape, Depth.SHEET).clip(shape).background(colors.surface)
                .padding(horizontal = 20.dp).padding(bottom = 16.dp),
        ) {
            val drag = rememberDraggableState { delta ->
                dragged = ((dragged ?: progress) - delta / travel).coerceIn(0f,1f)
            }
            if (!short && step == Step.COVER) {
                Box(Modifier.fillMaxWidth().height(48.dp)
                    .draggable(drag, Orientation.Vertical, enabled = !creating, onDragStopped = { velocity ->
                        expanded = if (kotlin.math.abs(velocity) > 500*density.density) velocity < 0 else (dragged ?: progress) >= .5f
                        dragged = null
                    }).clickable(enabled = !creating, onClickLabel = stringResource(if (expanded) R.string.paper_collapse else R.string.paper_expand)) { expanded = !expanded },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(36.dp,4.dp).background(colors.onBackground.copy(alpha=.21f), RoundedCornerShape(50)))
                }
            } else Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (step != Step.COVER) IconButton(onClick = ::back) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back))
                }
                Text(stringResource(when (step) {
                    Step.COVER -> if (editor == null) R.string.share_title else R.string.create_report
                    Step.SETTINGS -> R.string.paper_settings
                    Step.CONTENTS -> R.string.report_contents
                }), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
                if (step == Step.COVER) FloatingIconButton(onClick = { if (creating) cancel() else dismiss() }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.action_cancel))
                }
            }
            AnimatedContent(step, Modifier.weight(1f), transitionSpec = {
                val duration = if (reduced) 0 else 220
                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(tween(duration)) { direction*it/3 } + fadeIn(tween(duration))) togetherWith
                    (slideOutHorizontally(tween(duration)) { -direction*it/3 } + fadeOut(tween(duration)))
            }, label = "report options") { page ->
                val draft = editor?.draft
                when (page) {
                    Step.CONTENTS -> if (draft != null) with(draft) { ExportOptions { step = Step.SETTINGS } }
                    Step.SETTINGS -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (draft != null) with(draft) {
                            SettingsLink(stringResource(R.string.report_contents), description()) { step = Step.CONTENTS }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Detail.entries.forEach { option ->
                                    FilterChip(detail == option, { detail = option }, { Text(option.title) })
                                }
                            }
                            if (source.rows.any { it.metric == com.heartline.shared.model.Metric.ECG }) Option(stringResource(R.string.paper_waves), waves) { waves = it }
                            if (source.rises?.events?.isNotEmpty() == true) Option(stringResource(R.string.postural_report_title), postural) { postural = it }
                            Option(stringResource(R.string.ecg_symptoms), symptoms) { symptoms = it }
                            Option(stringResource(R.string.paper_charts), charts) { charts = it }
                            if (source.previous.isNotEmpty()) Option(stringResource(R.string.paper_compare), comparison) { comparison = it }
                        }
                        if (!formats[draftFormat].raw && (person != null || age != null)) {
                            Text(stringResource(R.string.result_personal), style = MaterialTheme.typography.titleMedium)
                            if (person != null) Option(stringResource(R.string.review_name,person), draftName) { draftName = it; draftFile = null }
                            if (age != null) Option(stringResource(R.string.review_age,age), draftAge) { draftAge = it }
                        }
                        OutlinedTextField(
                            draftFile ?: if (draftName && !formats[draftFormat].raw) personalName else defaultName,
                            { draftFile = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(stringResource(R.string.share_file_name)) },
                            suffix = { Text("."+formats[draftFormat].extension) }, shape = RoundedCornerShape(16.dp),
                        )
                        formats.forEachIndexed { index, option ->
                            if (option.raw || formats[draftFormat].raw) Row(Modifier.fillMaxWidth().selectable(index == draftFormat, role = Role.RadioButton) {
                                draftFormat = index; draftFile = null; draftName = false; draftAge = false
                            }, verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(index == draftFormat, null)
                                Text(option.label, Modifier.padding(12.dp), color = if (option.raw) colors.statusWarn else colors.onBackground)
                            }
                        }
                    }
                    Step.COVER -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        ReportCover(progress, creating, trend, editor?.description() ?: format)
                        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                        if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                        if (editor != null) Text(editor.description(), Modifier.padding(top = 6.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        if (raw) Text(stringResource(R.string.review_raw_hint), color = colors.statusWarn)
                        if (formats.size > 1) Row(Modifier.padding(top = 8.dp).background(colors.surfaceVariant, RoundedCornerShape(16.dp)).padding(3.dp)) {
                            formats.forEachIndexed { i, option ->
                                if (!option.raw) {
                                    val selected = format == i
                                    val chip = RoundedCornerShape(14.dp)
                                    Box(Modifier.weight(1f).heightIn(min = 48.dp)
                                        .then(if (selected) Modifier.depth(chip,Depth.CARD).background(colors.surface,chip) else Modifier)
                                        .clip(chip).selectable(selected, enabled = !creating, role = Role.RadioButton) {
                                            if (raw) edited = null
                                            format = i
                                        }, contentAlignment = Alignment.Center) { Text(option.label) }
                                }
                            }
                        }
                        if (expanded || short || includeName || includeAge) {
                            Text(listOfNotNull(person?.takeIf { includeName }, age?.takeIf { includeAge }?.toString()).joinToString(" · ").ifBlank { stringResource(R.string.result_private) },
                                Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        if (error != null) Text(stringResource(error), color = colors.statusAlert)
                    }
                }
            }
            if (step == Step.COVER) SettingsLink(stringResource(R.string.paper_settings), enabled = !creating) { settings() }
            if (step != Step.CONTENTS) {
                Spacer(Modifier.height(16.dp))
                val source = remember { MutableInteractionSource() }
                Button(
                    onClick = {
                        if (step == Step.SETTINGS) {
                            editor?.draft?.let { editor.applyFrom(it); editor.draft = null }
                            format = draftFormat
                            includeName = draftName && !formats[format].raw
                            includeAge = draftAge && !formats[format].raw
                            edited = draftFile
                            step = Step.COVER
                        } else onReview(ShareSelection(format, name, !raw && includeName, !raw && includeAge))
                    },
                    interactionSource = source, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).pressScale(source),
                    enabled = !creating && (if (step == Step.SETTINGS) editor?.draft?.count else editor?.count) != 0,
                ) {
                    if (creating) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(stringResource(when {
                        creating -> R.string.paper_creating
                        step == Step.SETTINGS -> R.string.paper_apply
                        error != null -> R.string.updates_retry
                        else -> R.string.create_file
                    }))
                }
            }
        }
    }
}

@Composable
private fun SettingsLink(label: String, description: String? = null, enabled: Boolean = true, click: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).depth(shape, Depth.CARD).clip(shape)
        .background(HeartlineTheme.colors.surface).clickable(enabled = enabled, onClick = click)
        .heightIn(min = 54.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Tune, null, Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
    }
}

@Composable
private fun com.heartline.phone.ui.history.ReportEditor.description(): String {
    val step = if (detail != Detail.AUTO) detail else if (source.period.days == 1) Detail.HOUR else Detail.DAY
    val entries = if (excluded.isEmpty()) stringResource(R.string.paper_all) else stringResource(R.string.paper_entries,count,source.rows.size)
    val estimate = remember(this, excluded, detail, waves, charts) { estimatedPages() }
    return entries+" · "+step.title+" · "+stringResource(R.string.report_estimate, estimate)
}

@Composable
private fun Option(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = HeartlineTheme.colors.onBackground, modifier = Modifier.weight(1f))
        OneUiSwitch(checked, onChange)
    }
}


internal val LocalPdfAssistants = staticCompositionLocalOf { emptyList<AiTarget>() }
internal val LocalAssistants = staticCompositionLocalOf { emptyList<AiTarget>() }
internal val LocalSending = compositionLocalOf<String?> { null }

@Composable
internal fun AssistantTargets(targets: List<AiTarget>, onAi: (AiTarget) -> Unit, enabled: Boolean = true, asText: Boolean = false) {
    if (targets.isEmpty()) return
    val colors = HeartlineTheme.colors
    val sending = LocalSending.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(if (asText) R.string.ai_get_insight else R.string.ai_explore), style = MaterialTheme.typography.titleSmall, color = colors.onBackground)
        Text(stringResource(if (asText) R.string.ai_text_hint else R.string.paper_ai), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            targets.forEach { target ->
                val source = remember { MutableInteractionSource() }
                Column(Modifier.widthIn(min = 60.dp).pressScale(source,.94f).clickable(
                    interactionSource = source, indication = null, enabled = enabled && sending == null, role = Role.Button,
                    onClickLabel = stringResource(R.string.share_with, target.label),
                ) { onAi(target) }.padding(horizontal = 3.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val shape = RoundedCornerShape(13.dp)
                    Box(Modifier.size(44.dp).depth(shape,Depth.CARD, paper = true).background(Color.White, shape), contentAlignment = Alignment.Center) {
                        val icon = target.icon
                        val logo = aiLogo(target.packageName)
                        if (logo != null) {
                            Image(painterResource(logo), contentDescription = null, modifier = Modifier.size(30.dp))
                        } else if (icon != null) {
                            val bitmap = remember(icon) { icon.toBitmap(144, 144).asImageBitmap() }
                            Image(bitmap, contentDescription = null, modifier = Modifier.size(30.dp).clip(RoundedCornerShape(14.dp)))
                        } else {
                            // Unknown app without an icon: a monogram in the app's colour.
                            val (background, foreground) = monogramColors(target.packageName)
                            Box(Modifier.size(30.dp).clip(RoundedCornerShape(14.dp)).background(background), contentAlignment = Alignment.Center) {
                                Text(target.label.take(1), style = MaterialTheme.typography.titleMedium, color = foreground)
                            }
                        }

                        if (sending == target.packageName) CircularProgressIndicator(Modifier.size(42.dp), color = Color.DarkGray, strokeWidth = 2.dp)
                    }
                    Text(target.label, Modifier.padding(top=4.dp), style = MaterialTheme.typography.labelSmall, color = colors.onBackground)
                }
            }
        }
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
