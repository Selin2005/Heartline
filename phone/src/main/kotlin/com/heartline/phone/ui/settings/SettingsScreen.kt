// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.settings
import com.heartline.phone.emergency.openHelp
import com.heartline.phone.ui.onboarding.SchedulePicker
import com.heartline.phone.ui.onboarding.scheduleLabel

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import com.heartline.phone.link.WatchLinkUi
import com.heartline.phone.ui.components.WatchLinkCard
import com.heartline.phone.ui.legal.rememberOpenLink
import com.heartline.phone.ui.onboarding.MonitoringSetup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import com.heartline.shared.design.Accent
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Face
import com.heartline.phone.qs.QuickTilePrefs
import com.heartline.phone.widget.title
import com.heartline.shared.model.Metric
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.OutlinedTextField
import com.heartline.phone.data.SettingsRepository
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.Alignment
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Forum
import com.heartline.shared.AppInfo
import androidx.compose.material.icons.rounded.Info
import com.heartline.shared.update.AppVersion
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.heartline.phone.R
import com.heartline.shared.profile.ReportName
import com.heartline.phone.ui.components.CardRow
import com.heartline.phone.ui.components.IconBadge
import com.heartline.phone.ui.components.ReachabilityScaffold
import com.heartline.phone.ui.components.RoundedCard
import com.heartline.phone.ui.components.SectionHeader
import com.heartline.phone.ui.components.gutter
import com.heartline.phone.ui.theme.HeartlineTheme
import com.heartline.shared.hr.AlertSensitivity
import com.heartline.shared.hr.HeartLimits
import com.heartline.shared.vitals.VitalsLimits
import com.heartline.shared.hr.MonitorSettings

/** Everything the settings screen can change; each maps to one field of [MonitorSettings]. */
sealed interface SettingChange {
    /** The one switch for every part of heart monitoring. */
    data class HeartMonitoring(val on: Boolean) : SettingChange
    data class Sensitivity(val level: AlertSensitivity) : SettingChange

    /** Background heart-rate recording, independent of monitoring (which needs it). */
    data class AllDayHeartRate(val on: Boolean) : SettingChange

    /** The parts of health monitoring, under the master switch. */
    data class HeartPart(val on: Boolean) : SettingChange
    data class Spo2Part(val on: Boolean) : SettingChange

    /** Blood oxygen every 30 minutes instead of every hour. */
    data class Spo2Often(val on: Boolean) : SettingChange
    data class TempPart(val on: Boolean) : SettingChange
    data class StressPart(val on: Boolean) : SettingChange
    data class StressNotifications(val on: Boolean) : SettingChange
    data class CalibrationReminder(val on: Boolean) : SettingChange
    data class DailyReminder(val on: Boolean) : SettingChange
    data class DailyReminderTime(val minuteOfDay: Int) : SettingChange
    data class Haptics(val on: Boolean) : SettingChange
    data class LiveWave(val on: Boolean) : SettingChange
    data class Fahrenheit(val on: Boolean) : SettingChange
    data class NameOnWatch(val on: Boolean) : SettingChange
    data class NameOnWidgets(val on: Boolean) : SettingChange
    data class Celebrations(val on: Boolean) : SettingChange
    data class Goal(val metrics: List<Metric>) : SettingChange
    data class AccentColour(val accent: Accent) : SettingChange
    data class SleepHours(val hours: MonitoringSetup.Hours) : SettingChange
    data class SleepOxygen(val on: Boolean) : SettingChange
    data class QuietHours(val hours: MonitoringSetup.Hours) : SettingChange
    data class WeeklySummary(val on: Boolean) : SettingChange

    fun applyTo(s: MonitorSettings): MonitorSettings = when (this) {
        is HeartMonitoring -> s.withMonitoring(on)
        is Sensitivity -> s.copy(alertSensitivity = level)
        is AllDayHeartRate -> s.withAllDayHeartRate(on)
        is HeartPart -> s.withHeartAlerts(on)
        is Spo2Part -> s.copy(spo2Monitoring = on)
        is Spo2Often -> s.copy(spo2EveryMinutes = if (on) 30 else 60)
        is TempPart -> s.copy(skinTempMonitoring = on)
        is StressPart -> s.copy(stressMonitoring = on)
        is StressNotifications -> s.copy(stressNotifications = on)
        is CalibrationReminder -> s.copy(calibrationReminder = on)
        is DailyReminder -> s.copy(dailyReminder = on)
        is DailyReminderTime -> s.copy(dailyReminderMinute = minuteOfDay)
        is Haptics -> s.copy(haptics = on)
        is LiveWave -> s.copy(liveWave = on)
        is Fahrenheit -> s.copy(temperatureFahrenheit = on)
        is NameOnWatch -> s.copy(showNameOnWatch = on)
        is NameOnWidgets -> s.copy(showNameOnWidgets = on)
        is Celebrations -> s.copy(celebrations = on)
        is Goal -> s.copy(dailyGoal = metrics)
        is AccentColour -> s.copy(accent = accent)
        is SleepHours -> s.copy(sleepStartMinute = hours.start, sleepEndMinute = hours.end)
        is SleepOxygen -> s.copy(spo2InSleep = on)
        is QuietHours -> s.copy(quietStartMinute = hours.start, quietEndMinute = hours.end)
        is WeeklySummary -> s.copy(weeklySummary = on)
    }
}

