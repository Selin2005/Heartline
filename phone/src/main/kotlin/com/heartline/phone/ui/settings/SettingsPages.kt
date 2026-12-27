// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Selin and Heartline contributors

package com.heartline.phone.ui.settings

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.Shield
import com.heartline.phone.emergency.openHelp
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.heartline.phone.R
import com.heartline.phone.notify.PhoneNotifier
import com.heartline.phone.ui.components.CardRow
import com.heartline.phone.ui.components.IconBadge
import com.heartline.phone.ui.components.RoundedCard
import com.heartline.phone.ui.components.gutter
import com.heartline.phone.ui.theme.HeartlineTheme

enum class SettingsPage(val title: Int) {
    MAIN(R.string.tab_settings),
    ACCESS(R.string.access_review),
    DEVICES(R.string.pref_connection),
    MONITORING(R.string.pref_monitoring),
    NOTIFICATIONS(R.string.pref_notices),
    PERSONAL(R.string.pref_personal),
    SHORTCUTS(R.string.pref_shortcuts),
    SHARING(R.string.pref_reports),
    DATA(R.string.pref_privacy),
    HELP(R.string.diag_title),
    ABOUT(R.string.pref_about),
}

@Composable
internal fun SettingsMenu(connected: Boolean?, version: String, onProfile: () -> Unit, emergencyStatus: String, onPage: (SettingsPage) -> Unit) {
    val colors = HeartlineTheme.colors

    @Composable
    fun Destination(page: SettingsPage, icon: ImageVector, subtitle: String? = null, divider: Boolean = true) {
        val tint = when (page) {
            SettingsPage.MONITORING -> colors.heartRate
            SettingsPage.DEVICES -> colors.body
            SettingsPage.PERSONAL, SettingsPage.SHARING -> colors.bp
            else -> colors.primary
        }
        CardRow(
            stringResource(page.title),
            subtitle = subtitle,
            leading = { IconBadge(icon, tint) },
            trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant) },
            onClick = { onPage(page) },
            showDivider = divider,
            subtitleMaxLines = Int.MAX_VALUE,
        )
    }

    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
        CardRow(
            stringResource(R.string.settings_profile),
            subtitle = stringResource(R.string.settings_profile_summary),
            leading = { IconBadge(Icons.Rounded.Person, colors.primary) },
            trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant) },
            showDivider = true,
            onClick = onProfile,
        )
        val status = when (connected) {
            true -> R.string.settings_watch_connected
            false -> R.string.settings_watch_not_connected
            null -> R.string.link_checking_title
        }
        Destination(SettingsPage.DEVICES, Icons.Rounded.Watch, stringResource(status), divider = false)
    }
    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
        Destination(SettingsPage.MONITORING, Icons.Rounded.MonitorHeart, stringResource(R.string.pref_monitoring_text))
        val ctx = LocalContext.current
        CardRow("Emergency", subtitle = emergencyStatus, leading = { IconBadge(Icons.Rounded.Shield, colors.heartRate) },
            trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant) },
            onClick = { ctx.startActivity(ctx.openHelp()) }, showDivider = true)
        Destination(SettingsPage.NOTIFICATIONS, Icons.Rounded.NotificationsActive, stringResource(R.string.pref_notices_text))
        Destination(SettingsPage.ACCESS, Icons.Rounded.Security)
        Destination(SettingsPage.PERSONAL, Icons.Rounded.Palette, stringResource(R.string.pref_personal_text))
        Destination(SettingsPage.SHORTCUTS, Icons.Rounded.Dashboard, divider = false)
    }
    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
        Destination(SettingsPage.SHARING, Icons.Rounded.PictureAsPdf, stringResource(R.string.pref_reports_text))
        Destination(SettingsPage.DATA, Icons.Rounded.Security, stringResource(R.string.pref_privacy_text))
        Destination(SettingsPage.HELP, Icons.Rounded.BugReport)
        Destination(SettingsPage.ABOUT, Icons.Rounded.SystemUpdate, version, divider = false)
    }
}

@Composable
internal fun SettingsHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = HeartlineTheme.colors.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp),
    )
}

/** A single accessibility target. The visual switch delegates to the whole row. */
@Composable
internal fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    showDivider: Boolean = false,
    enabled: Boolean = true,
) {
    CardRow(
        title,
        modifier = Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        subtitle = subtitle,
        leading = leading,
        trailing = { OneUiSwitch(checked, null, enabled) },
        showDivider = showDivider,
        subtitleMaxLines = Int.MAX_VALUE,
    )
}

private val noticeChannels = listOf(
    PhoneNotifier.CHANNEL_ALERTS to R.string.pref_alerts_inbox,
    PhoneNotifier.CHANNEL_REMINDERS to R.string.settings_reminders_section,
    "devices" to R.string.pref_notices_legacy_channel,
    PhoneNotifier.CHANNEL_UPDATES to R.string.updates_title,
)

private data class NotificationAccess(val allowed: Boolean, val channels: Map<String, Boolean?>)

private fun notificationAccess(context: Context): NotificationAccess {
    val manager = context.getSystemService(NotificationManager::class.java)
    return NotificationAccess(
        manager.areNotificationsEnabled(),
        noticeChannels.associate { (id, _) -> id to manager.getNotificationChannel(id)?.let { it.importance != NotificationManager.IMPORTANCE_NONE } },
    )
}

@Composable
internal fun NotificationControls() {
    val context = LocalContext.current
    val preview = LocalInspectionMode.current
    var access by remember {
        mutableStateOf(if (preview) NotificationAccess(true, noticeChannels.associate { it.first to true }) else notificationAccess(context))
    }
    if (!preview) {
        LifecycleResumeEffect(context) {
            access = notificationAccess(context)
            onPauseOrDispose {}
        }
    }

    fun open(channel: String? = null) {
        val intent = Intent(if (channel == null) Settings.ACTION_APP_NOTIFICATION_SETTINGS else Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        if (channel != null) intent.putExtra(Settings.EXTRA_CHANNEL_ID, channel)
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, R.string.pref_settings_error, Toast.LENGTH_LONG).show()
        }
    }
    RoundedCard(Modifier.gutter(), contentPadding = 0.dp) {
        CardRow(
            stringResource(R.string.pref_phone_access),
            subtitle = stringResource(if (access.allowed) R.string.state_on else R.string.pref_notices_no_access),
            onClick = { open() },
            showDivider = access.allowed,
            subtitleMaxLines = Int.MAX_VALUE,
        )
        if (access.allowed) {
            noticeChannels.forEachIndexed { index, (id, title) ->
                val allowed = access.channels[id]
                val status = when (allowed) {
                    null -> R.string.pref_notices_no_channel
                    true -> R.string.state_on
                    false -> R.string.pref_notices_blocked
                }
                CardRow(
                    stringResource(if (index == 0) R.string.channel_alerts else title),
                    subtitle = stringResource(status),
                    onClick = { open(id.takeIf { allowed != null }) },
                    showDivider = index != noticeChannels.lastIndex,
                )
            }
        }
    }
}
