// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.emergency

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.telephony.PhoneNumberUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.School
import com.heartline.phone.ui.components.CardRow
import com.heartline.phone.ui.components.IconBadge
import com.heartline.phone.ui.components.RoundedCard
import com.heartline.phone.ui.onboarding.Illustration
import com.heartline.phone.ui.onboarding.Scene
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.heartline.phone.BuildConfig
import com.heartline.phone.ui.components.PillButton
import com.heartline.phone.ui.components.TonalPillButton
import com.heartline.phone.ui.theme.AppTheme
import com.heartline.phone.ui.theme.HeartlineTheme
import java.text.DateFormat
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class EmergencyActivity : ComponentActivity() {
    private val center: EmergencyCenter by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            AppTheme { EmergencyScreen(center, intent.getBooleanExtra("history", false), intent.getStringExtra("event"), ::finish) }
        }
    }
}

@Composable
private fun Panel(body: @Composable ColumnScope.() -> Unit) {
    val c = HeartlineTheme.colors
    Surface(
        Modifier.fillMaxWidth(),
        RoundedCornerShape(24.dp),
        color = c.surface,
        contentColor = c.onBackground,
        shadowElevation = if (c.isDark) 0.dp else 3.dp,
    ) {
        Column(
            Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = body,
        )
    }
}

@Composable
private fun Option(label: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { change(!on) }.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Checkbox(on, { change(it) })
    }
}

@Composable
private fun Heading(label: String) = Text(label, style = MaterialTheme.typography.titleMedium)

@Composable
private fun Entry(title: String, value: String, update: (String) -> Unit) {
    OutlinedTextField(
        value,
        { update(it.take(160)) },
        Modifier.fillMaxWidth(),
        label = { Text(title) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
    )
}

@Composable
private fun FieldsEditor(f: Fields, persian: Boolean, change: (Fields) -> Unit) {
    val context = LocalContext.current
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    fun location(next: Fields) {
        if (next.needsLocation && !context.allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            grant.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
            )
        }
        change(next)
    }
    Panel {
        Heading("What can this person see?")
        Text("Selected details may reveal health information. SMS is not end-to-end encrypted.")
        Option("Preferred name", f.name) { change(f.copy(name = it)) }
        Option("Age", f.age) { change(f.copy(age = it)) }
        Option("Date and time", f.time) { change(f.copy(time = it)) }
        Option("Alert type", f.type) { change(f.copy(type = it)) }
        Option("Measurement value", f.value) { change(f.copy(value = it)) }
        Option("Heartline assessment", f.assessment) { change(f.copy(assessment = it)) }
        Text("Location is requested only for help. If unavailable, the message goes without it.")
        Option("Coordinates", f.location) { location(f.copy(location = it)) }
        Option("Map link", f.link) { location(f.copy(link = it)) }
        Entry("Personal note (optional)", f.note) { change(f.copy(note = it)) }
    }
    Panel {
        Heading("Sample message")
        val sample =
            message(
                Contact(persian = persian),
                f,
                listOf(Signal(Trigger.HIGH, "142 bpm")),
                System.currentTimeMillis(),
                "Alex",
                32,
                Point("0.0,0.0", System.currentTimeMillis(), 50),
            )
        Text(sample)
        val parts = remember(sample) { smsParts(sample).size }
        Text("About $parts SMS parts · Carrier charges may apply")
    }
}

private val contactSaver = Saver<Contact, String>(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString<Contact>(it) },
)

internal fun normalizeDigits(value: String) =
    value.filterNot { it in "\u200e\u200f\u202a\u202b\u202c\u2066\u2067\u2068\u2069" }
        .map { it.digitToIntOrNull()?.digitToChar() ?: if (it.isWhitespace()) ' ' else it }.joinToString("")