private sealed interface Picker {
    data object Sensitivity : Picker
    data object Time : Picker
    data object Sleep : Picker
    data object Quiet : Picker
    data object Temperature : Picker
    data object Name : Picker
    data object QuickTile : Picker
    data object Goal : Picker
    data object AccentPick : Picker
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    monitor: MonitorSettings = MonitorSettings(),
    versionName: String = "0.1.0",
    watchConnected: Boolean? = null,
    onChange: (SettingChange) -> Unit = {},
    onDeleteAll: () -> Unit = {},
    onProfile: () -> Unit = {},
    onWatch: () -> Unit = {},
    onTestLink: () -> Unit = {},
    watchVersion: String? = null,
    onExport: () -> Unit = {},
    onAbout: () -> Unit = {},
    onUpdates: () -> Unit = {},
    onDiagnostics: () -> Unit = {},
    diagnosticLogs: Boolean = false,
    updatesSubtitle: String? = null,
    listState: LazyListState = rememberLazyListState(),
    sharing: SettingsRepository.SharingPrefs = SettingsRepository.SharingPrefs(),
    onAiPrompt: (String?) -> Unit = {},
    onAiEnabled: (Boolean) -> Unit = {},
    onAiLanguage: (String) -> Unit = {},
    onAiAttachPdf: (Boolean) -> Unit = {},
    onReportName: (ReportName) -> Unit = {},
    quickTileMetric: Metric = Metric.SPO2,
    onQuickTileMetric: (Metric) -> Unit = {},
    onAddQuickTiles: () -> Unit = {},
    /** The personal limits the watch uses now (null until it has sent them). */
    heartLimits: HeartLimits? = null,
    /** 1 or 2: the confirmation step shown for turning heart monitoring off (screenshots). */
    initialOffStep: Int = 0,
    /** The confirmation is for turning all-day heart rate off (which stops monitoring too). */
    initialOffAllDay: Boolean = false,
    /** Blood-oxygen and temperature normals and limits from the watch (null until sent). */
    vitalsLimits: VitalsLimits? = null,
    /** The stress normal from the watch (null until sent). */
    stressLimits: com.heartline.shared.stress.StressLimits? = null,
    /** Opens the monitoring setup to change the health answers. */
    onHealthAnswers: () -> Unit = {},
    watchLink: WatchLinkUi? = null,
    onOpenWatch: () -> Unit = {},
    onOpenAlerts: () -> Unit = {},
    onDevModeHelp: () -> Unit = {},
    initialPage: SettingsPage = if (initialOffStep > 0) SettingsPage.MONITORING else SettingsPage.MAIN,
    syncLabel: String = "Saved on this phone",
    retrySync: (() -> Unit)? = null,
    emergencyStatus: String = "Contacts, alerts and SOS",
    onExitPage: (() -> Unit)? = null,
) {
    var editingPrompt by rememberSaveable { mutableStateOf(false) }
    var offStep by rememberSaveable { mutableIntStateOf(initialOffStep) }
    var offAllDay by rememberSaveable { mutableStateOf(initialOffAllDay) }
    var heartOff by rememberSaveable { mutableStateOf(false) }
    val colors = HeartlineTheme.colors
    val open = rememberOpenLink()
    var picker by remember { mutableStateOf<Picker?>(null) }
    var page by rememberSaveable(initialPage) { mutableStateOf(initialPage) }
    val back: (() -> Unit)? = if (page == SettingsPage.MAIN) null else {
        { if (onExitPage != null) onExitPage() else page = SettingsPage.MAIN }
    }
    if (back != null) BackHandler(onBack = back)
    val scroll = if (page == SettingsPage.MAIN) listState else key(page) { rememberLazyListState() }
    ReachabilityScaffold(title = stringResource(page.title), listState = scroll, onBack = back) {
        when (page) {
            SettingsPage.MAIN -> item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    com.heartline.phone.ui.theme.AppearanceCard()
                    SettingsMenu(watchConnected, updatesSubtitle ?: buildLabel(versionName), onProfile, emergencyStatus) { page = it }
                }
            }
            SettingsPage.ACCESS -> item { com.heartline.phone.emergency.AccessReview() }
            SettingsPage.DEVICES -> {
                item {
                    com.heartline.phone.ui.onboarding.Illustration(com.heartline.phone.ui.onboarding.Scene.DEVICES, 108)
                    WatchLinkCard(watchLink, onWatch, onOpenWatch, Modifier.gutter())
                }
                item {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow("Run diagnostics", subtitle = "Phone · $versionName\nWatch · ${watchVersion ?: "Unknown"}\n${watchLink?.details.orEmpty()}",
                            subtitleMaxLines = Int.MAX_VALUE, onClick = onTestLink)
                        if (watchConnected != true) {
                            CardRow("Check Google services", subtitle = "Check that Google Play services and Play Store are installed and enabled.", subtitleMaxLines = Int.MAX_VALUE, onClick = {
                                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)) }
                            })
                        }
                        CardRow("Export logs", showDivider = false, onClick = onDiagnostics)
                    }
                }
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(
                            stringResource(R.string.pref_sensors),
                            subtitle = stringResource(R.string.pref_guide_setup),
                            subtitleMaxLines = Int.MAX_VALUE,
                            showDivider = true,
                            onClick = onDevModeHelp,
                        )
                        CardRow(stringResource(R.string.updates_watch), onClick = onUpdates)
                    }
                }
            }
            SettingsPage.MONITORING -> {
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        SwitchRow(
                            stringResource(R.string.settings_heart_monitoring),
                            subtitle = stringResource(if (monitor.heartMonitoring) R.string.settings_heart_monitoring_summary else R.string.settings_heart_monitoring_off),
                            leading = { IconBadge(Icons.Rounded.NotificationsActive, colors.heartRate) },
                            checked = monitor.heartMonitoring,
                            onChange = {
                                    if (it) {
                                        onChange(SettingChange.HeartMonitoring(true))
                                    } else {
                                        offAllDay = false
                                        offStep = 1
                                    }
                            },
                            showDivider = monitor.heartMonitoring,
                        )
                        CardRow(syncLabel, onClick = retrySync)
                    }
                }
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        SwitchRow(
                            stringResource(R.string.settings_background_hr),
                            subtitle = stringResource(R.string.settings_background_hr_summary),
                            leading = { IconBadge(Icons.Rounded.MonitorHeart, colors.heartRate) },
                            checked = monitor.backgroundHeartRate,
                            onChange = {
                                when {
                                    it -> onChange(SettingChange.AllDayHeartRate(true))
                                    monitor.heartActive -> {
                                        offAllDay = true
                                        offStep = 1
                                    }
                                    else -> onChange(SettingChange.AllDayHeartRate(false))
                                }
                            },
                            showDivider = true,
                        )
                        // Each part on its own, under the master switch.
                        SwitchRow(
                            stringResource(R.string.settings_part_heart),
                            enabled = monitor.heartMonitoring,
                            subtitle = stringResource(R.string.settings_part_heart_summary),
                            leading = { IconBadge(Icons.Rounded.MonitorHeart, colors.heartRate) },
                            checked = monitor.heartAlerts,
                            onChange = { if (it) onChange(SettingChange.HeartPart(true)) else heartOff = true },
                            showDivider = true,
                        )
                        SwitchRow(
                            stringResource(R.string.settings_part_spo2),
                            enabled = monitor.heartMonitoring,
                            subtitle = stringResource(
                                if (monitor.spo2Interval == 30) R.string.settings_part_spo2_summary_often else R.string.settings_part_spo2_summary,
                            ),
                            leading = { IconBadge(Icons.Rounded.WaterDrop, colors.spo2) },
                            checked = monitor.spo2Monitoring,
                            onChange = { onChange(SettingChange.Spo2Part(it)) },
                            showDivider = true,
                        )

                        SwitchRow(
                            stringResource(R.string.settings_spo2_often),
                            enabled = monitor.spo2Active,
                            subtitle = stringResource(R.string.settings_spo2_often_text),
                            leading = { Spacer(Modifier.size(40.dp)) },
                            checked = monitor.spo2Interval == 30,
                            onChange = { onChange(SettingChange.Spo2Often(it)) },
                            showDivider = true,
                        )
                        SwitchRow(
                            stringResource(R.string.setup_spo2_sleep), checked = monitor.spo2InSleep,
                            enabled = monitor.spo2Active, onChange = { onChange(SettingChange.SleepOxygen(it)) }, showDivider = true,
                        )
                        SwitchRow(
                            stringResource(R.string.settings_part_temp),
                            enabled = monitor.heartMonitoring,
                            subtitle = stringResource(R.string.settings_part_temp_summary),
                            leading = { IconBadge(Icons.Rounded.Thermostat, colors.temp) },
                            checked = monitor.skinTempMonitoring,
                            onChange = { onChange(SettingChange.TempPart(it)) },
                            showDivider = true,
                        )
                        SwitchRow(
                            stringResource(R.string.settings_part_stress),
                            enabled = monitor.heartMonitoring && !monitor.health.hrvUnreadable,
                            subtitle = stringResource(
                                if (monitor.health.hrvUnreadable) R.string.settings_part_stress_unavailable else R.string.settings_part_stress_summary,
                            ),
                            leading = { IconBadge(Icons.Rounded.SelfImprovement, colors.metric(Metric.STRESS)) },
                            checked = monitor.stressMonitoring && !monitor.health.hrvUnreadable,
                            onChange = { onChange(SettingChange.StressPart(it)) },
                            showDivider = true,
                        )
                    }
                }
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(stringResource(R.string.setup_sleep_hours), leading = { IconBadge(Icons.Rounded.Bedtime, colors.bp) },
                            subtitle = scheduleLabel(MonitoringSetup.Hours(monitor.sleepStartMinute, monitor.sleepEndMinute)),
                            onClick = { picker = Picker.Sleep }, showDivider = true)
                        CardRow(
                            stringResource(R.string.settings_sensitivity),
                            subtitle = stringResource(monitor.alertSensitivity.label),
                            leading = { Spacer(Modifier.size(40.dp)) },
                            showDivider = true,
                            onClick = { picker = Picker.Sensitivity },
                        )
                        CardRow(
                            stringResource(R.string.settings_your_limits),
                            subtitle = listOfNotNull(
                                when {
                                    !monitor.heartAlerts -> null
                                    heartLimits == null -> stringResource(R.string.settings_limits_waiting)
                                    heartLimits.learning -> stringResource(R.string.settings_limits_learning, heartLimits.high, heartLimits.low)
                                    else -> stringResource(R.string.settings_limits_summary, heartLimits.restNormal, heartLimits.high, heartLimits.low, heartLimits.sleepLow, heartLimits.exerciseMax)
                                },
                                vitalsLimits?.takeIf { monitor.spo2Monitoring }?.let { stringResource(R.string.settings_limits_spo2, it.spo2Low, it.spo2NightNormal) },
                                vitalsLimits?.takeIf { monitor.temperatureNotices }?.let {
                                    if (monitor.temperatureFahrenheit) {
                                        stringResource(R.string.pref_temp_f, "%.1f".format(it.tempRise * 1.8))
                                    } else {
                                        stringResource(R.string.settings_limits_temp, "%.1f".format(it.tempRise))
                                    }
                                 },
                                stressLimits?.usualRmssd?.takeIf { monitor.stressActive }?.let { stringResource(R.string.settings_limits_stress, it.toInt()) },
                            ).joinToString("\n"),
                            leading = { Spacer(Modifier.size(40.dp)) },
                            subtitleMaxLines = Int.MAX_VALUE,
                            showDivider = true,
                        )
                        CardRow(
                            stringResource(R.string.settings_health_answers),
                            subtitle = stringResource(if (monitor.health.answered) R.string.settings_health_answers_set else R.string.settings_health_answers_none),
                            leading = { Spacer(Modifier.size(40.dp)) },
                            onClick = onHealthAnswers,
                        )
                    }
                }
                item {
                    Text(
                        stringResource(R.string.settings_sync_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 28.dp),
                    )
                }
            }
            SettingsPage.NOTIFICATIONS -> {
                item {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    RoundedCard(Modifier.gutter()) {
                        CardRow("Emergency contacts", subtitle = "SMS alerts, requests for help and practice", leading = { IconBadge(Icons.Rounded.NotificationsActive, colors.heartRate) }, onClick = { ctx.startActivity(ctx.openHelp()) })
                    }
                }
                item { SettingsHint(stringResource(R.string.pref_notices_mode)) }
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(
                            stringResource(R.string.pref_alerts_inbox),
                            leading = { IconBadge(Icons.Rounded.NotificationsActive, colors.heartRate) },
                            showDivider = true,
                            onClick = onOpenAlerts,
                        )
                        CardRow(
                            stringResource(R.string.setup_quiet_hours),
                            subtitle = scheduleLabel(MonitoringSetup.Hours(monitor.quietStartMinute, monitor.quietEndMinute)),
                            onClick = { picker = Picker.Quiet },
                            showDivider = true,
                        )
                        SwitchRow(
                            stringResource(R.string.settings_stress_notifications),
                            checked = monitor.stressActive && monitor.stressNotifications,
                            enabled = monitor.stressActive,
                            subtitle = when {
                                monitor.health.hrvUnreadable -> stringResource(R.string.settings_part_stress_unavailable)
                                !monitor.stressActive -> stringResource(R.string.pref_no_stress)
                                else -> stringResource(R.string.setup_stress_notifications_text)
                            },
                            onChange = { onChange(SettingChange.StressNotifications(it)) },
                        )
                    }
                }
                item { SectionHeader(stringResource(R.string.settings_reminders_section)) }
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        SwitchRow(
                            stringResource(R.string.settings_reminders),
                            subtitle = stringResource(R.string.settings_calibration_reminder_summary),
                            leading = { IconBadge(Icons.Rounded.Speed, colors.bp) },
                            checked = monitor.calibrationReminder,
                            onChange = { onChange(SettingChange.CalibrationReminder(it)) },
                            showDivider = true,
                        )
                        SwitchRow(
                            stringResource(R.string.settings_daily_reminder),
                            subtitle = stringResource(R.string.pref_daily_hint),
                            leading = { IconBadge(Icons.Rounded.Alarm, colors.primary) },
                            checked = monitor.dailyReminder,
                            onChange = { onChange(SettingChange.DailyReminder(it)) },
                            showDivider = true,
                        )
                        if (monitor.dailyReminder) {
                            CardRow(
                                stringResource(R.string.pref_daily_time),
                                subtitle = formatMinute(monitor.dailyReminderMinute),
                                onClick = { picker = Picker.Time },
                                showDivider = true,
                            )
                        }
                        SwitchRow(
                            stringResource(R.string.settings_weekly_summary),
                            subtitle = stringResource(R.string.pref_week_time, formatMinute(19 * 60)),
                            leading = { IconBadge(Icons.Rounded.CalendarMonth, colors.spo2) },
                            checked = monitor.weeklySummary,
                            onChange = { onChange(SettingChange.WeeklySummary(it)) },
                        )
                    }
                }

                item { SectionHeader(stringResource(R.string.pref_system_controls)) }
                item { NotificationControls() }
                item { SettingsHint(stringResource(R.string.pref_channels_hint)) }
                item { SettingsHint(stringResource(R.string.pref_notices_watch)) }
                item { SettingsHint(stringResource(R.string.pref_notices_legacy)) }
            }
            SettingsPage.PERSONAL -> {
                item { SectionHeader(stringResource(R.string.settings_personal)) }
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        SwitchRow(
                            stringResource(R.string.settings_name_on_watch),
                            subtitle = stringResource(R.string.settings_name_on_watch_summary),
                            leading = { IconBadge(Icons.Rounded.Face, colors.primary) },
                            checked = monitor.showNameOnWatch,
                            onChange = { onChange(SettingChange.NameOnWatch(it)) },
                            showDivider = true,
                        )
                        SwitchRow(
                            stringResource(R.string.settings_name_on_widgets),
                            subtitle = stringResource(R.string.settings_name_on_widgets_summary),
                            leading = { Spacer(Modifier.size(40.dp)) },
                            checked = monitor.showNameOnWidgets,
                            onChange = { onChange(SettingChange.NameOnWidgets(it)) },
                            showDivider = true,
                        )
                        SwitchRow(
                            stringResource(R.string.settings_celebrations),
                            subtitle = stringResource(R.string.settings_celebrations_summary),
                            leading = { IconBadge(Icons.Rounded.Celebration, colors.body) },
                            checked = monitor.celebrations,
                            onChange = { onChange(SettingChange.Celebrations(it)) },
                            showDivider = true,
                        )
                        CardRow(
                            stringResource(R.string.settings_daily_goal),
                            subtitle = monitor.dailyGoal.map { stringResource(it.title) }.joinToString(", ").ifEmpty { stringResource(R.string.state_off) },
                            leading = { IconBadge(Icons.Rounded.TaskAlt, colors.primary) },
                            showDivider = true,
                            onClick = { picker = Picker.Goal },
                        )
                        CardRow(
                            stringResource(R.string.settings_accent),
                            subtitle = stringResource(monitor.accent.label),
                            leading = {
                                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(22.dp).clip(CircleShape).background(Color(monitor.accent.argb)))
                                }
                            },
                            onClick = { picker = Picker.AccentPick },
                        )
                    }
                }
                item { SectionHeader(stringResource(R.string.settings_watch_section)) }
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        SwitchRow(
                            stringResource(R.string.settings_haptics),
                            leading = { IconBadge(Icons.Rounded.Vibration, colors.primary) },
                            checked = monitor.haptics,
                            onChange = { onChange(SettingChange.Haptics(it)) },
                            showDivider = true,
                        )
                        SwitchRow(
                            stringResource(R.string.settings_live_wave),
                            subtitle = stringResource(R.string.settings_live_wave_summary),
                            leading = { IconBadge(Icons.AutoMirrored.Rounded.ShowChart, colors.ecg) },
                            checked = monitor.liveWave,
                            onChange = { onChange(SettingChange.LiveWave(it)) },
                        )
                    }
                }

                item { SectionHeader(stringResource(R.string.pref_units)) }
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(
                            stringResource(R.string.settings_temperature_unit),
                            subtitle = stringResource(if (monitor.temperatureFahrenheit) R.string.unit_fahrenheit else R.string.unit_celsius),
                            leading = { IconBadge(Icons.Rounded.Straighten, colors.onSurfaceVariant) },
                            onClick = { picker = Picker.Temperature },
                        )
                    }
                }
            }
            SettingsPage.SHORTCUTS -> {
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(
                            stringResource(R.string.pref_widget_title),
                            subtitle = stringResource(R.string.pref_widget_hint),
                            subtitleMaxLines = Int.MAX_VALUE,
                        )
                    }
                }
                item { SectionHeader(stringResource(R.string.settings_quick_tiles)) }
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(
                            stringResource(R.string.settings_quick_tiles),
                            subtitle = stringResource(R.string.pref_add_tiles_hint),
                            subtitleMaxLines = Int.MAX_VALUE,
                            leading = { IconBadge(Icons.Rounded.Dashboard, colors.primary) },
                            trailing = {
                                TextButton(onClick = onAddQuickTiles) { Text(stringResource(R.string.settings_quick_tiles_add)) }
                            },
                            showDivider = true,
                        )
                        CardRow(
                            stringResource(R.string.settings_quick_tile_measure),
                            subtitle = stringResource(quickTileMetric.title),
                            leading = { Spacer(Modifier.size(40.dp)) },
                            onClick = { picker = Picker.QuickTile },
                        )
                    }
                }
            }
            SettingsPage.SHARING -> {
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(
                            stringResource(R.string.settings_report_name),
                            subtitle = stringResource(sharing.reportName.label),
                            leading = { IconBadge(Icons.Rounded.Badge, colors.primary) },
                            showDivider = true,
                            onClick = { picker = Picker.Name },
                        )
                        SwitchRow(
                            stringResource(R.string.ai_shortcuts),
                            leading = { IconBadge(Icons.Rounded.AutoAwesome, colors.primary) },
                            checked = sharing.aiEnabled, onChange = onAiEnabled,
                        )
                        var choosing by rememberSaveable { mutableStateOf(false) }
                        val languages = listOf("auto", "device") + java.util.Locale.getISOLanguages().sortedBy { java.util.Locale.forLanguageTag(it).displayLanguage }
                        val automatic = stringResource(R.string.ai_auto)
                        val device = stringResource(R.string.ai_device)
                        fun language(code: String) = when (code) {
                            "auto" -> automatic
                            "device" -> device
                            else -> java.util.Locale.forLanguageTag(code).displayLanguage
                        }
                        CardRow(
                            stringResource(R.string.ai_language), subtitle = language(sharing.language),
                            leading = { IconBadge(Icons.Rounded.Language, colors.primary) },
                            showDivider = true, onClick = { choosing = true },
                        )
                        if (choosing) AlertDialog(
                            onDismissRequest = { choosing = false },
                            title = { Text(stringResource(R.string.ai_language)) },
                            text = {
                                androidx.compose.foundation.lazy.LazyColumn {
                                    items(languages.size) { i ->
                                        val code = languages[i]
                                        TextButton(onClick = { choosing = false; onAiLanguage(code) }, modifier = Modifier.fillMaxWidth()) {
                                            Text(language(code) + if (code == sharing.language) " ✓" else "")
                                        }
                                    }
                                }
                            }, confirmButton = {},
                        )
                        CardRow(
                            stringResource(R.string.settings_ai_prompt),
                            subtitle = sharing.prompt ?: stringResource(R.string.settings_ai_prompt_default),
                            leading = { IconBadge(Icons.Rounded.AutoAwesome, colors.primary) },
                            showDivider = true,
                            onClick = { editingPrompt = true },
                        )
                        SwitchRow(
                            stringResource(R.string.settings_ai_attach_pdf),
                            leading = { IconBadge(Icons.Rounded.PictureAsPdf, colors.onSurfaceVariant) },
                            checked = sharing.attachPdf,
                            onChange = { onAiAttachPdf(it) },
                        )
                    }
                }
            }
            SettingsPage.DATA -> {
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(
                            stringResource(R.string.settings_export),
                            leading = { IconBadge(Icons.Rounded.Download, colors.onSurfaceVariant) },
                            showDivider = true,
                            onClick = onExport,
                        )
                        com.heartline.phone.ui.diagnostics.DataManagement(onDeleteAll)
                    }
                }
            }
            SettingsPage.HELP -> {
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(
                            stringResource(R.string.diag_export_logs),
                            subtitle = stringResource(if (diagnosticLogs) R.string.diag_settings_on else R.string.diag_settings_off),
                            leading = { IconBadge(Icons.Rounded.BugReport, colors.primary) },
                            showDivider = true,
                            onClick = onDiagnostics,
                        )
                        CardRow(
                            stringResource(R.string.about_community),
                            subtitle = stringResource(R.string.about_community_sub),
                            leading = { IconBadge(Icons.Rounded.Forum, colors.onSurfaceVariant) },
                            showDivider = true,
                            onClick = { open(AppInfo.COMMUNITY_URL) },
                        )
                        CardRow(
                            stringResource(R.string.about_source_code),
                            subtitle = AppInfo.REPO_URL.removePrefix("https://"),
                            leading = { IconBadge(Icons.Rounded.Code, colors.onSurfaceVariant) },
                            onClick = { open(AppInfo.REPO_URL) },
                        )
                    }
                }
            }
            SettingsPage.ABOUT -> {
                item {
                    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
                        CardRow(
                            stringResource(R.string.settings_about),
                            subtitle = stringResource(R.string.settings_licenses),
                            leading = { IconBadge(Icons.Rounded.Info, colors.onSurfaceVariant) },
                            showDivider = true,
                            onClick = onAbout,
                        )
                        CardRow(
                            stringResource(R.string.updates_title),
                            subtitle = updatesSubtitle ?: buildLabel(versionName),
                            leading = { IconBadge(Icons.Rounded.SystemUpdate, colors.onSurfaceVariant) },
                            onClick = onUpdates,
                        )
                    }
                }
            }
        }
    }

    if (editingPrompt) {
        val default = ""
        var text by rememberSaveable { mutableStateOf(sharing.prompt ?: default) }
        AlertDialog(
            onDismissRequest = { editingPrompt = false },
            title = { Text(stringResource(R.string.settings_ai_prompt)) },
            text = { OutlinedTextField(text, { text = it.take(500) }, minLines = 3, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = {
                    onAiPrompt(text.takeIf { it.isNotBlank() && it != default })
                    editingPrompt = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { editingPrompt = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (heartOff) {
        AlertDialog(
            onDismissRequest = { heartOff = false },
            title = { Text(stringResource(R.string.heart_part_off_title)) },
            text = { Text(stringResource(R.string.heart_part_off_text)) },
            confirmButton = {
                TextButton(onClick = {
                    heartOff = false
                    onChange(SettingChange.HeartPart(false))
                }) { Text(stringResource(R.string.action_turn_off), color = colors.statusAlert) }
            },
            dismissButton = { TextButton(onClick = { heartOff = false }) { Text(stringResource(R.string.action_keep_on)) } },
        )
    }
    if (offStep > 0) {
        val first = offStep == 1
        AlertDialog(
            onDismissRequest = { offStep = 0 },
            title = {
                Text(
                    stringResource(
                        when {
                            !first -> R.string.monitoring_off_sure_title
                            offAllDay -> R.string.all_day_off_title
                            else -> R.string.monitoring_off_title
                        },
                    ),
                )
            },
            text = {
                Text(
                    stringResource(
                        when {
                            first && offAllDay -> R.string.all_day_off_list
                            first -> R.string.monitoring_off_list
                            offAllDay -> R.string.all_day_off_sure_text
                            else -> R.string.monitoring_off_sure_text
                        },
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (first) {
                        offStep = 2
                    } else {
                        offStep = 0
                        onChange(if (offAllDay) SettingChange.AllDayHeartRate(false) else SettingChange.HeartMonitoring(false))
                    }
                }) {
                    Text(stringResource(if (first) R.string.action_continue else R.string.action_turn_off), color = if (first) colors.primary else colors.statusAlert)
                }
            },
            dismissButton = {
                TextButton(onClick = { offStep = 0 }) { Text(stringResource(if (first) R.string.action_cancel else R.string.action_keep_on)) }
            },
        )
    }
    when (picker) {
        Picker.Sensitivity -> ChoiceDialog(
            stringResource(R.string.settings_sensitivity),
            AlertSensitivity.entries.map { stringResource(it.label) to it },
            monitor.alertSensitivity,
            onDismiss = { picker = null },
        ) { onChange(SettingChange.Sensitivity(it)) }
        Picker.Temperature -> ChoiceDialog(
            stringResource(R.string.settings_temperature_unit),
            listOf(stringResource(R.string.unit_celsius) to false, stringResource(R.string.unit_fahrenheit) to true),
            monitor.temperatureFahrenheit,
            onDismiss = { picker = null },
        ) { onChange(SettingChange.Fahrenheit(it)) }
        Picker.Goal -> GoalDialog(monitor.dailyGoal, onDismiss = { picker = null }) { onChange(SettingChange.Goal(it)) }
        Picker.AccentPick -> ChoiceDialog(
            stringResource(R.string.settings_accent),
            Accent.entries.map { stringResource(it.label) to it },
            monitor.accent,
            onDismiss = { picker = null },
        ) { onChange(SettingChange.AccentColour(it)) }
        Picker.QuickTile -> ChoiceDialog(
            stringResource(R.string.settings_quick_tile_measure),
            QuickTilePrefs.choices.map { stringResource(it.title) to it },
            quickTileMetric,
            onDismiss = { picker = null },
        ) { onQuickTileMetric(it) }
        Picker.Name -> ChoiceDialog(
            stringResource(R.string.settings_report_name),
            ReportName.entries.map { stringResource(it.label) to it },
            sharing.reportName,
            onDismiss = { picker = null },
        ) { onReportName(it) }
        Picker.Sleep -> SchedulePicker(stringResource(R.string.setup_sleep_hours), MonitoringSetup.SLEEP_CHOICES,
            MonitoringSetup.Hours(monitor.sleepStartMinute, monitor.sleepEndMinute), { picker = null }) { onChange(SettingChange.SleepHours(it)) }
        Picker.Quiet -> SchedulePicker(stringResource(R.string.setup_quiet_hours), MonitoringSetup.QUIET_CHOICES,
            MonitoringSetup.Hours(monitor.quietStartMinute, monitor.quietEndMinute), { picker = null }) { onChange(SettingChange.QuietHours(it)) }
        Picker.Time -> {
            val state = rememberTimePickerState(monitor.dailyReminderMinute / 60, monitor.dailyReminderMinute % 60)
            AlertDialog(
                onDismissRequest = { picker = null },
                title = { Text(stringResource(R.string.settings_daily_reminder)) },
                text = { Column(Modifier.verticalScroll(rememberScrollState())) { TimePicker(state) } },
                confirmButton = {
                    TextButton(onClick = {
                        onChange(SettingChange.DailyReminderTime(state.hour * 60 + state.minute))
                        picker = null
                    }) { Text(stringResource(R.string.action_done)) }
                },
                dismissButton = { TextButton(onClick = { picker = null }) { Text(stringResource(R.string.action_cancel)) } },
            )
        }
        null -> Unit
    }
}

/** "Version 0.0.2.102-dev.57 · Development build" (beta and dev builds say which they are). */
@Composable
private fun buildLabel(versionName: String): String {
    val version = stringResource(R.string.settings_version, versionName)
    return when (AppVersion.parse(versionName)?.channel) {
        AppVersion.Channel.DEV -> "$version · ${stringResource(R.string.build_dev)}"
        AppVersion.Channel.BETA -> "$version · ${stringResource(R.string.build_beta)}"
        else -> version
    }
}

internal val AlertSensitivity.label: Int get() = when (this) {
    AlertSensitivity.LOW -> R.string.sensitivity_low
    AlertSensitivity.STANDARD -> R.string.sensitivity_standard
    AlertSensitivity.HIGH -> R.string.sensitivity_high
}

private val ReportName.label: Int get() = when (this) {
    ReportName.PREFERRED_NAME -> R.string.report_name_preferred
    ReportName.FULL_NAME -> R.string.report_name_full
    ReportName.NONE -> R.string.report_name_none
}

private fun formatMinute(minute: Int): String =
    LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

private val Accent.label: Int get() = when (this) {
    Accent.BLUE -> R.string.accent_blue
    Accent.VIOLET -> R.string.accent_violet
    Accent.TEAL -> R.string.accent_teal
    Accent.ROSE -> R.string.accent_rose
    Accent.AMBER -> R.string.accent_amber
    Accent.GREEN -> R.string.accent_green
}

/** Which measurements count as today's check-ins (several can be chosen). */
@Composable
private fun GoalDialog(selected: List<Metric>, onDismiss: () -> Unit, onSave: (List<Metric>) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(selected) }
    val order = QuickTilePrefs.choices
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_daily_goal)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.settings_daily_goal_text), style = MaterialTheme.typography.bodyMedium)
                if (chosen.isEmpty()) Text(stringResource(R.string.pref_no_goals), color = HeartlineTheme.colors.statusAlert)
                order.forEach { m ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(m in chosen, role = Role.Checkbox) {
                                chosen = if (it) order.filter { option -> option in chosen || option == m } else chosen - m
                            },
                    ) {
                        Checkbox(checked = m in chosen, onCheckedChange = null, modifier = Modifier.padding(end = 14.dp))
                        Text(stringResource(m.title), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = {
                onSave(chosen)
                onDismiss()
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Single-choice list in a dialog (One UI style radio list). */
@Composable
internal fun <T> ChoiceDialog(title: String, options: List<Pair<String, T>>, selected: T, onDismiss: () -> Unit, onSelect: (T) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (label, value) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(value == selected, role = Role.RadioButton) {
                                onSelect(value)
                                onDismiss()
                            }
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(selected = value == selected, onClick = null, modifier = Modifier.padding(end = 14.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun OneUiSwitch(checked: Boolean, onChange: (Boolean) -> Unit) = OneUiSwitch(checked, onChange, true)

@Composable
internal fun OneUiSwitch(checked: Boolean, onChange: ((Boolean) -> Unit)?, enabled: Boolean) {
    val colors = HeartlineTheme.colors
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.background,
            checkedTrackColor = colors.statusNormal,
            checkedBorderColor = colors.statusNormal,
            uncheckedBorderColor = colors.onSurfaceVariant,
            uncheckedThumbColor = colors.onSurfaceVariant,
            uncheckedTrackColor = colors.surfaceVariant,
        ),
    )
}
