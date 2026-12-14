package ua.odesa.svitlo

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class SyncWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    override fun doWork(): Result {
        val ctx = applicationContext
        val queue = Prefs.getQueue(ctx)

        return try {
            val schedule = ScheduleParser.fetchAndParse(queue)
            if (schedule == null) {
                Prefs.setLastError(ctx, "Не вдалося розібрати schedule.json")
                SvitloWidgetProvider.updateAllWidgets(ctx)
                return Result.retry()
            }

            val oldSig = Prefs.getLastSignature(ctx)
            val newSig = schedule.signature

            if (oldSig.isNotEmpty() && oldSig != newSig && Prefs.isChangeAlertsEnabled(ctx)) {
                NotificationHelper.show(
                    ctx,
                    3001,
                    "🔄 Оновився графік • Черга $queue",
                    "Відключення сьогодні: $newSig"
                )
            }

            Prefs.setLastSignature(ctx, newSig)
            Prefs.setCachedSlots(ctx, schedule.slotsString)
            Prefs.setCachedIntervals(ctx, newSig)
            Prefs.setLastSync(ctx, SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
            Prefs.setLastError(ctx, "")

            AlarmScheduler.scheduleAll(ctx, schedule)
            SvitloWidgetProvider.updateAllWidgets(ctx)
            Result.success()
        } catch (e: Exception) {
            Prefs.setLastError(ctx, e.message ?: "Помилка мережі")
            SvitloWidgetProvider.updateAllWidgets(ctx)
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_NAME = "odesa_svitlo_periodic_sync"
        private const val ONCE_NAME = "odesa_svitlo_once_sync"

        fun schedulePeriodic(ctx: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }

        fun enqueueNow(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>().build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                ONCE_NAME,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }
    }
}
