package ua.odesa.svitlo

import android.content.Context

object ScheduleSyncWorker {
    fun enqueuePeriodic(context: Context) = SyncWorker.schedulePeriodic(context)
    fun enqueueImmediate(context: Context) = SyncWorker.enqueueNow(context)
}
