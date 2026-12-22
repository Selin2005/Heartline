// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.share

import androidx.compose.ui.graphics.toArgb
import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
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
    val destination: AiTarget? = null,
    val readingText: String? = null,
    val assessment: String? = null,
) {
    internal val preferenceKey get() = if (kind == "AfterGettingUp") kind else metric?.name ?: kind
}

class ShareViewModel(private val settings: SettingsRepository, profiles: ProfileRepository) : ViewModel() {
    val sharing: StateFlow<SettingsRepository.SharingPrefs> = settings.sharing.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsRepository.SharingPrefs(aiEnabled = false))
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
        error = null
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

    internal var error by mutableStateOf<Int?>(null)
        private set
    private var creation: kotlinx.coroutines.Job? = null

    internal fun cancelCreation() {
        creation?.cancel()
    }

    internal fun prepare(context: Context, choice: ShareSelection, format: ShareFormat) {
        if (busy || preview != null) return
        val req = request ?: return
        val person = profile.value?.reportName(sharing.value.reportName)?.takeIf { choice.includeName && !format.raw }
        val subject = profile.value?.takeIf { choice.includeAge && !format.raw }
        val prompt = com.heartline.phone.share.HealthPromptBuilder.build(req, sharing.value)
        val fileName = FileNames.sanitize(choice.fileName, format.extension, FileNames.default(req.kind, null, started))
        busy = true
        error = null
        var pending: File? = null
        creation = viewModelScope.launch {
            try {
                preview = withContext(Dispatchers.IO) {
                    val raw = format.raw
                    val age = subject?.age()?.let { context.resources.getQuantityString(R.plurals.profile_age, it, it) }
                    val identity = listOfNotNull(person, age).joinToString(", ").ifBlank { null }
                    val summary = if (raw) "" else req.text("", identity).trim()
                    val aiText = if (!raw && (req.readingText != null || format.extension == "pdf") && req.allowAi) prompt else ""
                    // A previous URI grant must never confer access to a later file with the same name.
                    val unique = "${UUID.randomUUID()}.${format.extension}"
                    val temp = format.build(unique, person, subject)
                    pending = temp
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
                    pending = file
                    if (!raw && req.destination == null) context.getSharedPreferences("share_formats", Context.MODE_PRIVATE)
                        .edit().putString(req.preferenceKey, format.extension).apply()
                    PreparedReport(file, format.mime, summary, aiText)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = if (e is NoData) R.string.review_no_data else R.string.review_error
                if (req.destination != null) context.feedback(requireNotNull(error))
            } finally {
                if (preview == null) {
                    pending?.delete()
                    if (req.destination != null) close()
                }
                creation = null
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
fun rememberShareSheet(vm: ShareViewModel = koinViewModel(), assistants: List<AiTarget> = emptyList()): (ShareRequest) -> Unit {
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
            file == null || file != vm.preview?.file || !file.isFile || uri == null -> context.feedback(R.string.review_save_error)
            else -> vm.save(app, uri, file)
        }
    }
    var lastSent by remember { mutableStateOf<Long?>(null) }
    fun readyToSend(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastSent?.let { now - it < 850L } == true) return false
        lastSent = now
        return true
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
        var editSettings by rememberSaveable { mutableStateOf(false) }
        val destination = request.destination
        val asText = request.readingText != null
        val targets = assistants.filter { prefs.aiEnabled && if (asText) it.acceptsText else prefs.attachPdf && it.acceptsPdf }
        fun sendText(target: AiTarget) {
            if (target !in targets || !request.allowAi || !readyToSend()) return
            val message = com.heartline.phone.share.HealthPromptBuilder.build(request, prefs)
            launch { context.startActivity(AiShare.intent(context, target, message, null)) }
        }
        fun handOff(target: AiTarget, report: PreparedReport) {
            if (vm.busy || pendingPath != null || vm.preview !== report || target !in targets) return
            if (asText) return sendText(target)
            if (!report.file.isFile) {
                vm.edit()
                context.feedback(R.string.review_no_data)
                return
            }
            if (!readyToSend()) return
            launch {
                check(target.acceptsPdf && report.mime == "application/pdf" && report.aiText.isNotBlank())
                context.startActivity(AiShare.intent(context, target, report.aiText, report.file, report.mime))
                vm.shared()
            }
        }
        if (destination != null) {
            androidx.activity.compose.BackHandler {
                if (vm.busy) vm.cancelCreation() else vm.close()
            }
            androidx.compose.runtime.LaunchedEffect(request, preview, vm.busy) {
                if (vm.busy || vm.request !== request) return@LaunchedEffect
                if (asText) {
                    sendText(destination)
                    vm.close()
                } else if (destination !in targets || !request.allowAi) {
                    vm.close()
                } else if (preview == null) {
                    vm.prepare(app, ShareSelection(0, FileNames.default(request.kind, null, vm.started), false, false), formats.first { it.extension == "pdf" })
                } else {
                    handOff(destination, preview)
                    vm.close()
                }
            }
            return@let
        }
        fun back() {
            if (pendingPath != null) return
            when {
                vm.busy -> vm.cancelCreation()
                preview == null -> vm.close()
                else -> { editSettings = false; vm.edit() }
            }
        }
        val optionsState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                if (preview == null) {
                    optionsState.SaveableStateProvider("options") {
                        ShareSheetContent(
                            title = request.title, subtitle = request.subtitle, initialFormat = preferred,
                            editor = request.editor, trend = request.trend, creating = vm.busy, error = vm.error,
                            editSettings = editSettings, dismiss = { vm.close() }, cancel = vm::cancelCreation,
                            defaultName = FileNames.default(request.kind, null, vm.started),
                            personalName = FileNames.default(request.kind, person, vm.started),
                            person = person, age = profile?.age(),
                            formats = formats.map { FormatOption(context.getString(it.label), it.extension, it.raw) },
                            onReview = { vm.prepare(app, it, formats[it.index]) },
                        )
                    }
                } else {
                    Surface(color = colors.background, contentColor = colors.onBackground) {
                        SharePreview(
                            report = preview, title = request.title, subtitle = request.subtitle,
                            targets = if (preview.aiText.isBlank()) emptyList() else targets, asText = asText,
                            onEdit = { if (!vm.busy) { editSettings = true; vm.edit() } },
                            onBack = ::back,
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
                                if (!preview.file.isFile) {
                                    vm.edit()
                                    context.feedback(R.string.review_no_data)
                                    return@launch
                                }
                                context.startActivity(preview.intent(context))
                                vm.shared()
                            }
                        },
                            onAi = { handOff(it, preview) },
                        )
                    }
                    if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
    }
    return vm::open
}
