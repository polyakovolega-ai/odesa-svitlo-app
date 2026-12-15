package ua.odesa.svitlo

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class SyncWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    override fun doWork(): Result {
        val ctx = applicationContext
        val queue = Prefs.getQueue(ctx)
        val oldRawJson = Prefs.getCachedRawJson(ctx)
        val nowCal = Calendar.getInstance()
        val oldSnap = WidgetScheduleParser.parseSnapshot(oldRawJson, queue, nowCal)

        return try {
            val schedule = ScheduleParser.fetchAndParse(ctx, queue)
            if (schedule == null) {
                Prefs.setLastError(ctx, "Не вдалося розібрати schedule.json")
                SvitloWidgetProvider.updateAllWidgets(ctx)
                WidgetUpdater.updateAllWidgets(ctx)
                AppUpdater.checkInBackground(ctx)
                return Result.retry()
            }

            val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val nowDate = Date()
            val nowTime = timeFmt.format(nowDate)
            val todayKey = dateFmt.format(nowDate)

            val freshRawJson = Prefs.getCachedRawJson(ctx)
            val newSnap = WidgetScheduleParser.parseSnapshot(freshRawJson, queue, nowCal)

            val scheduleDateKey = ScheduleDiffCalculator.extractDateKey(newSnap.updatedAtRaw)
                .ifEmpty { todayKey }
            val prevSig = Prefs.getLastScheduleSig(ctx)
            val newSig = "$scheduleDateKey|$queue|${schedule.signature}"

            Prefs.setLastSync(ctx, nowTime)
            Prefs.setCachedSlots(ctx, schedule.slotsString)
            Prefs.setCachedIntervals(ctx, schedule.signature)
            Prefs.setLastError(ctx, "")

            // 1. Зміна графіка протягом дня (порівнюємо лише поточний та майбутні слоти до кінця доби)
            if (oldRawJson.isNotBlank() && prevSig.startsWith("$scheduleDateKey|$queue|") && prevSig != newSig) {
                if (Prefs.isChangeAlertsEnabled(ctx) && !Prefs.isInQuietHours(ctx)) {
                    val diff = ScheduleDiffCalculator.compare(oldSnap, newSnap, includeTomorrow = false)
                    if (diff.changed) {
                        val notifBody = if (diff.details.isNotBlank()) {
                            "${diff.headline}\n${diff.details}"
                        } else {
                            diff.headline
                        }
                        NotificationHelper.show(
                            ctx, 4001,
                            "🔄 Графік змінився (черга $queue)",
                            notifBody
                        )
                    }
                }
            }
            Prefs.setLastScheduleSig(ctx, newSig)

            // 2. З'явився або оновився графік на завтра (перевіряємо актуальність дати завтрашнього дня)
            val tomorrowSig = schedule.tomorrowSignature
            if (newSnap.hasTomorrow && tomorrowSig != null) {
                val tomorrowKey = "$todayKey|$queue|$tomorrowSig"
                if (Prefs.getLastTomorrowKey(ctx) != tomorrowKey) {
                    Prefs.setLastTomorrowKey(ctx, tomorrowKey)
                    if (Prefs.isNotifyTomorrowEnabled(ctx) && !Prefs.isInQuietHours(ctx)) {
                        val tomOffSlots = newSnap.tomorrowStates.count { it == 1 }
                        val tomDur = WidgetScheduleParser.formatSlotsDuration(tomOffSlots)
                        NotificationHelper.show(
                            ctx, 4002,
                            "📅 Графік на завтра (черга $queue)",
                            "Без світла: $tomDur\nЗавтра: $tomorrowSig"
                        )
                    }
                }
            }

            // 3. Екстрені / аварійні відключення (проходять навіть у тихі години)
            if (schedule.emergencyActive) {
                val emText = schedule.emergencyText.ifEmpty { "Введено екстрені відключення світла в Одесі." }
                val emSig = "$todayKey|$emText"
                if (Prefs.getLastEmergencySig(ctx) != emSig) {
                    Prefs.setLastEmergencySig(ctx, emSig)
                    if (Prefs.isNotifyEmergencyEnabled(ctx)) {
                        NotificationHelper.show(ctx, 4003, "⚠️ Екстрені відключення", emText)
                    }
                }
            }

            AlarmScheduler.scheduleForSchedule(ctx, schedule)
            SvitloWidgetProvider.updateAllWidgets(ctx)
            WidgetUpdater.updateAllWidgets(ctx)
            AppUpdater.checkInBackground(ctx)
            Result.success()
        } catch (e: Exception) {
            Prefs.setLastError(ctx, "Помилка мережі")
            SvitloWidgetProvider.updateAllWidgets(ctx)
            WidgetUpdater.updateAllWidgets(ctx)
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_NAME = "odesa_svitlo_periodic_sync"

        fun schedulePeriodic(ctx: Context) {
            val interval = Prefs.getSyncIntervalMinutes(ctx).toLong().coerceAtLeast(15L)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<SyncWorker>(interval, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }

        fun enqueueNow(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>().build()
            WorkManager.getInstance(ctx).enqueue(req)
        }
    }
}
