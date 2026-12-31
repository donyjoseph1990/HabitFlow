package com.dony.habitflow.sync

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dony.habitflow.MainActivity
import com.dony.habitflow.data.HabitStore
import com.dony.habitflow.data.ReminderItem
import java.util.Calendar

object ReminderManager {
    const val CHANNEL_ID = "habitflow_reminders"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "HabitFlow Reminders", NotificationManager.IMPORTANCE_HIGH)
                        .apply { enableVibration(true) }
                )
            }
        }
    }

    fun syncAll(context: Context, items: List<ReminderItem>) {
        ensureChannel(context)
        items.forEach { item ->
            cancel(context, item.key)
            if (item.enabled) scheduleDaily(context, item)
        }
    }

    fun scheduleDaily(context: Context, item: ReminderItem) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, item.hour.coerceIn(0, 23))
            set(Calendar.MINUTE, item.minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis() + 1000L) add(Calendar.DAY_OF_YEAR, 1)
        }
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("key", item.key)
            putExtra("title", "HabitFlow · ${item.label}")
            putExtra("body", "Time to stay on track today!")
            putExtra("habitId", item.habitId)
            putExtra("hour", item.hour)
            putExtra("minute", item.minute)
            putExtra("isSnooze", false)
        }
        val pi = PendingIntent.getBroadcast(
            context, item.key.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi) }
    }

    fun scheduleSnooze(context: Context, key: String, title: String, body: String, habitId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val sKey = "${key}_snooze"
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("key", sKey)
            putExtra("title", title)
            putExtra("body", body)
            putExtra("habitId", habitId)
            putExtra("isSnooze", true)
        }
        val pi = PendingIntent.getBroadcast(
            context, sKey.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 15 * 60_000L, pi)
        }
    }

    fun cancel(context: Context, key: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context, key.hashCode(), Intent(context, ReminderReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) { am.cancel(pi); pi.cancel() }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra("key") ?: return
        val title = intent.getStringExtra("title") ?: "HabitFlow"
        val body = intent.getStringExtra("body") ?: "Keep your streak going!"
        val habitId = intent.getStringExtra("habitId") ?: ""
        val hour = intent.getIntExtra("hour", -1)
        val minute = intent.getIntExtra("minute", -1)
        val isSnooze = intent.getBooleanExtra("isSnooze", false)

        ReminderManager.ensureChannel(context)
        val nid = key.hashCode()
        val openPi = PendingIntent.getActivity(
            context, nid,
            Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snoozePi = PendingIntent.getBroadcast(
            context, nid + 1,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = "com.dony.habitflow.SNOOZE"
                putExtra("nid", nid); putExtra("key", key)
                putExtra("title", title); putExtra("body", body); putExtra("habitId", habitId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, ReminderManager.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(0, "Snooze 15m", snoozePi)

        if (habitId.isNotBlank()) {
            val donePi = PendingIntent.getBroadcast(
                context, nid + 2,
                Intent(context, NotificationActionReceiver::class.java).apply {
                    action = "com.dony.habitflow.DONE"
                    putExtra("nid", nid); putExtra("habitId", habitId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Done ✓", donePi)
        }

        val ok = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (ok) runCatching { NotificationManagerCompat.from(context).notify(nid, builder.build()) }

        if (!isSnooze && hour >= 0 && minute >= 0) {
            ReminderManager.scheduleDaily(context, ReminderItem(key, title.removePrefix("HabitFlow · "), hour, minute, true, habitId))
        }
    }
}

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val nid = intent.getIntExtra("nid", -1)
        if (nid != -1) NotificationManagerCompat.from(context).cancel(nid)
        when (intent.action) {
            "com.dony.habitflow.DONE" -> {
                val hid = intent.getStringExtra("habitId") ?: return
                HabitStore.markHabitDoneToday(context, hid)
            }
            "com.dony.habitflow.SNOOZE" -> ReminderManager.scheduleSnooze(
                context,
                intent.getStringExtra("key") ?: "snooze",
                intent.getStringExtra("title") ?: "HabitFlow",
                intent.getStringExtra("body") ?: "Reminder snoozed",
                intent.getStringExtra("habitId") ?: ""
            )
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ReminderManager.syncAll(context, HabitStore.load(context).reminders)
        }
    }
}
