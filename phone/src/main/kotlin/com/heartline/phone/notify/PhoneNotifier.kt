// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.heartline.datalayer.DeepLinks
import com.heartline.shared.nav.EntryLinks
import com.heartline.shared.nav.EntrySource
import com.heartline.shared.sync.SetupTarget
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.heartline.phone.MainActivity
import com.heartline.phone.R
import com.heartline.shared.bp.BpSafety
import com.heartline.shared.hr.AlertKind
import com.heartline.shared.hr.HealthAlert
import com.heartline.shared.hr.HeartTrend
import com.heartline.shared.hr.VitalAlert
import com.heartline.shared.hr.HrContext
import com.heartline.shared.model.Temperature

/** Phone fallback for health events, plus reminders, device requests and updates. */
class PhoneNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DEVICES, context.getString(R.string.channel_link_requests), NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATES, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun alert(alert: HealthAlert, fahrenheit: Boolean = false): Boolean {
        if (!canNotify(CHANNEL_ALERTS)) return false
        val text = alertText(context, alert, fahrenheit)
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_heart)
            .setContentTitle(title(context, alert))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setWhen(alert.atMs)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setLocalOnly(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openPending(alert.id.hashCode(), "alerts/${alert.id}"))
            .build()
        return try {
            manager.notify(alert.id, 0, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun dismiss(id: String) = manager.cancel(id, 0)

    /** Fallback for a watch "open on phone" request when the direct launch didn't happen. */
    fun setupRequest(target: SetupTarget) {
        if (!canNotify(CHANNEL_DEVICES)) return
        val (title, text) = when (target) {
            SetupTarget.PROFILE -> R.string.setup_notif_profile_title to R.string.setup_notif_profile_text
            SetupTarget.BP_CALIBRATION -> R.string.setup_notif_calibration_title to R.string.setup_notif_calibration_text
            SetupTarget.DEV_MODE_HELP -> R.string.setup_notif_devmode_title to R.string.setup_notif_devmode_text
            SetupTarget.HOME -> R.string.setup_notif_home_title to R.string.setup_notif_home_text
        }
        val open = PendingIntent.getActivity(
            context,
            target.ordinal + 100,
            Intent(Intent.ACTION_VIEW, Uri.parse(DeepLinks.phone(EntryLinks.tag(target.phoneRoute, EntrySource.NOTIFICATION))), context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            SETUP_ID,
            NotificationCompat.Builder(context, CHANNEL_DEVICES)
                .setLocalOnly(true)
                .setSmallIcon(R.drawable.ic_heart)
                .setContentTitle(context.getString(title))
                .setContentText(context.getString(text))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .build(),
        )
    }

    fun calibrationReminder(daysLeft: Int) = simple(
        CALIBRATION_ID,
        context.getString(R.string.reminder_calibration_title),
        context.resources.getQuantityString(R.plurals.reminder_calibration_text, daysLeft, daysLeft),
        SetupTarget.BP_CALIBRATION.phoneRoute,
    )

    fun updateAvailable(version: String, beta: Boolean) = simple(
        UPDATE_ID,
        context.getString(if (beta) R.string.update_notif_beta_title else R.string.update_notif_title, version),
        context.getString(R.string.update_notif_text),
        UPDATES_ROUTE,
        CHANNEL_UPDATES,
    )

    /** The update download's ongoing notification (the foreground job's), with a Cancel action. */
    fun updateDownloading(version: String, done: Long, total: Long, cancel: PendingIntent): Notification {
        val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
        return NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.update_notif_downloading_title, version))
            .setContentText(if (total > 0) context.getString(R.string.update_notif_downloading_text, percent) else null)
            .setProgress(100, percent, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending(UPDATE_PROGRESS_ID, UPDATES_ROUTE))
            .addAction(0, context.getString(R.string.update_notif_cancel), cancel)
            .build()
    }

    /** A downloaded and verified update: tap to install (opens the app, which starts the installer). */
    fun updateReady(version: String) {
        manager.cancel(UPDATE_ID)
        simple(
            UPDATE_READY_ID,
            context.getString(R.string.update_notif_ready_title, version),
            context.getString(R.string.update_notif_ready_text),
            UPDATES_INSTALL_ROUTE,
            CHANNEL_UPDATES,
        )
    }

    fun cancelUpdateReady() = manager.cancel(UPDATE_READY_ID)

    /**
     * The installer asks to confirm while Heartline is in the background, where Android doesn't let
     * it open the confirmation itself: the notification opens it.
     */
    fun installConfirm(confirm: Intent) {
        if (!canNotify(CHANNEL_UPDATES)) return
        val open = PendingIntent.getActivity(context, UPDATE_READY_ID, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.cancel(UPDATE_READY_ID)
        manager.notify(
            UPDATE_READY_ID,
            NotificationCompat.Builder(context, CHANNEL_UPDATES)
                .setSmallIcon(R.drawable.ic_heart)
                .setContentTitle(context.getString(R.string.update_notif_confirm_title))
                .setContentText(context.getString(R.string.update_notif_confirm_text))
                .setAutoCancel(true)
                .setContentIntent(open)
                .build(),
        )
    }

    /** The installer failed; the downloaded file is kept, so trying again doesn't download. */
    fun installFailed() = simple(
        UPDATE_READY_ID,
        context.getString(R.string.update_notif_failed_title),
        context.getString(R.string.update_notif_failed_text),
        UPDATES_ROUTE,
        CHANNEL_UPDATES,
    )

    fun weeklySummary(title: String, text: String, day: Long = java.time.LocalDate.now().toEpochDay()) =
        simple(WEEKLY_ID, title, text, "reports/$day")

    fun dailyReminder() = simple(
        DAILY_ID,
        context.getString(R.string.reminder_daily_title),
        context.getString(R.string.reminder_daily_text),
        SetupTarget.HOME.phoneRoute,
    )

    private fun canNotify(channel: String) =
        manager.areNotificationsEnabled() && manager.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE &&
            (android.os.Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun openPending(id: Int, route: String) = PendingIntent.getActivity(
        context,
        id,
        Intent(Intent.ACTION_VIEW, Uri.parse(DeepLinks.phone(EntryLinks.tag(route, EntrySource.NOTIFICATION))), context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun simple(id: Int, title: String, text: String, route: String, channel: String = CHANNEL_REMINDERS) {
        if (!canNotify(channel)) return
        val open = openPending(id, route)
        manager.notify(
            id,
            NotificationCompat.Builder(context, channel)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setLocalOnly(channel == CHANNEL_UPDATES)
                .setSmallIcon(R.drawable.ic_heart)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(open)
                .build(),
        )
    }

    companion object {
        fun title(context: Context, alert: HealthAlert): String {
            val sys = alert.bpSystolic
            val dia = alert.bpDiastolic
            if (sys == null || dia == null) return context.getString(alertTitle(alert))
            val high = BpSafety.of(sys, dia) == BpSafety.VERY_HIGH
            return context.getString(if (high) R.string.alert_bp_high_title else R.string.alert_bp_low_title, sys, dia)
        }

        fun alertTitle(alert: HealthAlert) = when (alert.vital) {
            VitalAlert.SPO2_LOW -> R.string.alert_spo2_low_title
            VitalAlert.SPO2_NIGHTS -> R.string.alert_spo2_nights_title
            VitalAlert.TEMPERATURE -> R.string.alert_temp_title
            VitalAlert.COMBINED -> R.string.alert_combined_title
            VitalAlert.STRESS -> R.string.alert_stress_title
            null -> trendTitle(alert)
        }

        private fun trendTitle(alert: HealthAlert) = when (alert.trend) {
            HeartTrend.ELEVATED_RESTING -> R.string.alert_trend_title
            HeartTrend.HIGH_NORMAL -> R.string.alert_high_normal_title
            HeartTrend.POSTURAL_RISE -> R.string.alert_postural_title
            null -> alertTitle(alert.kind)
        }

        fun alertTitle(kind: AlertKind) = when (kind) {
            AlertKind.IRREGULAR_RHYTHM -> R.string.alert_irn_title
            AlertKind.HIGH_HEART_RATE -> R.string.alert_high_title
            AlertKind.LOW_HEART_RATE -> R.string.alert_low_title
        }

        /** The alert's text, naming the limit crossed and what the wearer was doing when known. */
        fun alertText(context: Context, alert: HealthAlert, fahrenheit: Boolean = false): String {
            val sys = alert.bpSystolic
            val dia = alert.bpDiastolic
            if (sys != null && dia != null) {
                val high = BpSafety.of(sys, dia) == BpSafety.VERY_HIGH
                return context.getString(if (high) R.string.bp_safety_high else R.string.bp_safety_low)
            }
            val bpm = alert.bpm ?: 0
            val limit = alert.threshold
            val normal = alert.normal
            fun percent(n: Int) = if (n <= 0) 0 else kotlin.math.abs(bpm - n) * 100 / n
            val change = alert.value?.let { Temperature.format(it.toDouble(), fahrenheit, delta = true).removePrefix("+") } ?: ""
            when (alert.vital) {
                VitalAlert.SPO2_LOW -> return context.getString(R.string.alert_spo2_low_text, bpm, limit ?: 90)
                VitalAlert.STRESS -> return context.getString(R.string.alert_stress_text)
                VitalAlert.SPO2_NIGHTS -> return context.getString(R.string.alert_spo2_nights_text)
                VitalAlert.TEMPERATURE -> return context.getString(R.string.alert_temp_text, change)
                VitalAlert.COMBINED -> return context.getString(R.string.alert_combined_text, change)
                null -> Unit
            }
            when (alert.trend) {
                HeartTrend.ELEVATED_RESTING -> return context.getString(R.string.alert_trend_text, bpm, normal ?: 0)
                HeartTrend.HIGH_NORMAL -> return context.getString(R.string.alert_high_normal_text, bpm)
                HeartTrend.POSTURAL_RISE -> return context.getString(R.string.alert_postural_text, alert.value?.toInt() ?: 0, normal ?: 0, bpm)
                null -> Unit
            }
            return when (alert.kind) {
                AlertKind.IRREGULAR_RHYTHM -> context.getString(R.string.alert_irn_text)
                AlertKind.HIGH_HEART_RATE -> when {
                    limit == null -> context.getString(R.string.alert_high_text, bpm)
                    alert.context == HrContext.EXERCISE || alert.context == HrContext.ACTIVE -> context.getString(R.string.alert_high_exercise_text, limit, bpm)
                    normal != null && alert.context == HrContext.SLEEP -> context.getString(R.string.alert_high_sleep_normal_text, bpm, percent(normal), normal)
                    normal != null -> context.getString(R.string.alert_high_rest_normal_text, bpm, percent(normal), normal)
                    alert.context == HrContext.SLEEP -> context.getString(R.string.alert_high_sleep_text, limit, bpm)
                    else -> context.getString(R.string.alert_high_rest_text, limit, bpm)
                }
                AlertKind.LOW_HEART_RATE -> when {
                    limit == null -> context.getString(R.string.alert_low_text, bpm)
                    normal != null && alert.context == HrContext.SLEEP -> context.getString(R.string.alert_low_sleep_normal_text, bpm, percent(normal), normal)
                    normal != null -> context.getString(R.string.alert_low_rest_normal_text, bpm, percent(normal), normal)
                    alert.context == HrContext.SLEEP -> context.getString(R.string.alert_low_sleep_text, limit, bpm)
                    else -> context.getString(R.string.alert_low_rest_text, limit, bpm)
                }
            }
        }

        const val CALIBRATION_ID = 7_002
        const val DAILY_ID = 7_003
        const val WEEKLY_ID = 7_005
        const val UPDATE_ID = 7_006
        const val UPDATE_PROGRESS_ID = 7_007
        const val UPDATE_READY_ID = 7_008
        const val UPDATES_ROUTE = "updates"

        /** The report of rises after getting up. */
        const val POSTURAL_ROUTE = "heart_rate/after_standing"

        /** The Updates screen, starting the installer for the downloaded update. */
        const val UPDATES_INSTALL_ROUTE = "updates?install=true"
        const val CHANNEL_UPDATES = "updates"
        const val CHANNEL_REMINDERS = "reminders"
        const val SETUP_ID = 7_001
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_DEVICES = "devices"
        const val EXTRA_OPEN_ALERTS = "open_alerts"
    }
}
