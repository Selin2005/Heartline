// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.share

import android.graphics.Bitmap
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.heartline.phone.ui.theme.*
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

private class Document(private val renderer: PdfRenderer) {
    val count = renderer.pageCount

    @Synchronized fun render(index: Int, pixels: Int): Page = renderer.openPage(index).use { page ->
        val ratio = page.height.toFloat() / page.width
        val width = pixels.coerceIn(1, minOf(2048, kotlin.math.sqrt(4800000f / ratio).toInt()))
        val bitmap = Bitmap.createBitmap(width, (width * ratio).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        Page(image = bitmap, pages = count)
    }

    @Synchronized fun close() = renderer.close()
}

private fun PreparedReport.sample(): Page = when (mime) {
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
    asText: Boolean = false,
    title: String = report.file.nameWithoutExtension,
    subtitle: String = "",
    onBack: () -> Unit = onEdit,
) {
    val colors = HeartlineTheme.colors
    val reduced = LocalReduceMotion.current
    val pdf = report.mime == "application/pdf"
    val raw = !pdf && report.mime != "image/png"
    var focus by rememberSaveable(report.file.path) { mutableStateOf(false) }
    var failed by remember(report) { mutableStateOf(false) }
    var document by remember(report) { mutableStateOf<Document?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(report, retry) {
        if (!pdf) return@LaunchedEffect
        failed = false
        var opened: Document? = null
        try {
            withContext(Dispatchers.IO) {
                val fd = ParcelFileDescriptor.open(report.file, ParcelFileDescriptor.MODE_READ_ONLY)
                try { opened = Document(PdfRenderer(fd)) } catch (e: Exception) { fd.close(); throw e }
            }
            document = opened
            kotlinx.coroutines.awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { opened?.close() }
        }
    }
    val pages = if (pdf) document?.count ?: 0 else 1
    val duration = if (reduced) 0 else 180
    val enabledPages = remember(report) { mutableStateMapOf<Int,Boolean>() }
    val pager = rememberPagerState { pages.coerceAtLeast(1) }
    var zoomed by remember { mutableStateOf<Int?>(null) }
    val index = pager.currentPage
    fun go(page: Int) {
        zoomed = null
        scope.launch {
            if (reduced || kotlin.math.abs(page-index)>1) pager.scrollToPage(page)
            else pager.animateScrollToPage(page, animationSpec = tween(220))
        }
    }
    androidx.activity.compose.BackHandler {
        when {
            zoomed != null -> zoomed = null
            focus -> focus = false
            else -> onBack()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(if (colors.isDark) Color.Black else Color(0xFFF5F5F5))) {
        val landscape = maxWidth > maxHeight
        val tiny = maxHeight < 610.dp || LocalDensity.current.fontScale > 1.4f
        val side = if (landscape && !focus) minOf(240.dp,maxWidth*.39f) else 0.dp
        Column(Modifier.fillMaxSize().padding(end = side)) {
            AnimatedVisibility(!focus, enter = expandVertically(tween(duration))+fadeIn(tween(duration)), exit = shrinkVertically(tween(duration))+fadeOut(tween(duration))) {
                PreviewHeader(title, subtitle, tiny, onBack, onEdit)
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val pixels = with(LocalDensity.current) { maxWidth.roundToPx() }
                when {
                    failed -> Button(onClick = { retry++ }) { Text(stringResource(R.string.updates_retry)) }
                    pages == 0 -> CircularProgressIndicator()
                    else -> HorizontalPager(
                        pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, pageSpacing = 8.dp,
                        userScrollEnabled = zoomed == null,
                    ) { pageIndex ->
                        val zoom = zoomed == pageIndex
                        var generation by remember { mutableIntStateOf(0) }
                        val current by produceState<Page?>(null, report, document, pageIndex, pixels, zoom, generation) {
                            try {
                                val result = withContext(Dispatchers.IO) {
                                    if (pdf) requireNotNull(document).render(pageIndex, if (zoom) pixels*2 else pixels)
                                    else report.sample()
                                }
                                value = result
                                enabledPages[pageIndex] = true
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                if (value == null || value?.pages == 0) {
                                    value = Page(pages = 0)
                                    enabledPages[pageIndex] = false
                                }
                            }
                        }
                        val page = current
                        Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
                            if (page == null) {
                                Box(Modifier.fillMaxSize().padding(16.dp).aspectRatio(595f/842).background(Color.White), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = Color.DarkGray)
                                }
                            } else if (page.pages == 0) {
                                Button(onClick = { generation++ }) { Text(stringResource(R.string.updates_retry)) }
                            } else if (raw) {
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                                    Text(stringResource(R.string.review_raw_hint), color = colors.statusWarn)
                                    Text(stringResource(R.string.review_raw_sample), style = MaterialTheme.typography.titleMedium)
                                    Text(page.text)
                                }
                            } else page.image?.let { bitmap ->
                                Paper(bitmap, report.summary, zoom, { zoomed = if (it) pageIndex else null }, { focus = !focus })
                            }
                        }
                    }
                }
            }
            if (focus && pages > 1) Text(((index+1).toString()+" / "+pages), Modifier.align(Alignment.CenterHorizontally).padding(6.dp),style = MaterialTheme.typography.bodySmall)
            AnimatedVisibility(!focus && !landscape, enter = expandVertically(tween(duration))+fadeIn(tween(duration)), exit = shrinkVertically(tween(duration))+fadeOut(tween(duration))) {
                PreviewTools(index,pages,targets,enabledPages[index] == true,::go,onAi,onSave,onShare,tiny,asText)
            }
        }
        if (landscape && !focus) Box(Modifier.width(side).align(Alignment.CenterEnd).verticalScroll(rememberScrollState())) {
            PreviewTools(index,pages,targets,enabledPages[index] == true,::go,onAi,onSave,onShare,true,asText)
        }
    }
}

