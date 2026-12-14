package ua.odesa.svitlo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast

class SvitloWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
        SyncWorker.enqueueNow(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            SyncWorker.enqueueNow(context)
            updateAllWidgets(context)
        }
    }

    companion object {
        const val ACTION_REFRESH = "ua.odesa.svitlo.ACTION_REFRESH_WIDGET"

        fun requestPinWidget(ctx: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val mgr = AppWidgetManager.getInstance(ctx)
                val provider = ComponentName(ctx, SvitloWidgetProvider::class.java)
                if (mgr.isRequestPinAppWidgetSupported) {
                    mgr.requestPinAppWidget(provider, null, null)
                    return
                }
            }
            Toast.makeText(
                ctx,
                "Затисніть порожнє місце на екрані → Віджети → Світло Одеса",
                Toast.LENGTH_LONG
            ).show()
        }

        fun updateAllWidgets(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SvitloWidgetProvider::class.java))
            for (id in ids) {
                updateWidget(ctx, mgr, id)
            }
        }

        private fun updateWidget(ctx: Context, mgr: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(ctx.packageName, R.layout.widget_svitlo)
            val queue = Prefs.getQueue(ctx)
            val cachedSlotsStr = Prefs.getCachedSlots(ctx)
            val lastSync = Prefs.getLastSync(ctx)

            if (Prefs.isWidgetTransparent(ctx)) {
                views.setInt(R.id.widget_root, "setBackgroundColor", Color.parseColor("#660B1020"))
            }

            val showTimeline = Prefs.isWidgetShowTimeline(ctx)
            views.setViewVisibility(R.id.widget_timeline, if (showTimeline) View.VISIBLE else View.GONE)

            views.setTextViewText(R.id.widget_queue, "⚡ Черга $queue")
            views.setTextViewText(
                R.id.widget_updated,
                if (lastSync.isNotEmpty()) "оновлено $lastSync" else "оновлення..."
            )

            val slots = ScheduleParser.slotsFromCachedString(cachedSlotsStr)
            if (slots != null) {
                val nowMin = ScheduleParser.nowMinutesOfDay()
                val schedule = DaySchedule(queue, slots, ScheduleParser.slotsToOffIntervals(slots))
                val lightOn = schedule.isLightNow(nowMin)
                val next = schedule.getNextTransition(nowMin)

                if (lightOn) {
                    views.setTextViewText(R.id.widget_status, "Світло є")
                    views.setTextColor(R.id.widget_status, Color.parseColor("#4ADE80"))
                } else {
                    views.setTextViewText(R.id.widget_status, "Відключення")
                    views.setTextColor(R.id.widget_status, Color.parseColor("#F87171"))
                }

                val nextText = if (next != null) {
                    val targetMin = if (next.isDayTomorrow) next.minuteOfDay + 1440 else next.minuteOfDay
                    val diff = (targetMin - nowMin).coerceAtLeast(0)
                    val h = diff / 60
                    val m = diff % 60
                    val leftStr = if (h > 0) "${h}г ${m}хв" else "${m}хв"
                    val timeStr = TimeInterval.formatMin(next.minuteOfDay)
                    if (next.turningLightOn) {
                        "Увімкнуть о $timeStr (через $leftStr)"
                    } else {
                        "Вимкнуть о $timeStr (через $leftStr)"
                    }
                } else {
                    "До кінця доби без змін"
                }
                views.setTextViewText(R.id.widget_next, nextText)
                if (showTimeline) {
                    views.setImageViewBitmap(R.id.widget_timeline, renderTimelineBitmap(slots, nowMin))
                }
            } else {
                views.setTextViewText(R.id.widget_status, "Завантаження...")
                views.setTextColor(R.id.widget_status, Color.parseColor("#FACC15"))
                views.setTextViewText(R.id.widget_next, Prefs.getLastError(ctx).ifEmpty { "Натисніть ↻ для оновлення" })
            }

            val openIntent = Intent(ctx, MainActivity::class.java)
            val openPi = PendingIntent.getActivity(
                ctx, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPi)

            val refreshIntent = Intent(ctx, SvitloWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val refreshPi = PendingIntent.getBroadcast(
                ctx, 1, refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh, refreshPi)

            mgr.updateAppWidget(widgetId, views)
        }

        private fun renderTimelineBitmap(slots: BooleanArray, nowMin: Int): Bitmap {
            val w = 480
            val h = 26
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)

            val onPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#22C55E") }
            val offPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF4444") }
            val nowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

            val slotW = w / 48f
            for (i in 0 until 48) {
                val left = i * slotW + 1f
                val right = (i + 1) * slotW - 1f
                val rect = RectF(left, 5f, right, h - 5f)
                canvas.drawRoundRect(rect, 3f, 3f, if (slots[i]) onPaint else offPaint)
            }

            val nowX = (nowMin / 1440f) * w
            canvas.drawRoundRect(RectF(nowX - 2f, 1f, nowX + 2f, h - 1f), 2f, 2f, nowPaint)
            return bmp
        }
    }
}