@Composable
private fun EditContact(person: Contact, p: Protection, done: (Protection) -> Unit) {
    val ctx = LocalContext.current
    var a by rememberSaveable(person.id, stateSaver = contactSaver) { mutableStateOf(person) }
    var pickerError by remember { mutableStateOf(false) }
    var region by rememberSaveable { mutableStateOf(java.util.Locale.getDefault().country) }
    var consent by rememberSaveable(person.id) { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result
            ->
            if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
            result.data?.data?.let { uri ->
                pickerError = true
                runCatching {
                    ctx.contentResolver
                        .query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)
                        ?.use {
                            if (it.moveToFirst()) {
                                val picked = normalizeDigits(it.getString(1).orEmpty())
                                if (picked.isNotBlank()) {
                                    consent = false
                                    a = a.copy(name = it.getString(0).orEmpty(), number = picked)
                                    pickerError = false
                                }
                            }
                        }
                }.onFailure {
                    com.heartline.datalayer.diag.HLog.w("Heartline/Emergency", "Contact picker failed: ${it.javaClass.simpleName}")
                }
            }
        }
    val digits = normalizeDigits(a.number).trim().removePrefix("tel:").let { if (it.startsWith("00")) "+" + it.drop(2) else it }
    val number = if (digits.startsWith("+")) PhoneNumberUtils.normalizeNumber(digits)
        else runCatching { PhoneNumberUtils.formatNumberToE164(digits, region) }.getOrNull().orEmpty()
    val rawValid = digits.matches(Regex("[+]?[0-9 ()-]+"))
    val duplicate = p.contacts.any { it.id != a.id && it.number == number }
    val valid =
        rawValid &&
            number.matches(Regex("[+][1-9][0-9]{7,14}")) &&
            (!number.startsWith("+98") || number.matches(Regex("[+]989[0-9]{9}"))) &&
            !number.startsWith("+1900") &&
            !number.startsWith("+449") &&
            !number.startsWith("+979") &&
            !duplicate
    Panel {
        TonalPillButton(
            "Choose from contacts",
            { runCatching { pick.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)) }.onFailure { pickerError = true } },
        )
        if (pickerError) Text("Could not read this contact. Enter the details below.")
        Entry("Name", a.name) { a = a.copy(name = it) }
        Entry("Number with country code", a.number) {
            consent = false
            a =
                a.copy(
                    number =
                        it.map { ch -> ch.digitToIntOrNull()?.digitToChar() ?: ch }.joinToString("")
                )
        }
        if (!digits.startsWith("+") && digits.isNotBlank()) {
            Entry("Country code (IR, US, GB…)", region) {
                consent = false
                region = it.uppercase(java.util.Locale.ROOT).filter(Char::isLetter).take(2)
            }
            if (valid) Text("SMS destination · $number")
        }
        if (!valid && a.number.isNotBlank())
            Text(if (duplicate) "This number is already listed." else "Check the country code and number. For Iran, use +98 followed by the number without the leading zero.")
        Entry("Relationship (optional)", a.relation) { a = a.copy(relation = it) }
        Option("Active", a.active) { a = a.copy(active = it) }
        Option("پیام فارسی", a.persian) { a = a.copy(persian = it) }
        Option("Use shared message settings", a.fields == null) {
            a = a.copy(fields = if (it) null else p.defaults)
        }
    }
    a.fields?.let { FieldsEditor(it, a.persian) { x -> a = a.copy(fields = x) } }
    Option("This person agreed to receive my alerts", consent) { consent = it }
    when {
        a.name.isBlank() -> Text("Enter a name to save this contact.")
        a.number.isBlank() -> Text("Enter a mobile number or choose a contact.")
        valid && !consent -> Text("Confirm their agreement before saving.")
    }
    val others = p.contacts.filterNot { it.id == person.id }
    PillButton(
        "Save contact",
        { done(p.copy(contacts = others + a.copy(number = number, name = a.name.trim()))) },
        enabled = valid && consent && a.name.isNotBlank(),
    )
    if (person in p.contacts) {
        TonalPillButton(
            if (deleting) "Confirm removal" else "Remove contact",
            { if (deleting) done(p.copy(contacts = others)) else deleting = true },
        )
    }
}

