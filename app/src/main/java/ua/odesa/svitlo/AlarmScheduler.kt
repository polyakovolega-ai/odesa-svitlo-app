package ua.odesa.svitlo

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

object AlarmScheduler {
    private const val MAX_SLOTS = 24
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_BODY = "extra_body"
    const val EXTRA_NOTIF_ID = "extra_notif_id"

    fun cancelAll(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (i in 0 until MAX_SLOTS) {
            val intent = Intent(ctx, AlarmReceiver::class.java).apply {
                action = AlarmReceiver.ACTION_REMINDER
            }
            val pi = PendingIntent.getBroadcast(
                ctx, 1000 + i, intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
    }

    fun scheduleAll(ctx: Context, schedule: DaySchedule) {
        cancelAll(ctx)
        if (!Prefs.isAlarmsEnabled(ctx)) return

        val remindMin = Prefs.getRemindMinutes(ctx)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val nowMs = System.currentTimeMillis()
        val transitions = schedule.getTransitions()

        var idx = 0
        for (ev in transitions) {
            if (idx >= MAX_SLOTS) break

            val cal = Calendar.getInstance().apply {
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (ev.isDayTomorrow) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
                set(Calendar.HOUR_OF_DAY, ev.minuteOfDay / 60)
                set(Calendar.MINUTE, ev.minuteOfDay % 60)
            }

            val triggerMs = cal.timeInMillis - remindMin * 60_000L
            // Only schedule if trigger time is in the future (at least 10 sec from now)
            if (triggerMs <= nowMs + 10_000L) continue

            val eventTimeStr = TimeInterval.formatMin(ev.minuteOfDay)
            val title = "⚡ ДТЕК Одеса • Черга ${schedule.queue}"
            val body = if (ev.turningLightOn) {
                "Через $remindMin хв очікується подача світла (о $eventTimeStr)."
            } else {
                "Через $remindMin хв планове відключення світла (о $eventTimeStr)."
            }

            val intent = Intent(ctx, AlarmReceiver::class.java).apply {
                action = AlarmReceiver.ACTION_REMINDER
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_BODY, body)
                putExtra(EXTRA_NOTIF_ID, 2000 + idx)
            }

            val pi = PendingIntent.getBroadcast(
                ctx, 1000 + idx, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
                } else {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
                }
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            }
            idx++
        }
    }
}
