package ua.odesa.svitlo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_REMINDER = "ua.odesa.svitlo.ACTION_REMINDER"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REMINDER -> {
                val title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: "⚡ Світло Одеса"
                val body = intent.getStringExtra(AlarmScheduler.EXTRA_BODY) ?: return
                val id = intent.getIntExtra(AlarmScheduler.EXTRA_NOTIF_ID, 2000)
                NotificationHelper.show(context, id, title, body)
                SvitloWidgetProvider.updateAllWidgets(context)
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                SyncWorker.enqueueNow(context)
                SyncWorker.schedulePeriodic(context)
            }
        }
    }
}
