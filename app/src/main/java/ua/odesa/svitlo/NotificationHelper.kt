package ua.odesa.svitlo

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object NotificationHelper {

    const val CHANNEL_REMINDERS = "outage_reminders"
    const val CHANNEL_CHANGES = "schedule_changes"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val remChannel = NotificationChannel(
                CHANNEL_REMINDERS,
                "Нагадування перед вимкненням",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Попередження за обрану кількість хвилин до зміни статусу світла"
            }

            val chgChannel = NotificationChannel(
                CHANNEL_CHANGES,
                "Зміни графіка відключень",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Сповіщення при оновленні графіка з розрахунком різниці годин"
            }

            mgr.createNotificationChannel(remChannel)
            mgr.createNotificationChannel(chgChannel)
        }
    }

    fun showScheduleChangedNotification(context: Context, queue: String, report: ScheduleDiffReport) {
        if (!report.changed || !Prefs.isChangeNotifyEnabled(context)) return
        ensureChannels(context)
        if (!canPost(context)) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            5101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = "⚡ Графік змінився • Черга $queue"
        val bigText = if (report.details.isNotBlank()) {
            "${report.headline}\n${report.details}"
        } else {
            report.headline
        }

        val notif = NotificationCompat.Builder(context, CHANNEL_CHANGES)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(title)
            .setContentText(report.headline)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        NotificationManagerCompat.from(context).notify(5101, notif)
    }

    fun showUpcomingReminder(context: Context, queue: String, minsLeft: Int, nextState: Int, targetTime: String) {
        if (!Prefs.isReminderEnabled(context)) return
        ensureChannels(context)
        if (!canPost(context)) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            5102,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = "Світло Одеса • За $minsLeft хв"
        val body = when (nextState) {
            1 -> "О $targetTime планове відключення світла (черга $queue)."
            2 -> "О $targetTime починається сіра зона (черга $queue)."
            else -> "О $targetTime очікується подача світла! (черга $queue)."
        }

        val notif = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        NotificationManagerCompat.from(context).notify(5102, notif)
    }

    private fun canPost(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
