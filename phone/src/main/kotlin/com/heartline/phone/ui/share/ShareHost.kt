// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.share

import androidx.compose.ui.graphics.toArgb
import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Surface
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.saveable.rememberSaveable
import com.heartline.phone.ui.history.summaryPdf
import kotlinx.coroutines.CancellationException
import java.time.LocalDateTime
import java.util.UUID
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.heartline.phone.R
import com.heartline.phone.data.ProfileRepository
import com.heartline.phone.data.SettingsRepository
import com.heartline.phone.share.AiShare
import com.heartline.phone.share.AiTarget
import com.heartline.phone.share.FileNames
import com.heartline.phone.share.ResultSummary
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.profile.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import java.io.File

/** One file a screen can produce, built on demand under the chosen name. */
data class ShareFormat(
    val extension: String,
    val mime: String,
    @param:StringRes val label: Int,
    /** Writes the file; [name] is the name to print (the user's Settings choice) or null. */
    val build: suspend (fileName: String, name: String?, profile: UserProfile?) -> File,
)

/** What one screen can share: files in one or more formats (optional) and a text summary. */
data class ShareRequest(
    /** "ECG", "BloodPressure"… used in the default file name. */
    val kind: String,
    val formats: List<ShareFormat> = emptyList(),
    /** The summary for AI apps: prompt + values; name included only when allowed. */
    val text: (prompt: String, person: String?) -> String,
    /** Offer AI apps (not for raw data exports). */
    val allowAi: Boolean = true,
    val title: String = kind,
    val subtitle: String = "",
    val metric: com.heartline.shared.model.Metric? = com.heartline.shared.model.Metric.entries.find { it.name == kind },
    val trend: ExportTrend? = null,
    val editor: com.heartline.phone.ui.history.ReportEditor? = null,
    val askDirectly: Boolean = false,
) {
    internal val preferenceKey get() = if (kind == "AfterGettingUp") kind else metric?.name ?: kind
}

class ShareViewModel(private val settings: SettingsRepository, profiles: ProfileRepository) : ViewModel() {
    val sharing: StateFlow<SettingsRepository.SharingPrefs> = settings.sharing.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.SharingPrefs())
    val profile: StateFlow<UserProfile?> = profiles.profile.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // Keep the choices and one immutable preview during rotation and while Android picks a folder.
    internal var request by mutableStateOf<ShareRequest?>(null)
        private set
    internal var preview by mutableStateOf<PreparedReport?>(null)
        private set
    internal var busy by mutableStateOf(false)
        private set
    internal var started = LocalDateTime.now()
        private set

    internal fun open(value: ShareRequest) {
        if (busy || request != null) return
        started = LocalDateTime.now()
        request = value
    }

    // A receiving app can still be reading the granted URI after the chooser returns.
    private var handedOff = false

    internal fun shared() {
        handedOff = true
    }

    internal fun edit() {
        if (!handedOff) preview?.file?.delete()
        handedOff = false
        preview = null
    }

    internal fun close() {
        edit()
        request = null
    }

    internal fun prepare(context: Context, choice: ShareSelection, format: ShareFormat) {
        if (busy || preview != null) return
        val req = request ?: return
        val person = profile.value?.reportName(sharing.value.reportName)?.takeIf { choice.includeName && !format.raw }
        val subject = profile.value?.takeIf { choice.includeAge && !format.raw }
        val prompt = ResultSummary.prompt(context.resources, sharing.value.prompt)
        val fileName = FileNames.sanitize(choice.fileName, format.extension, FileNames.default(req.kind, null, started))
        busy = true
        viewModelScope.launch {
            try {
                preview = withContext(Dispatchers.IO) {
                    val raw = format.raw
                    val age = subject?.age()?.let { context.resources.getQuantityString(R.plurals.profile_age, it, it) }
                    val identity = listOfNotNull(person, age).joinToString(", ").ifBlank { null }
                    val summary = if (raw) "" else req.text("", identity).trim()
                    val aiText = if (format.extension == "pdf" && req.allowAi) prompt else ""
                    // A previous URI grant must never confer access to a later file with the same name.
                    val unique = "${UUID.randomUUID()}.${format.extension}"
                    val temp = format.build(unique, person, subject)
                    if (temp.length() == 0L || (format.extension == "json" && temp.length() == 2L && temp.readText() == "{}")) {
                        temp.delete()
                        throw NoData()
                    }
                    val dir = File(temp.parentFile, "review-${UUID.randomUUID()}")
                    val file = File(dir, fileName)
                    try {
                        check(dir.mkdir() && temp.renameTo(file))
                    } finally {
                        temp.delete()
                    }
                    if (!raw && !req.askDirectly) context.getSharedPreferences("share_formats", Context.MODE_PRIVATE)
                        .edit().putString(req.preferenceKey, format.extension).apply()
                    PreparedReport(file, format.mime, summary, aiText)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.feedback(if (e is NoData) R.string.review_no_data else R.string.review_error)
            } finally {
                busy = false
            }
        }
    }

    internal fun save(context: Context, uri: Uri, file: File) {
        if (busy || preview?.file != file) return
        busy = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    file.inputStream().use { input ->
                        val output = checkNotNull(context.contentResolver.openOutputStream(uri))
                        output.use { check(input.copyTo(it) == file.length()) }
                    }
                }
                close()
                context.feedback(R.string.share_saved)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                context.feedback(R.string.review_save_error)
            } finally {
                busy = false
            }
        }
    }

    private class NoData : Exception()
}

