// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.share

import android.graphics.Bitmap
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.heartline.phone.R
import com.heartline.phone.share.AiTarget
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import com.heartline.phone.ui.theme.HeartlineTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.zip.ZipFile

private data class Page(val image: Bitmap? = null, val text: String = "", val pages: Int = 1)

/** Render only the selected page of the exact file that will be sent. Never load a full raw recording. */
private fun PreparedReport.page(index: Int): Page = when (mime) {
    "application/pdf" -> ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { reader ->
            reader.openPage(index).use { page ->
                val bitmap = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                Page(image = bitmap, pages = reader.pageCount)
            }
        }
    }
    "image/png" -> Page(image = checkNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 2 })))
    "application/zip" -> ZipFile(file).use { archive ->
        val sample = archive.entries().asSequence().take(12).joinToString("\n") { it.name }
        Page(text = sample + if (archive.size() > 12) "\n…" else "")
    }
    else -> file.bufferedReader().use { reader ->
        val buf = CharArray(1_501)
        val count = reader.read(buf).coerceAtLeast(0)
        Page(text = String(buf, 0, count.coerceAtMost(1_500)) + if (count > 1_500) "…" else "")
    }
}

@Composable
internal fun SharePreview(
    report: PreparedReport,
    targets: List<AiTarget>,
    onEdit: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onAi: (AiTarget) -> Unit,
    direct: Boolean = false,
    attachDefault: Boolean = true,
) {
    val colors = HeartlineTheme.colors
    var assistant by rememberSaveable(report.file.path) { mutableStateOf(direct) }
    var consent by rememberSaveable { mutableStateOf(attachDefault) }
    if (assistant) {
        if (!androidx.compose.ui.platform.LocalInspectionMode.current) androidx.activity.compose.BackHandler { assistant = false }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            FilledTonalButton(onClick = { assistant = false }) { Text(stringResource(R.string.review_title)) }
            Text(report.file.name, color = colors.onSurfaceVariant)
            if (!attachDefault) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(consent, { consent = it })
                Text(stringResource(R.string.allow_pdf))
            }
            if (consent) {
                if (targets.isEmpty()) Text(stringResource(R.string.ai_no_pdf))
                AssistantTargets(targets, onAi)
                OutlinedButton(onClick = onShare) { Text(stringResource(R.string.ai_other)) }
            }
        }
        return
    }
    val raw = report.mime !in setOf("image/png", "application/pdf")
    val pages by produceState(0, report) {
        value = try {
            if (report.mime != "application/pdf") 1 else withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(report.file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { it.pageCount }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { -1 }
    }
    val scope = rememberCoroutineScope()
    val reduced = com.heartline.phone.ui.theme.LocalReduceMotion.current
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!direct) FilledTonalButton(onClick = onEdit) { Text(stringResource(R.string.review_back)) }
            Text(report.file.name, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
        }
        if (pages <= 0) {
            if (pages < 0) Text(stringResource(R.string.review_error)) else LinearProgressIndicator()
            return@Column
        }
        val pager = rememberPagerState { pages }
        val ready = remember(report) { androidx.compose.runtime.mutableStateMapOf<Int, Boolean>() }
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), beyondViewportPageCount = 1, pageSpacing = 8.dp) { index ->
            val current by produceState<Page?>(null, report, index) {
                value = try {
                    withContext(Dispatchers.IO) { report.page(index) }.also { ready[index] = true }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) { ready[index] = false; Page(pages = 0) }
            }
            val page = current
            if (page == null) {
                LinearProgressIndicator()
            } else if (page.pages == 0) {
                Text(stringResource(R.string.review_error))
            } else if (raw) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.review_raw_hint), color = colors.statusWarn)
                    Text(stringResource(R.string.review_raw_sample), style = MaterialTheme.typography.titleMedium)
                    Text(page.text)
                }
            } else {
                page.image?.let { bitmap ->
                    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
                    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
                    var size by remember { mutableStateOf(IntSize.Zero) }
                    val transform = rememberTransformableState { zoom, pan, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        val x = size.width * (scale - 1f) / 2f
                        val y = size.height * (scale - 1f) / 2f
                        offset = Offset((offset.x + pan.x).coerceIn(-x, x), (offset.y + pan.y).coerceIn(-y, y))
                    }
                    Image(
                        bitmap.asImageBitmap(),
                        contentDescription = report.summary,
                        modifier = Modifier.fillMaxSize().clipToBounds()
                            .pointerInput(bitmap) {
                                detectTapGestures(onDoubleTap = {
                                    scale = if (scale > 1f) 1f else 2f
                                    offset = Offset.Zero
                                })
                            }.onSizeChanged { size = it }
                            .transformable(transform, canPan = { scale > 1f })
                            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                        contentScale = ContentScale.Fit,
                    )
                }
            }
        }
        if (pages > 1) {
            var jump by rememberSaveable { mutableStateOf(false) }
            val index = pager.currentPage
            fun go(to: Int) {
                scope.launch {
                    if (reduced || kotlin.math.abs(to-index) > 1) pager.scrollToPage(to) else pager.animateScrollToPage(to)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                IconButton(onClick = { go(index-1) }, enabled = index > 0) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.review_previous))
                }
                OutlinedButton(onClick = { jump = true }) { Text(stringResource(R.string.review_page, index + 1, pages)) }
                IconButton(onClick = { go(index+1) }, enabled = index+1 < pages) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.review_next))
                }
            }
            if (jump) {
                var number by rememberSaveable { mutableStateOf("") }
                val next = number.toIntOrNull() ?: 0
                AlertDialog(onDismissRequest = { jump = false }, text = {
                    OutlinedTextField(number, { number = it.filter(Char::isDigit) }, label = { Text("1–"+pages) }, singleLine = true)
                }, confirmButton = {
                    Button(enabled = next in 1..pages, onClick = { jump = false; go(next-1) }) { Text(stringResource(android.R.string.ok)) }
                })
            }
        }
        val enabled = ready[pager.currentPage] == true
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(onClick = onSave, enabled = enabled) { Text(stringResource(R.string.share_save)) }
            if (report.aiText.isNotBlank()) OutlinedButton(onClick = { assistant = true }, enabled = enabled) { Text(stringResource(R.string.result_ai)) }
            Button(onClick = onShare, enabled = enabled) {
                Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
                Text(stringResource(R.string.share_send), Modifier.padding(start = 6.dp))
            }
        }
    }
}