@Composable
internal fun Paper(bitmap: Bitmap, description: String, zoom: Boolean, changeZoom: (Boolean) -> Unit, focus: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(zoom) { if (!zoom) { scale = 1f; offset = Offset.Zero } }
    val transform = rememberTransformableState { _, factor, pan, _ ->
        scale = (scale*factor).coerceIn(1f, 5f)
        changeZoom(scale > 1f)
        val x = size.width*(scale-1f)/2f
        val y = size.height*(scale-1f)/2f
        offset = Offset((offset.x+pan.x).coerceIn(-x,x),(offset.y+pan.y).coerceIn(-y,y))
    }
    val shape = RoundedCornerShape(5.dp)
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp,vertical = 8.dp), contentAlignment = Alignment.Center) {
        val ratio = bitmap.width.toFloat()/bitmap.height
        val width = minOf(maxWidth,maxHeight*ratio)
        Image(bitmap.asImageBitmap(), description, Modifier.width(width).aspectRatio(ratio)
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }
            .depth(shape,Depth.PAPER, paper = true).clip(shape).onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { focus() }, onDoubleTap = {
                    scale = if (scale > 1f) 1f else 2f
                    offset = Offset.Zero
                    changeZoom(scale > 1f)
                })
            }.transformable(transform, canPan = { scale > 1f }), contentScale = ContentScale.Fit)
    }
}

@Composable
internal fun PreviewTools(
    index: Int, pages: Int, targets: List<AiTarget>, enabled: Boolean, go: (Int) -> Unit,
    onAi: (AiTarget) -> Unit, onSave: () -> Unit, onShare: () -> Unit, tiny: Boolean, asText: Boolean = false,
) {
    val colors = HeartlineTheme.colors
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (pages > 1) {
            var jump by rememberSaveable { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { go(index-1) }, enabled = index > 0) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.review_previous))
                }
                TextButton(onClick = { jump = true }) {
                    Text(((index+1).toString()+" / "+pages), style = MaterialTheme.typography.bodyMedium, color = colors.onBackground)
                }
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
        Box(Modifier.padding(horizontal = 12.dp)) { AssistantTargets(targets, onAi, enabled, asText) }
        val shape = RoundedCornerShape(30.dp)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).height(60.dp)
            .depth(shape, Depth.BAR).clip(shape).background(colors.surface), verticalAlignment = Alignment.CenterVertically) {
            listOf(R.string.action_save to onSave, R.string.paper_share to onShare).forEachIndexed { i, (label, action) ->
                if (i == 1) VerticalDivider(Modifier.height(22.dp),color = colors.divider)
                val interaction = remember { MutableInteractionSource() }
                Row(Modifier.weight(1f).fillMaxHeight().pressScale(interaction)
                    .clickable(interaction, ripple(), enabled = enabled, role = Role.Button, onClick = action),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (i == 0) Icons.Rounded.Download else Icons.Rounded.Share, if (tiny) stringResource(label) else null, Modifier.size(21.dp))
                    if (!tiny) Text(stringResource(label), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun PreviewHeader(title: String, subtitle: String, tiny: Boolean, onBack: () -> Unit, onEdit: () -> Unit) {
    val colors = HeartlineTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        FloatingIconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
        Column(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank() && !tiny) Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
        }
        FloatingIconButton(onEdit) { Icon(Icons.Rounded.Tune, stringResource(R.string.review_back)) }
    }
}