@Composable
internal fun ActivityLog(
    events: List<Episode>,
    receipts: List<Receipt>,
    p: Protection,
    select: (Episode) -> Unit,
) {
    if (events.isEmpty()) Text("No emergency alerts in this period.")
    for (e in events) {
        Panel {
            Heading(e.items().joinToString { it.kind.label + " " + it.value }.ifBlank { "Details unavailable" })
            Text(DateFormat.getDateTimeInstance().format(java.util.Date(e.at)))
            Text("${e.origin} · ${e.phase}", color = when (e.phase) {
                "Failed", "Partial", "Unknown", "Manual only", "Expired" -> HeartlineTheme.colors.statusWarn
                "Delivered" -> HeartlineTheme.colors.statusNormal
                else -> HeartlineTheme.colors.onSurfaceVariant
            })
            receipts
                .filter { it.event == e.id }
                .groupBy { it.person }
                .forEach { (id, parts) ->
                    val person = p.contacts.find { it.id == id }?.name ?: "Removed contact"
                    val summary = parts.firstOrNull { it.failed() }?.status ?: combinedStatus(parts)
                    Text("$person · $summary", color = if (parts.any { it.failed() }) HeartlineTheme.colors.statusWarn else HeartlineTheme.colors.onBackground)
                }
            if (
                e.phase == "Manual only" &&
                    e.revision == p.revision &&
                    e.canPrepare()
            ) {
                TonalPillButton("Prepare individual messages", { select(e) })
            }
        }
    }
}