private fun Context.feedback(@StringRes message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

private val ShareFormat.raw get() = extension !in setOf("pdf", "png")

internal data class PreparedReport(val file: File, val mime: String, val summary: String, val aiText: String) {
    fun intent(context: Context): Intent {
        val intent = Intent(Intent.ACTION_SEND).setType(mime)
        val uri = AiShare.uriFor(context, file)
        intent.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = android.content.ClipData.newRawUri(file.name, uri)
        return Intent.createChooser(intent, context.getString(R.string.share_via))
    }
}

internal fun List<ShareFormat>.preferredIndex(extension: String?) =
    indexOfFirst { !it.raw && it.extension == extension }.coerceAtLeast(0)

/** Put human-readable formats first. Sensitive machine exports are always separately labelled. */
internal fun ShareRequest.options(context: Context, accent: Int = android.graphics.Color.WHITE): List<ShareFormat> {
    if (!allowAi) return formats
    val offered = formats.filterNot { it.extension == "txt" }.toMutableList()
    if (offered.none { it.extension == "pdf" }) offered.add(0, summaryPdf(context, title, text("", null).trim(), trend))
    if (kind == "Overview" || kind == "AfterGettingUp") return offered.filter { it.extension == "pdf" }
    fun body(name: String?, profile: UserProfile?): String {
        val age = profile?.age()?.let { context.resources.getQuantityString(R.plurals.profile_age, it, it) }
        return text("", listOfNotNull(name, age).joinToString(", ").ifBlank { null }).trim()
    }
    if (offered.none { it.extension == "png" }) {
        offered += ShareFormat("png", "image/png", R.string.share_format_image) { filename, name, profile ->
            File(File(context.cacheDir, "reports").apply { mkdirs() }, filename).also { file ->
                val full = body(name, profile)
                val excerpt = full.lineSequence().take(64).joinToString("\n").take(2200)
                val imageText = if (excerpt == full) full else {
                    val completeLines = if (full.getOrNull(excerpt.length) == '\n') excerpt else excerpt.substringBeforeLast('\n', "")
                    "$completeLines\n\n${context.getString(R.string.result_excerpt)}\n${context.getString(R.string.not_a_diagnosis)}"
                }
                resultImage(file, title, imageText, accent, trend)
            }
        }
    }
    return offered.sortedBy { it.raw }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberShareSheet(vm: ShareViewModel = koinViewModel()): (ShareRequest) -> Unit {
    val context = LocalContext.current
    val app = context.applicationContext
    val profile by vm.profile.collectAsStateWithLifecycle()
    val prefs by vm.sharing.collectAsStateWithLifecycle()
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val file = pendingPath?.let { File(it) }
        val uri = result.data?.data
        pendingPath = null
        when {
            result.resultCode != Activity.RESULT_OK -> context.feedback(R.string.review_cancelled)
            file == null || uri == null -> context.feedback(R.string.review_save_error)
            else -> vm.save(app, uri, file)
        }
    }
    fun launch(action: () -> Unit) {
        try {
            action()
        } catch (_: Exception) {
            pendingPath = null
            context.feedback(R.string.review_open_error)
        }
    }
    vm.request?.let { request ->
        val colors = HeartlineTheme.colors
        val accent = request.metric?.let(colors::metric) ?: colors.primary
        val formats = remember(request, accent) { request.options(app, accent.toArgb()) }
        val preferred = remember(request) {
            formats.preferredIndex(app.getSharedPreferences("share_formats", Context.MODE_PRIVATE).getString(request.preferenceKey, null))
        }
        val preview = vm.preview
        val person = profile?.reportName(prefs.reportName)
        var pendingAi by remember { mutableStateOf<AiTarget?>(null) }
        val optionsState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        var direct by rememberSaveable { mutableStateOf(request.askDirectly) }
        androidx.compose.runtime.LaunchedEffect(request) {
            if (direct && preview == null && !vm.busy) {
                direct = false
                val pdf = formats.first { it.extension == "pdf" }
                vm.prepare(app, ShareSelection(0, FileNames.default(request.kind, null, vm.started), false, false), pdf)
            }
        }
        fun back() {
            if (!vm.busy && pendingPath == null) {
                if (preview == null || request.askDirectly) vm.close() else vm.edit()
            }
        }
        Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                if (preview == null) Spacer(Modifier.fillMaxWidth().fillMaxHeight(0.22f).align(androidx.compose.ui.Alignment.TopCenter).clickable(onClick = ::back))
                Surface(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(if (preview == null) 0.78f else 1f),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(if (preview == null) 26.dp else 0.dp),
                    color = colors.surface,
                    contentColor = colors.onBackground,
                ) {
                    when {
                        vm.busy || direct -> Box(contentAlignment = androidx.compose.ui.Alignment.Center) { LinearProgressIndicator() }
                        preview == null -> optionsState.SaveableStateProvider("options") {
                            ShareSheetContent(
                                title = request.title,
                                subtitle = request.subtitle,
                                accent = accent,
                                initialFormat = preferred,
                                editor = request.editor,
                                defaultName = FileNames.default(request.kind, null, vm.started),
                                personalName = FileNames.default(request.kind, person, vm.started),
                                person = person,
                                age = profile?.age(),
                                formats = formats.map { FormatOption(context.getString(it.label), it.extension, it.raw) },
                                onReview = { vm.prepare(app, it, formats[it.index]) },
                            )
                        }
                        else -> {
                            val targets = remember(preview, prefs.attachPdf) {
                                if (preview.aiText.isBlank() || preview.aiText.length > 100_000) emptyList()
                                else AiShare.available(context).filter { it.acceptsPdf }
                            }
                            SharePreview(
                                report = preview,
                                targets = targets,
                                onEdit = ::back,
                                direct = request.askDirectly,
                                attachDefault = prefs.attachPdf,
                                onSave = saveAction@{
                                    if (pendingPath != null || vm.busy || vm.preview !== preview) return@saveAction
                                    launch {
                                        pendingPath = preview.file.absolutePath
                                        save.launch(
                                            Intent(Intent.ACTION_CREATE_DOCUMENT)
                                                .addCategory(Intent.CATEGORY_OPENABLE)
                                                .setType(preview.mime)
                                                .putExtra(Intent.EXTRA_TITLE, preview.file.name),
                                        )
                                    }
                                },
                                onShare = shareAction@{
                                    if (pendingPath != null || vm.busy || vm.preview !== preview) return@shareAction
                                    launch {
                                        context.startActivity(preview.intent(context))
                                        vm.shared()
                                    }
                                },
                                onAi = { pendingAi = it },
                            )
                            pendingAi?.let { target ->
                                val attached = target.acceptsPdf
                                AiConsentDialog(
                                    target.label,
                                    preview.aiText,
                                    attached,
                                    onConfirm = confirm@{ message ->
                                        if (pendingAi == null || vm.busy || vm.preview !== preview) return@confirm
                                        pendingAi = null
                                        launch {
                                            val file = preview.file.takeIf { attached }
                                            context.startActivity(AiShare.intent(context, target, message, file, preview.mime))
                                            vm.shared()
                                        }
                                    },
                                    onDismiss = { pendingAi = null },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    return vm::open
}
