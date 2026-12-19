// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.share

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.heightIn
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
) {
    val colors = HeartlineTheme.colors
    var index by rememberSaveable(report.file.path) { mutableIntStateOf(0) }
    val raw = report.mime !in setOf("text/plain", "image/png", "application/pdf")
    val current by produceState<Page?>(null, report, index) {
        value = null
        value = if (report.mime == "text/plain") {
            Page(text = report.summary)
        } else {
            try {
                withContext(Dispatchers.IO) { report.page(index) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Page(pages = 0)
            }
        }
    }
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(stringResource(R.string.review_title), style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
        Text(report.file.name, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        TextButton(onClick = onEdit) { Text(stringResource(R.string.review_back)) }
        val page = current
        if (page == null) {
            LinearProgressIndicator()
            return@Column
        }
        if (page.pages == 0) {
            Text(stringResource(R.string.review_error), color = colors.statusAlert)
            return@Column
        }
        if (raw) {
            Text(stringResource(R.string.review_raw_hint), color = colors.onBackground)
            Text(stringResource(R.string.review_raw_sample), style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
        }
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
                modifier = Modifier.fillMaxWidth().clipToBounds().onSizeChanged { size = it }
                    .transformable(transform, canPan = { scale > 1f })
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                contentScale = ContentScale.FillWidth,
            )
        }
        if (page.pages > 1) {
            Text(stringResource(R.string.review_page, index + 1, page.pages), color = colors.onBackground)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { index-- }, enabled = index > 0) { Text(stringResource(R.string.review_previous)) }
                TextButton(onClick = { index++ }, enabled = index + 1 < page.pages) { Text(stringResource(R.string.review_next)) }
            }
        }
        if (page.text.isNotEmpty()) {
            page.text.chunked(2_000).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onBackground) }
        }
        if (report.mime == "text/plain") {
            val context = androidx.compose.ui.platform.LocalContext.current
            var copied by remember(report) { mutableStateOf(false) }
            TextButton(onClick = {
                val clip = android.content.ClipData.newPlainText(report.file.name, report.summary)
                if (android.os.Build.VERSION.SDK_INT >= 33) clip.description.extras = android.os.PersistableBundle().apply {
                    putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
                context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
                copied = true
            }) { Text(stringResource(if (copied) R.string.guide_copied else R.string.guide_copy)) }
        }
        HorizontalDivider(color = colors.divider)
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onSave, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.share_save), color = colors.onSurfaceVariant)
            }
            TextButton(onClick = onShare, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.Share, null, Modifier.size(18.dp), tint = colors.onBackground)
                Text(stringResource(R.string.share_send), Modifier.padding(start = 8.dp), color = colors.onBackground)
            }
        }
        AssistantTargets(targets, onAi)
    }
}