@Composable
internal fun EmergencyMenu(p: Protection, state: String, shortcut: Boolean, toggle: (Boolean) -> Unit, open: (String) -> Unit) {
    val c = HeartlineTheme.colors
    @Composable
    fun destination(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, note: String? = null, divider: Boolean = true) {
        CardRow(label, subtitle = note, leading = { IconBadge(icon, c.primary) }, trailing = { Text("›", style = MaterialTheme.typography.titleLarge) },
            showDivider = divider, onClick = { open(label) })
    }
    Panel {
        Illustration(Scene.SHIELD, 92)
        Text(state, style = MaterialTheme.typography.titleLarge, color = if (state.startsWith("Action required")) c.statusWarn else c.onBackground)
        Text("For trusted contacts only. In an emergency, call local emergency services. Carrier charges may apply. Delivery is not guaranteed.",
            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        if (state.startsWith("Action required")) TonalPillButton("Review SIM and permissions", { open("Delivery and permissions") })
        if (p.ready) {
            val ctx = LocalContext.current
            val direct = ctx.direct(p)
            val checks = listOf(
                (if (direct) "Direct SMS" else "Confirm each SMS") to direct,
                "Emergency notifications" to ctx.alertable(),
                "Automatic countdown" to (p.triggers.isNotEmpty() && ctx.automatic(p)),
            )
            checks.forEach { (label, ok) ->
                Text(if (ok) "✓  $label" else if (label == "Confirm each SMS") label else "$label · Off",
                    color = if (ok) c.statusNormal else c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (p.active.isNotEmpty()) com.heartline.phone.ui.settings.SwitchRow("Enable requests for help", p.enabled, { open("toggle") })
    }
    RoundedCard(contentPadding = 0.dp) {
        destination("Emergency contacts", Icons.Rounded.Group, "${p.active.size} active · ${p.contacts.size}/3 saved")
        destination("Automatic alerts", Icons.Rounded.NotificationsActive, "${p.triggers.size} selected")
        destination("Message contents", Icons.AutoMirrored.Rounded.Message)
        destination("Delivery and permissions", Icons.Rounded.Security, divider = false)
    }
    RoundedCard(contentPadding = 0.dp) {
        destination("Practice and testing", Icons.Rounded.School)
        destination("Recent activity", Icons.Rounded.History)
        com.heartline.phone.ui.settings.SwitchRow("Show shortcut on Home", shortcut, toggle)
    }
}

@Composable
private fun EmergencyScreen(center: EmergencyCenter, history: Boolean, eventId: String?, finish: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = HeartlineTheme.colors
    var config by remember { mutableStateOf<Protection?>(null) }
    var status by remember { mutableStateOf("") }
    var loadFailure by remember { mutableStateOf<String?>(null) }
    var page by rememberSaveable { mutableStateOf(if (history) "Recent activity" else "") }
    var editor by rememberSaveable(stateSaver = contactSaver) { mutableStateOf(Contact()) }
    var defaults by rememberSaveable(stateSaver = Saver<Fields, String>(save = { Json.encodeToString(it) }, restore = { Json.decodeFromString<Fields>(it) })) { mutableStateOf(Fields()) }
    var wasPracticing by remember { mutableStateOf(false) }
    var confirmingId by remember { mutableStateOf<String?>(null) }
    val practice by center.practice.collectAsState()
    val simulation = practice?.due ?: 0L
    LaunchedEffect(practice) {
        if (practice != null) wasPracticing = true
        else if (wasPracticing) {
            wasPracticing = false
            status = "Practice complete · Nothing sent"
        }
    }
    var confirm by remember { mutableStateOf<Trigger?>(null) }
    var manual by remember { mutableStateOf<Episode?>(null) }
    val shortcut by center.shortcut.collectAsState(false)
    var readiness by remember { mutableStateOf("Checking availability…") }
    var busy by remember { mutableStateOf(false) }
    var smsRequested by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val events by remember { center.dao.history() }.collectAsState(emptyList())
    val receipts by remember { center.dao.receipts() }.collectAsState(emptyList())
    val pending = events.find { it.phase == "Countdown" }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            com.heartline.datalayer.diag.HLog.i("Heartline/Emergency", "Permission result granted=$granted")
            status = if (granted) "" else "Access not granted. Review app permissions in Android settings."
            revision++
        }
    LifecycleResumeEffect(Unit) {
        center.overlay.reviewing = true
        revision++
        onPauseOrDispose { center.overlay.reviewing = false }
    }
    LaunchedEffect(revision, busy) {
        if (busy) return@LaunchedEffect
        loadFailure = null
        try {
            config = center.config()
        } catch (failure: Exception) {
            val message = contactFailure(failure)
            config = null
            loadFailure = message
        }
    }
    var openedEvent by rememberSaveable { mutableStateOf(false) }
    val focused = eventId
    LaunchedEffect(eventId, config, events) {
        val selected = events.find { it.id == eventId }
        val loaded = config
        if (!openedEvent && selected != null && loaded != null) {
            openedEvent = true
            page = "Recent activity"
        }
    }
    LaunchedEffect(config, revision) {
        config?.let { readiness = runCatching { center.readiness(it) }.getOrDefault("Temporarily unavailable") }
    }
    fun save(next: Protection) {
        if (busy) return
        busy = true
        scope.launch {
            runCatching { center.save(next) }
                .onSuccess {
                    config = it
                    page = when (page) {
                        "Contact" -> "Emergency contacts"
                        "Message contents" -> ""
                        else -> page
                    }
                    status = if (page == "Emergency contacts" && !it.enabled && it.active.isNotEmpty())
                        "Contacts updated. Enable requests for help on the Emergency screen." else ""
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    com.heartline.datalayer.diag.HLog.w("Heartline/Emergency", "Save failed: ${it.javaClass.simpleName}")
                    status = when (it) {
                        is IllegalArgumentException -> "Settings changed or this number is already listed. Review the contacts and retry."
                        is IllegalStateException -> "Resolve any active countdown and review the settings before retrying."
                        else -> contactFailure(it)
                    }
                }
            busy = false
        }
    }
    fun back() {
        when {
            simulation > 0 -> center.finishPractice()
            manual != null -> manual = null
            focused != null && page == "Recent activity" -> finish()
            page == "Contact" -> page = "Emergency contacts"
            page.isNotEmpty() -> page = ""
            else -> finish()
        }
    }
    BackHandler { back() }
    if (page == "Explore" && pending == null) {
        com.heartline.phone.ui.onboarding.ExploreHeartline { page = "" }
        return
    }
    Surface(Modifier.fillMaxSize(), color = c.background, contentColor = c.onBackground) {
        Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Heading(page.ifEmpty { "Emergency" })
            }
            key(page, pending?.id, manual, simulation) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

                    if (pending != null) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                            Countdown(
                                pending.items().joinToString { "${it.kind.label} ${it.value}" },
                                pending.due,
                                false,
                                { scope.launch { center.cancel(pending.id) } },
                                {
                                    confirmingId = pending.id
                                    confirm = Trigger.SOS
                                },
                            )
                        }
                        return@Column
                    }
                    if (simulation > 0) {
                        val practiceId = practice?.id ?: return@Column
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                            Countdown(
                                "High heart rate",
                                simulation,
                                true,
                                { center.finishPractice(practiceId) },
                                {},
                            )
                        }
                        return@Column
                    }
                    if (status.isNotBlank()) Text(status, color = c.onSurfaceVariant)
                    val p = config
                    if (p == null) {
                        val reason = loadFailure
                        if (reason == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else Panel {
                            Heading("Emergency settings unavailable")
                            Text(reason)
                            TonalPillButton("Retry", { revision++ })
                        }
                        return@Column
                    }
                    val direct = ctx.direct(p)
                    val auto = ctx.automatic(p)
                    val needsLocation = p.active.any { (it.fields ?: p.defaults).needsLocation }
                    val last =
                        events.firstOrNull {
                            it.phase in deliveryPhases && !it.isTest() &&
                                it.canPrepare()
                        }
                    manual?.let { e ->
                        if (e.revision != p.revision || !p.ready || !e.canPrepare() || e !in events) {
                            Text("This request changed. Review recent activity.")
                            return@Column
                        }
                        Heading(if (e.isTest()) "Test only · Confirm in Messages" else "Send separately · Confirm in Messages")
                        p.active.forEach { a ->
                            TonalPillButton(
                                "Compose for ${a.name}",
                                {
                                    scope.launch {
                                        val point =
                                            if (!e.isTest() && (a.fields ?: p.defaults).needsLocation)
                                                ctx.position()
                                            else null
                                        val body = try {
                                            check(center.config().revision == e.revision && center.dao.event(e.id) == e)
                                            center.text(e, p, a, point)
                                        } catch (error: Exception) {
                                            if (error is kotlinx.coroutines.CancellationException) throw error
                                            status = "Message unavailable. Check your emergency settings."
                                            return@launch
                                        }
                                        runCatching {
                                                ctx.startActivity(
                                                    Intent(
                                                            Intent.ACTION_SENDTO,
                                                            Uri.fromParts("smsto", a.number, null),
                                                        )
                                                        .putExtra("sms_body", body)
                                                )
                                            }
                                            .onFailure { status = "No messaging app available" }
                                    }
                                },
                            )
                        }
                        return@Column
                    }
                    when (page) {
                        "Contact" -> EditContact(editor, p, ::save)
                        "Message contents" -> {
                            FieldsEditor(defaults, false) { defaults = it }
                            PillButton(
                                "Save message settings",
                                { save(p.copy(defaults = defaults)) },
                            )
                        }
                        "Recent activity" -> ActivityLog(if (focused == null) events else events.filter { it.id == focused }, receipts, p) { manual = it }
                        else -> {
                            if (page.isEmpty()) {
                                if (p.ready)
                                    RequestButton({
                                        confirmingId = null
                                        confirm = Trigger.SOS
                                    })
                                EmergencyMenu(p, readiness, shortcut, { scope.launch { center.setShortcut(it) } }) { target ->
                                    if (target == "toggle") save(p.copy(enabled = !p.enabled))
                                    else {
                                        if (target == "Message contents") defaults = p.defaults
                                        page = target
                                    }
                                }
                                if (
                                    p.ready &&
                                        direct &&
                                        last != null &&
                                        last.revision == p.revision &&
                                        receipts
                                            .filter { it.event == last.id }
                                            .groupBy { it.person }
                                            .values
                                            .any {
                                                combinedStatus(it) in listOf("Sent", "Delivered")
                                            }
                                ) {
                                    TonalPillButton(
                                        "Let them know I'm okay",
                                        { confirm = Trigger.SAFE },
                                    )
                                }
                                if (events.isNotEmpty()) {
                                    if (
                                        events.first().phase == "Manual only" && events.first().canPrepare() &&
                                            p.ready &&
                                            events.first().revision == p.revision
                                    ) {
                                        TonalPillButton("Prepare messages", { manual = events.first() })
                                    }
                                }
                            }
                            if (page == "Emergency contacts") {
                                if (p.contacts.isEmpty()) {
                                    Illustration(Scene.CIRCLE, 128)
                                    Text("Choose up to three people who agreed to receive private messages. Enable requests after adding a contact.")
                                }
                                p.contacts.forEach { a ->
                                    Panel {
                                        Row(
                                            Modifier.fillMaxWidth().clickable {
                                                editor = a
                                                page = "Contact"
                                            },
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Box(
                                                Modifier.size(48.dp)
                                                    .background(c.ecg.copy(alpha = 0.14f), CircleShape),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Heading(a.name.take(1))
                                            }
                                            Column(Modifier.weight(1f)) {
                                                Heading(a.name)
                                                Text("${a.relation}  ••• ${a.number.takeLast(4)}")
                                            }
                                            Text(if (a.active) "Active ›" else "Off ›")
                                        }
                                    }
                                }
                                if (p.contacts.size < 3)
                                    TonalPillButton(
                                        "Add contact",
                                        {
                                            editor = Contact()
                                            page = "Contact"
                                        },
                                    )
                            }
                            if (page == "Automatic alerts")
                                Panel {
                                    Heading(if (auto) "Automatic alerts" else "Alert reminders")
                                    Text(
                                        if (auto)
                                            "After a confirmed alert, you have 60 seconds to cancel. Resolve the current alert before editing settings."
                                        else "Open the notification and confirm each SMS yourself."
                                    )
                                    Trigger.entries.take(4).forEach { t ->
                                        Option(t.label, t in p.triggers) {
                                            save(
                                                p.copy(
                                                    triggers =
                                                        if (it) p.triggers + t else p.triggers - t
                                                )
                                            )
                                        }
                                    }
                                }
                            if (page == "Delivery and permissions") Panel {
                                Heading("Delivery")
                                Text(readiness, color = if (readiness.startsWith("Action required")) c.statusWarn else c.onSurfaceVariant)
                                OverlayOption()
                                if (BuildConfig.DIRECT_SMS) Text(
                                    "Direct SMS can run while the screen is off or locked. Keep the phone powered on with SMS service. After a restart, unlock it first.",
                                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                                )
                                Text("Notifications · " + if (ctx.alertable()) "Allowed" else "Action required")
                                if (BuildConfig.DIRECT_SMS) Text("Countdown · " + if (ctx.exact() && ctx.boot() >= 0) "Available" else "Action required")
                                Text("SMS · " + if (direct) "Direct" else "Confirm each message")
                                if (BuildConfig.DIRECT_SMS) {
                                    Text("SMS permission · " + if (ctx.allowed(Manifest.permission.SEND_SMS)) "Allowed" else "Not granted")
                                    Text("SIM · " + when {
                                        defaultSim() < 0 -> "Select a default SMS SIM"
                                        p.direct && p.sim != defaultSim() -> "Changed · Confirm again"
                                        p.direct -> "Confirmed"
                                        else -> "Not confirmed for direct SMS"
                                    })
                                }
                                Text("Location · " + when {
                                    !needsLocation -> "Not requested"
                                    ctx.allowed(Manifest.permission.ACCESS_COARSE_LOCATION) -> "Allowed while in use"
                                    else -> "Unavailable"
                                })
                                fun settings(action: String) {
                                    runCatching {
                                            ctx.startActivity(
                                                Intent(
                                                    action,
                                                    Uri.parse("package:${ctx.packageName}"),
                                                )
                                            )
                                        }
                                        .onFailure {
                                            status = "Open Android settings to review access."
                                        }
                                }
                                if (!ctx.alertable())
                                    TonalPillButton(
                                        "Allow notifications",
                                        {
                                            if (
                                                Build.VERSION.SDK_INT >= 33 &&
                                                    !ctx.allowed(
                                                        Manifest.permission.POST_NOTIFICATIONS
                                                    )
                                            )
                                                permission.launch(
                                                    Manifest.permission.POST_NOTIFICATIONS
                                                )
                                            else
                                                settings(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                                                )
                                        },
                                    )
                                if (BuildConfig.DIRECT_SMS) {
                                    Text(
                                        "Direct SMS uses the phone's default SMS SIM. Choose it in Android SIM settings. Confirm again after changing SIM."
                                    )
                                    if (!ctx.allowed(Manifest.permission.SEND_SMS)) {
                                        TonalPillButton(
                                            "Allow SMS",
                                            {
                                                val host = ctx as? android.app.Activity
                                                if (smsRequested && host != null && !host.shouldShowRequestPermissionRationale(Manifest.permission.SEND_SMS)) {
                                                    settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                                } else {
                                                    smsRequested = true
                                                    permission.launch(Manifest.permission.SEND_SMS)
                                                }
                                            },
                                        )
                                    } else if (defaultSim() < 0) {
                                        Text("Choose a default SIM in Android settings.")
                                    } else {
                                        Option(
                                            "Send directly using SIM subscription ${defaultSim()}",
                                            direct,
                                        ) {
                                            save(p.copy(direct = it, sim = defaultSim()))
                                        }
                                    }
                                    if (!ctx.exact() && Build.VERSION.SDK_INT >= 31) {
                                        Text(
                                            "Precise timing is needed to honor the cancellation window."
                                        )
                                        TonalPillButton(
                                            "Allow alarms",
                                            {
                                                settings(
                                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM
                                                )
                                            },
                                        )
                                    }
                                    if (needsLocation) {
                                        Text(
                                            "During an automatic alert, location can be included even when Heartline is closed. No continuous tracking."
                                        )
                                        if (
                                            Build.VERSION.SDK_INT >= 29 &&
                                                !ctx.allowed(
                                                    Manifest.permission.ACCESS_BACKGROUND_LOCATION
                                                )
                                        ) {
                                            TonalPillButton(
                                                "Review background location",
                                                {
                                                    settings(
                                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                                                    )
                                                },
                                            )
                                        } else
                                            Option(
                                                "Location during automatic alerts",
                                                p.backgroundLocation,
                                            ) {
                                                save(p.copy(backgroundLocation = it))
                                            }
                                    }
                                } else
                                    Text(
                                        "This edition opens your messaging app. You confirm each message."
                                    )
                                if (
                                    needsLocation &&
                                        !ctx.allowed(Manifest.permission.ACCESS_COARSE_LOCATION)
                                )
                                    Text("Location unavailable · Messages will omit it.")
                                TonalPillButton(
                                    "Review app permissions",
                                    { settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) },
                                )
                            }
                            if (page == "Practice and testing") {
                                Panel { OverlayOption() }
                                Text("Practice the countdown without sending a message. The separate test message uses real SMS.")
                                Text(readiness, color = if (readiness.startsWith("Action required")) c.statusWarn else c.onSurfaceVariant)
                                TonalPillButton(
                                    "Try a simulation",
                                    {
                                        center.rehearse()
                                    },
                                )
                                if (p.ready)
                                    TonalPillButton("Send a test message", { confirm = Trigger.TEST })
                                TonalPillButton("Explore Heartline", { page = "Explore" })
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
    LaunchedEffect(pending?.id) {
        confirm = null
        confirmingId = null
    }
    confirm?.let { t ->
        val requestId = confirmingId
        val p = config ?: return@let
        val ids =
            if (t == Trigger.SAFE) {
                val last =
                    events.firstOrNull {
                        it.phase in deliveryPhases && !it.isTest() &&
                            it.canPrepare()
                    }
                receipts
                    .filter { it.event == last?.id }
                    .groupBy { it.person }
                    .filterValues { combinedStatus(it) in listOf("Sent", "Delivered") }
                    .keys
            } else p.active.map { it.id }.toSet()
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(t.label) },
            text = {
                Text(
                    "Real SMS · Carrier charges may apply\n" +
                        p.active.filter { it.id in ids }.joinToString { it.name }
                )
            },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } },
            confirmButton = {
                Button(
                    {
                        confirm = null
                        busy = true
                        scope.launch {
                            try {
                                if (requestId != null) {
                                    center.expire(requestId, true)
                                } else {
                                    val ticket = java.util.UUID.randomUUID().toString()
                                    status = center.manual(p, t, ids, null, ticket)
                                    if (status == "Confirm on phone") {
                                        manual = center.dao.event(ticket)
                                    }
                                }
                            } catch (_: Exception) {
                                status =
                                    "Could not confirm submission. Check activity before trying again."
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                ) {
                    Text(if (ctx.direct(p)) "Send now" else "Prepare")
                }
            },
        )
    }
}

@Composable
internal fun ContactReminder() {
    val context = LocalContext.current
    val center = remember { org.koin.mp.KoinPlatform.getKoin().get<EmergencyCenter>() }
    val prefs = remember { context.getSharedPreferences("introduction", 0) }
    var seen by remember { mutableStateOf(prefs.getBoolean("seen", false)) }
    var issue by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        val job = scope.launch {
            issue = runCatching { center.readiness(center.config()).startsWith("Action required") }.getOrDefault(true)
        }
        onPauseOrDispose { job.cancel() }
    }
    fun dismiss() {
        prefs.edit().putBoolean("seen", true).apply()
        seen = true
    }
    if (issue || !seen)
        Box(Modifier.padding(horizontal = 20.dp)) {
            Panel {
                Heading(if (issue) "Check emergency contacts" else "Stay connected")
                Text(
                    if (issue) "Review your SIM and permissions before relying on alerts."
                    else "Choose trusted people to contact by SMS. You control what they receive."
                )
                TonalPillButton(
                    if (issue) "Review settings" else "Set up contacts",
                    {
                        dismiss()
                        context.startActivity(context.openHelp())
                    },
                )
                if (!issue) TextButton(::dismiss) { Text("Maybe later") }
            }
        }
}

@Composable
private fun RequestButton(confirm: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val held by source.collectIsPressedAsState()
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    var completed by remember { mutableStateOf(false) }
    LaunchedEffect(held) {
        if (held) {
            completed = false
            progress.animateTo(
                1f,
                androidx.compose.animation.core.tween(
                    3000,
                    easing = androidx.compose.animation.core.LinearEasing,
                ),
            )
            completed = true
            confirm()
        } else progress.snapTo(0f)
    }
    Button(
        onClick = { if (!completed) confirm() },
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        interactionSource = source,
        colors = ButtonDefaults.buttonColors(containerColor = HeartlineTheme.colors.statusAlert),
    ) {
        if (held)
            CircularProgressIndicator(
                { progress.value },
                Modifier.size(22.dp),
                color = LocalContentColor.current,
            )
        Text("Request help")
    }
}
