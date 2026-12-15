package ua.odesa.svitlo

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

open class BaseSvitloWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.updateAllWidgets(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        WidgetUpdater.updateAllWidgets(context)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetUpdater.scheduleNextMinuteTick(context)
        SyncWorker.enqueueNow(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetUpdater.scheduleNextMinuteTick(context)
    }
}

class Widget1x1Provider : BaseSvitloWidgetProvider()
class Widget2x1Provider : BaseSvitloWidgetProvider()
class Widget2x2Provider : BaseSvitloWidgetProvider()
class Widget4x1Provider : BaseSvitloWidgetProvider()
class Widget3x2Provider : BaseSvitloWidgetProvider()
class Widget4x2Provider : BaseSvitloWidgetProvider()

class WidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == WidgetUpdater.ACTION_REFRESH) {
            Toast.makeText(context, "Оновлюємо графік...", Toast.LENGTH_SHORT).show()
            SyncWorker.enqueueNow(context)
            WidgetUpdater.updateAllWidgets(context)
        }
    }
}

class WidgetMinuteTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == WidgetUpdater.ACTION_TICK) {
            WidgetUpdater.updateAllWidgets(context)
        }
    }
}
