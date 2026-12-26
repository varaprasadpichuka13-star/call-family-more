package com.ammaclose.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ammaclose.app.data.LocalFamilyRepository
import java.time.Instant
import java.time.ZoneId

internal const val OPEN_FAMILY_HOME = "com.ammaclose.app.OPEN_FAMILY_HOME"
private const val REMINDER_ALARM = "com.ammaclose.app.FAMILY_REMINDER"
private const val CHANNEL = "family_connection"
private const val NOTIFICATION_ID = 21

internal class FamilyReminderNotifications(private val context: Context) {
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun createChannel() {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Family call reminders", NotificationManager.IMPORTANCE_LOW)
        )
    }

    fun allowed(): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun settingsIntent(): Intent {
        val action = if (NotificationManagerCompat.from(context).areNotificationsEnabled())
            android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
        else android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
        return Intent(action).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, CHANNEL)
    }

    fun refresh(clearNotification: Boolean = false) {
        val now = Instant.now()
        val connection = LocalFamilyRepository(context).read(now)
        val alarm = PendingIntent.getBroadcast(
            context, 0, Intent(context, FamilyReminderReceiver::class.java).setAction(REMINDER_ALARM),
            PendingIntent.FLAG_IMMUTABLE
        )
        val next = connection.nextReminderAt(now, ZoneId.systemDefault())?.takeIf { allowed() }
        if (next == null) alarms.cancel(alarm)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilli(), alarm)
        if (clearNotification || next == null) notifications.cancel(NOTIFICATION_ID)
    }

    fun deliver() {
        val now = Instant.now()
        val repository = LocalFamilyRepository(context)
        val connection = repository.read(now)
        if (allowed() && connection.canNotify(now)) {
            val home = Intent(context, MainActivity::class.java).setAction(OPEN_FAMILY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val open = PendingIntent.getActivity(context, 0, home, PendingIntent.FLAG_IMMUTABLE)
            notifications.notify(NOTIFICATION_ID, NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_family_reminder)
                .setContentTitle("Time to catch up?")
                .setContentText("A quick call can help you stay in touch.")
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build())
            repository.save(connection.copy(remindedAt = now))
        }
        refresh()
    }
}

class FamilyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminders = FamilyReminderNotifications(context)
        reminders.createChannel()
        if (intent.action == REMINDER_ALARM) reminders.deliver() else reminders.refresh()
    }
}
