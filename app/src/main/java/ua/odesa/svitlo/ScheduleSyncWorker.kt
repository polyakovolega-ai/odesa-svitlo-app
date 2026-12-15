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
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

class ScheduleSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        val ctx = applicationContext
        val queue = Prefs.getQueue(ctx)
        val oldRaw = Prefs.getCachedJson(ctx)
        val nowCal = Calendar.getInstance()
        val oldSnap = ScheduleParser.parseSnapshot(oldRaw, queue, nowCal)

        val freshRaw = fetchScheduleJson()
        if (!freshRaw.isNullOrBlank()) {
            Prefs.setCachedJson(ctx, freshRaw)
            val newSnap = ScheduleParser.parseSnapshot(freshRaw, queue, nowCal)

            if (!oldRaw.isNullOrBlank()) {
                val diff = ScheduleDiffCalculator.compare(oldSnap, newSnap)
                if (diff.changed) {
                    val sig = "${diff.headline}|${diff.details}"
                    if (Prefs.getLastDiffSignature(ctx, queue) != sig) {
                        Prefs.setLastDiffSignature(ctx, queue, sig)
                        NotificationHelper.showScheduleChangedNotification(ctx, queue, diff)
                    }
                }
            }
        }

        val activeSnap = ScheduleParser.parseSnapshot(Prefs.getCachedJson(ctx), queue, nowCal)
        checkAndTriggerReminder(ctx, activeSnap, nowCal)
        WidgetUpdater.updateAllWidgets(ctx)
        return Result.success()
    }

    private fun checkAndTriggerReminder(context: Context, snap: QueueDaySnapshot, nowCal: Calendar) {
        if (!Prefs.isReminderEnabled(context)) return
        val remMins = Prefs.getReminderMinutes(context)
        val secLeft = snap.secondsToChange
        if (secLeft in 1..(remMins * 60)) {
            val nextSlot = (snap.curSlot + 1).coerceAtMost(47)
            var changeSlot = -1
            var nextState = snap.curState
            for (s in nextSlot..47) {
                if (snap.todayStates[s] != snap.curState) {
                    changeSlot = s
                    nextState = snap.todayStates[s]
                    break
                }
            }
            if (changeSlot >= 0) {
                val dayStamp = String.format(
                    Locale.US,
                    "%04d-%02d-%02d",
                    nowCal.get(Calendar.YEAR),
                    nowCal.get(Calendar.MONTH) + 1,
                    nowCal.get(Calendar.DAY_OF_MONTH)
                )
                val remKey = "$dayStamp-${snap.queue}-$changeSlot-$nextState-$remMins"
                if (Prefs.getLastNotifiedReminderKey(context) != remKey) {
                    Prefs.setLastNotifiedReminderKey(context, remKey)
                    val minsLeft = ((secLeft + 59) / 60).coerceAtLeast(1)
                    NotificationHelper.showUpcomingReminder(
                        context,
                        snap.queue,
                        minsLeft,
                        nextState,
                        ScheduleParser.slotToTime(changeSlot)
                    )
                }
            }
        }
    }

    private fun fetchScheduleJson(): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://polyakovolega-ai.github.io/odesa-svitlo/schedule.json?t=${System.currentTimeMillis()}")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 12_000
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val UNIQUE_PERIODIC = "odesa_svitlo_periodic_sync"
        private const val UNIQUE_IMMEDIATE = "odesa_svitlo_immediate_sync"

        fun enqueuePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<ScheduleSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }

        fun enqueueImmediate(context: Context) {
            val req = OneTimeWorkRequestBuilder<ScheduleSyncWorker>().build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_IMMEDIATE,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }
    }
}
