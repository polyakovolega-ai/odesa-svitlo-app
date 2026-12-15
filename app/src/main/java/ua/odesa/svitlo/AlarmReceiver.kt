package ua.odesa.svitlo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ALARM -> {
                if (Prefs.isInQuietHours(context)) return
                val title = intent.getStringExtra("title") ?: "⚡ Світло Одеса"
                val body = intent.getStringExtra("body") ?: "Нагадування за графіком"
                val id = intent.getIntExtra("notif_id", 3001)
                NotificationHelper.show(context, id, title, body)
                SvitloWidgetProvider.updateAllWidgets(context)
                WidgetUpdater.updateAllWidgets(context)
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                SyncWorker.schedulePeriodic(context)
                SyncWorker.enqueueNow(context)
                SvitloWidgetProvider.updateAllWidgets(context)
                WidgetUpdater.updateAllWidgets(context)
            }
        }
    }

    companion object {
        const val ACTION_ALARM = "ua.odesa.svitlo.ACTION_SCHEDULE_ALARM"
    }
}
