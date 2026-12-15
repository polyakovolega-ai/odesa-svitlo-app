package ua.odesa.svitlo

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

object AlarmScheduler {

    private const val BASE_REQ_CODE = 2000
    private const val MAX_SLOTS = 24

    fun cancelAll(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (i in 0 until MAX_SLOTS) {
            val intent = Intent(ctx, AlarmReceiver::class.java).apply {
                action = AlarmReceiver.ACTION_ALARM
            }
            val pi = PendingIntent.getBroadcast(
                ctx, BASE_REQ_CODE + i, intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
    }

    fun scheduleForSchedule(ctx: Context, schedule: DaySchedule) {
        cancelAll(ctx)

        val notifyOff = Prefs.isNotifyBeforeOff(ctx)
        val notifyOn = Prefs.isNotifyBeforeOn(ctx)
        if (!notifyOff && !notifyOn) return

        val remindMin = Prefs.getRemindMinutes(ctx)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val nowMs = System.currentTimeMillis()
        var idx = 0

        for (ev in schedule.getTransitions()) {
            if (idx >= MAX_SLOTS) break
            if (ev.turningLightOn && !notifyOn) continue
            if (!ev.turningLightOn && !notifyOff) continue

            val targetCal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (ev.isDayTomorrow) add(Calendar.DAY_OF_YEAR, 1)
                add(Calendar.MINUTE, ev.minuteOfDay - remindMin)
            }

            if (targetCal.timeInMillis <= nowMs) continue
            if (Prefs.isInQuietHours(ctx, targetCal)) continue

            val timeStr = TimeInterval.formatMin(ev.minuteOfDay)
            val title = if (ev.turningLightOn) {
                "💡 Подача світла о $timeStr (черга ${schedule.queue})"
            } else {
                "⚡ Відключення о $timeStr (черга ${schedule.queue})"
            }
            val body = if (ev.turningLightOn) {
                "Через $remindMin хв за графіком увімкнуть світло."
            } else {
                "Через $remindMin хв за графіком відключення. Підготуйте пристрої."
            }

            val intent = Intent(ctx, AlarmReceiver::class.java).apply {
                action = AlarmReceiver.ACTION_ALARM
                putExtra("title", title)
                putExtra("body", body)
                putExtra("notif_id", BASE_REQ_CODE + idx)
            }
            val pi = PendingIntent.getBroadcast(
                ctx, BASE_REQ_CODE + idx, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (am.canScheduleExactAlarms()) {
                        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, targetCal.timeInMillis, pi)
                    } else {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, targetCal.timeInMillis, pi)
                    }
                } else {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, targetCal.timeInMillis, pi)
                }
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, targetCal.timeInMillis, pi)
            }
            idx++
        }
    }
}
