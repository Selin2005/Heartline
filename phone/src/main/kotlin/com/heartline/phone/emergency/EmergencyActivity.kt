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
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import org.koin.android.ext.android.inject

class EmergencyActivity : ComponentActivity() {
    private val center: EmergencyCenter by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            AppTheme { EmergencyScreen(center, intent.getBooleanExtra("practice", false), intent.getBooleanExtra("delivery", false), intent.getBooleanExtra("history", false), intent.getStringExtra("event"), ::finish) }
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
private fun FieldsEditor(f: Fields, persian: Boolean, recipient: String = "", change: (Fields) -> Unit) {
    val context = LocalContext.current
    val grant =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    fun location(next: Fields) {
        if (next.needsLocation && !context.allowed(Manifest.permission.ACCESS_FINE_LOCATION)) {
            grant.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
            )
        }
        change(if (next.needsLocation) next else next.copy(followUp = false))
    }
    Panel {
        Heading("Message format")
        SmsStyle.entries.forEach { style ->
            Row(Modifier.fillMaxWidth().clickable { change(f.copy(style = style)) },
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(style == f.style, { change(f.copy(style = style)) })
                Text(style.name)
            }
        }
        Text(when (f.style) {
            SmsStyle.Essential -> "Name, call request and location only, if selected. Other choices are saved."
            SmsStyle.Standard -> "Include selected details and your personal note."
            SmsStyle.Detailed -> "Also explain when to contact local emergency services."
        })
        Heading("What can this person see?")
        Text("Selected details may reveal health information. SMS is not end-to-end encrypted.")
        Option("Preferred name", f.name) { change(f.copy(name = it)) }
        Option("Age", f.age) { change(f.copy(age = it)) }
        Option("Date and time", f.time) { change(f.copy(time = it)) }
        Option("Alert type", f.type) { change(f.copy(type = it)) }
        Option("Measurement value", f.value) { change(f.copy(value = it)) }
        Option("Heartline assessment", f.assessment) { change(f.copy(assessment = it)) }
        Text("If no reliable position is available, help can still be requested without a map pin.")
        Option("Coordinates", f.location) { location(f.copy(location = it)) }
        Option("Map link", f.link) { location(f.copy(link = it)) }
        if (BuildConfig.DIRECT_SMS && f.needsLocation)
            Option("Send one location update within 60 seconds if a missing or more accurate fix becomes available. Extra SMS charges may apply.", f.followUp) {
                change(f.copy(followUp = it))
            }
        Entry("Personal note (optional)", f.note) { change(f.copy(note = it)) }
    }
    Panel {
        var previewFa by rememberSaveable(persian) { mutableStateOf(persian) }
        Heading("Preview · " + if (previewFa) "فارسی" else "English")
        if (recipient.isNotBlank()) Text("For $recipient")
        else TextButton({ previewFa = !previewFa }) { Text(if (previewFa) "Preview in English" else "پیش‌نمایش فارسی") }
        var selection by rememberSaveable { mutableIntStateOf(0) }
        val choices = Trigger.entries.map { it.label } + "Improved location"
        var menu by remember { mutableStateOf(false) }
        Box {
            TonalPillButton(choices[selection], { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                choices.forEachIndexed { index, title ->
                    DropdownMenuItem(text = { Text(title) }, onClick = { selection = index; menu = false })
                }
            }
        }
        val kind = Trigger.entries.getOrNull(selection)
        val value = when (kind) {
            Trigger.HIGH -> "142 bpm"
            Trigger.LOW -> "42 bpm"
            Trigger.OXYGEN -> "88%"
            Trigger.PRESSURE -> "185/115 mmHg"
            else -> ""
        }
        val sample = message(Contact(persian = previewFa), f, listOf(Signal(kind ?: Trigger.SOS, value)),
            System.currentTimeMillis(), "Alex", 32, Point("0.0,0.0", System.currentTimeMillis(), 12),
            automatic = kind == null || kind in Trigger.entries.take(4), update = kind == null)
        Text("Sample name, measurements and location. No SMS will be sent.")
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
private fun EditContact(person: Contact, p: Protection, dirty: (Boolean) -> Unit, done: (Protection) -> Unit) {
    val ctx = LocalContext.current
    var a by rememberSaveable(person.id, stateSaver = contactSaver) { mutableStateOf(person) }
    androidx.compose.runtime.SideEffect { dirty(a != person) }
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
    a.fields?.let { FieldsEditor(it, a.persian, a.name) { x -> a = a.copy(fields = x) } }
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
            Heading(if (e.origin == "Location update") e.origin else e.items().joinToString { it.kind.label + " " + it.value }.ifBlank { "Details unavailable" })
            Text(DateFormat.getDateTimeInstance().format(java.util.Date(e.at)))
            Text("${e.origin} · ${deliveryLabel(e.phase)}", color = when (e.phase) {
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
                    Text("$person · ${deliveryLabel(summary)}", color = if (parts.any { it.failed() }) HeartlineTheme.colors.statusWarn else HeartlineTheme.colors.onBackground)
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


internal enum class EmergencyPage(val title: String) {
    ROOT("Emergency"),
    CONTACTS("Emergency contacts"),
    CONTACT("Contact"),
    ALERTS("Automatic alerts"),
    MESSAGE("Message contents"),
    DELIVERY("Delivery and permissions"),
    LOCATION("Location and accuracy"),
    PRACTICE("Practice and testing"),
    HISTORY("Recent activity"),
    EXPLORE("Explore"),
    ;

    val parent: EmergencyPage
        get() = when (this) {
            CONTACT -> CONTACTS
            EXPLORE -> PRACTICE
            else -> ROOT
        }
}

@Composable
internal fun EmergencyMenu(p: Protection, state: String, shortcut: Boolean, toggle: (Boolean) -> Unit, open: (EmergencyPage) -> Unit, enable: (Boolean) -> Unit = {}) {
    val c = HeartlineTheme.colors
    @Composable
    fun destination(label: EmergencyPage, icon: androidx.compose.ui.graphics.vector.ImageVector, note: String? = null, divider: Boolean = true) {
        CardRow(label.title, subtitle = note, leading = { IconBadge(icon, c.primary) }, trailing = { Text("›", style = MaterialTheme.typography.titleLarge) },
            showDivider = divider, onClick = { open(label) })
    }
    Panel {
        Illustration(Scene.SHIELD, 92)
        Text(state, style = MaterialTheme.typography.titleLarge, color = if (state.startsWith("Action required")) c.statusWarn else c.onBackground)
        Text("For trusted contacts only. In an emergency, call local emergency services. Carrier charges may apply. Delivery is not guaranteed.",
            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        if (state.startsWith("Action required")) TonalPillButton("Review SIM and permissions", { open(EmergencyPage.DELIVERY) })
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
        if (p.active.isNotEmpty()) com.heartline.phone.ui.settings.SwitchRow("Enable requests for help", p.enabled, enable)
    }
    RoundedCard(contentPadding = 0.dp) {
        destination(EmergencyPage.CONTACTS, Icons.Rounded.Group, "${p.active.size} active · ${p.contacts.size}/3 saved")
        destination(EmergencyPage.ALERTS, Icons.Rounded.NotificationsActive, "${p.triggers.size} selected")
        destination(EmergencyPage.MESSAGE, Icons.AutoMirrored.Rounded.Message)
        destination(EmergencyPage.LOCATION, Icons.Rounded.Security, "Test GPS without sending a message")
        destination(EmergencyPage.DELIVERY, Icons.Rounded.Security, divider = false)
    }
    RoundedCard(contentPadding = 0.dp) {
        destination(EmergencyPage.PRACTICE, Icons.Rounded.School)
        destination(EmergencyPage.HISTORY, Icons.Rounded.History)
        com.heartline.phone.ui.settings.SwitchRow("Show shortcut on Home", shortcut, toggle)
    }
}

@Composable
private fun EmergencyScreen(center: EmergencyCenter, training: Boolean, delivery: Boolean, history: Boolean, eventId: String?, finish: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = HeartlineTheme.colors
    var config by remember { mutableStateOf<Protection?>(null) }
    var status by remember { mutableStateOf("") }
    var loadFailure by remember { mutableStateOf<String?>(null) }
    var page by rememberSaveable { mutableStateOf(if (history) EmergencyPage.HISTORY else if (training) EmergencyPage.PRACTICE else if (delivery) EmergencyPage.DELIVERY else EmergencyPage.ROOT) }
    val pages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var dirty by rememberSaveable { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var editSession by rememberSaveable { mutableIntStateOf(0) }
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
    val preciseRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        status = if (it[Manifest.permission.ACCESS_FINE_LOCATION] == true) "" else "For precise location, review Android app permissions."
    }
    var smsRequested by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val events by remember { center.dao.history() }.collectAsState(emptyList())
    val receipts by remember { center.dao.receipts() }.collectAsState(emptyList())
    val pending = events.find { it.phase == "Countdown" }
    val haptics = androidx.compose.ui.platform.LocalView.current
    var lastEvent by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(events.firstOrNull()?.id, events.firstOrNull()?.phase) {
        val event = events.firstOrNull() ?: return@LaunchedEffect
        val key = event.id + event.phase
        if (lastEvent != key && (lastEvent != null || event.phase == "Countdown") &&
            System.currentTimeMillis() - event.at in 0L..120000L) {
            val feedback = when (event.phase) {
                "Countdown" -> android.view.HapticFeedbackConstants.LONG_PRESS
                "Cancelled" -> android.view.HapticFeedbackConstants.VIRTUAL_KEY
                "Failed", "Partial" -> if (Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.REJECT
                    else android.view.HapticFeedbackConstants.LONG_PRESS
                else -> null
            }
            if (feedback != null) haptics.performHapticFeedback(feedback)
        }
        lastEvent = key
    }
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
            page = EmergencyPage.HISTORY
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
                    dirty = false
                    page = when (page) {
                        EmergencyPage.CONTACT -> EmergencyPage.CONTACTS
                        EmergencyPage.MESSAGE -> EmergencyPage.ROOT
                        else -> page
                    }
                    status = if (page == EmergencyPage.CONTACTS && !it.enabled && it.active.isNotEmpty())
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
    fun back(force: Boolean = false) {
        when {
            pending != null -> finish()
            busy -> return
            simulation > 0 -> center.finishPractice()
            manual != null -> manual = null
            !force && ((page == EmergencyPage.CONTACT && dirty) || (page == EmergencyPage.MESSAGE && defaults != config?.defaults)) -> discard = true
            training && page == EmergencyPage.PRACTICE -> finish()
            delivery && page == EmergencyPage.DELIVERY -> finish()
            history && page == EmergencyPage.HISTORY -> finish()
            page != EmergencyPage.ROOT -> { status = ""; page = page.parent }
            else -> finish()
        }
    }
    BackHandler { back() }
    if (discard && pending == null) AlertDialog(
        onDismissRequest = { discard = false },
        title = { Text("Discard unsaved changes?") },
        confirmButton = { TextButton({ discard = false; dirty = false; back(true) }) { Text("Discard") } },
        dismissButton = { TextButton({ discard = false }) { Text("Keep editing") } },
    )
    if (page == EmergencyPage.EXPLORE && pending == null) {
        BackHandler { page = page.parent }
        com.heartline.phone.ui.onboarding.ExploreHeartline { page = EmergencyPage.PRACTICE }
        return
    }
    if (pending != null || simulation > 0) androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (pending == null) center.finishPractice() },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (pending != null) {
                        val location by center.locationStatus.collectAsState()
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
                                location = location,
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
        }
    }
    Surface(Modifier.fillMaxSize(), color = c.background, contentColor = c.onBackground) {
        Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Heading(page.title)
            }
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            val reduced = com.heartline.phone.ui.theme.LocalReduceMotion.current
            AnimatedContent(page, transitionSpec = {
                if (reduced) return@AnimatedContent (EnterTransition.None togetherWith ExitTransition.None).using(null)
                val forward = initialState == EmergencyPage.ROOT || targetState == EmergencyPage.CONTACT
                val direction = if (forward) AnimatedContentTransitionScope.SlideDirection.Start else AnimatedContentTransitionScope.SlideDirection.End
                (slideIntoContainer(direction, tween(220)) { it / 5 } + fadeIn(tween(180))) togetherWith fadeOut(tween(120))
            }, label = "Emergency page") { screen ->
                val stateKey = when {
                    manual != null -> "composer-$screen"
                    screen == EmergencyPage.CONTACT -> "editor-$editSession"
                    else -> "screen-$screen"
                }
                androidx.compose.runtime.DisposableEffect(stateKey) {
                    onDispose { if (screen == EmergencyPage.CONTACT) pages.removeState(stateKey) }
                }
                pages.SaveableStateProvider(stateKey) {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {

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
                                            val body = try {
                                                val point = if (!e.isTest() && (a.fields ?: p.defaults).needsLocation)
                                                    center.locate() else null
                                                if (manual?.id != e.id) return@launch
                                                check(center.config().revision == e.revision && center.dao.event(e.id) == e)
                                                center.text(e, p, a, point)
                                            } catch (error: Exception) {
                                                if (error is kotlinx.coroutines.CancellationException) throw error
                                                status = "Message unavailable. Check your emergency settings."
                                                return@launch
                                            }
                                            if (manual?.id != e.id || pending != null) return@launch
                                            runCatching {
                                                ctx.startActivity(
                                                    Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", a.number, null))
                                                        .putExtra("sms_body", body)
                                                )
                                            }.onFailure { status = "No messaging app available" }
                                        }
                                    },
                                )
                            }
                            return@Column
                        }
                        when (screen) {
                            EmergencyPage.CONTACT -> EditContact(editor, p, { if (page == EmergencyPage.CONTACT) dirty = it }, ::save)
                            EmergencyPage.MESSAGE -> {
                                FieldsEditor(defaults, false) { defaults = it }
                                PillButton(
                                    "Save message settings",
                                    { save(p.copy(defaults = defaults)) },
                                )
                            }
                            EmergencyPage.LOCATION -> if (pending == null && simulation == 0L && page == screen) {
                                LocationCheck(center.gps) {
                                    preciseRequest.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                                }
                            }
                            EmergencyPage.HISTORY -> ActivityLog(if (focused == null) events else events.filter { it.id == focused }, receipts, p) { manual = it }
                            else -> {
                                if (screen == EmergencyPage.ROOT) {
                                    if (p.ready)
                                        RequestButton({
                                            confirmingId = null
                                            confirm = Trigger.SOS
                                        })
                                    EmergencyMenu(p, readiness, shortcut, { scope.launch { center.setShortcut(it) } }, open = { target ->
                                        if (target == EmergencyPage.MESSAGE) defaults = p.defaults
                                        status = ""
                                        page = target
                                    }, enable = { save(p.copy(enabled = it)) })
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
                                if (screen == EmergencyPage.CONTACTS) {
                                    if (p.contacts.isEmpty()) {
                                        Illustration(Scene.CIRCLE, 128)
                                        Text("Choose up to three people who agreed to receive private messages. Enable requests after adding a contact.")
                                    }
                                    p.contacts.forEach { a ->
                                        Panel {
                                            Row(
                                                Modifier.fillMaxWidth().clickable {
                                                    editor = a
                                                    editSession++
                                                    page = EmergencyPage.CONTACT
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
                                                editSession++
                                                page = EmergencyPage.CONTACT
                                            },
                                        )
                                }
                                if (screen == EmergencyPage.ALERTS)
                                    Panel {
                                        Heading(if (auto) EmergencyPage.ALERTS.title else "Alert reminders")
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
                                if (screen == EmergencyPage.DELIVERY) Panel {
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
                                        ctx.allowed(Manifest.permission.ACCESS_FINE_LOCATION) -> "Precise"
                                        ctx.allowed(Manifest.permission.ACCESS_COARSE_LOCATION) -> "Approximate"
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
                                    if (needsLocation && !ctx.allowed(Manifest.permission.ACCESS_FINE_LOCATION))
                                        TonalPillButton("Allow precise location", {
                                            preciseRequest.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                                        })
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
                                        if (needsLocation && ctx.allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) {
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
                                if (screen == EmergencyPage.PRACTICE) {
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
                                    TonalPillButton("Explore Heartline", { page = EmergencyPage.EXPLORE })
                                }
                            }
                        }
                    }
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
        var preview by remember(t) { mutableStateOf<Point?>(null) }
        val p = config ?: return@let
        val preparing = t == Trigger.SOS && requestId == null && ctx.direct(p) && p.locationSelected()
        LaunchedEffect(preparing, p.revision) {
            if (preparing) center.gps.track(30000) { preview = it }
        }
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
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Separate SMS messages · Carrier charges may apply")
                    Text(p.active.filter { it.id in ids }.joinToString { it.name })
                    if (preparing) Text(preview?.takeIf { it.current(ctx) }?.let {
                        "Phone location · ±" + it.accuracy + " m"
                    } ?: "No fix yet. Send now to request help without waiting for GPS.")
                }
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
                                    status = center.manual(p, t, ids, preview, ticket, immediate = true)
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
