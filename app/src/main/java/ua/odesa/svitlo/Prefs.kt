package ua.odesa.svitlo

import android.content.Context

object Prefs {
    private const val PREF_NAME = "odesa_svitlo_prefs"
    private const val KEY_QUEUE = "queue"
    private const val KEY_REMIND_MIN = "remind_minutes"
    private const val KEY_ALARMS_ENABLED = "alarms_enabled"
    private const val KEY_CHANGE_ALERTS = "change_alerts"
    private const val KEY_LAST_SIGNATURE = "last_signature"
    private const val KEY_CACHED_SLOTS = "cached_slots"
    private const val KEY_CACHED_INTERVALS = "cached_intervals"
    private const val KEY_LAST_SYNC = "last_sync"
    private const val KEY_LAST_ERROR = "last_error"

    const val SITE_URL = "https://polyakovolega-ai.github.io/odesa-svitlo/"
    const val SCHEDULE_JSON_URL = "https://polyakovolega-ai.github.io/odesa-svitlo/schedule.json"

    val ALL_QUEUES = arrayOf(
        "1.1", "1.2", "2.1", "2.2",
        "3.1", "3.2", "4.1", "4.2",
        "5.1", "5.2", "6.1", "6.2"
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getQueue(ctx: Context): String = prefs(ctx).getString(KEY_QUEUE, "2.1") ?: "2.1"
    fun setQueue(ctx: Context, queue: String) {
        val old = getQueue(ctx)
        prefs(ctx).edit().putString(KEY_QUEUE, queue).apply()
        if (old != queue) {
            prefs(ctx).edit().remove(KEY_LAST_SIGNATURE).apply()
        }
    }

    fun getRemindMinutes(ctx: Context): Int = prefs(ctx).getInt(KEY_REMIND_MIN, 30)
    fun setRemindMinutes(ctx: Context, min: Int) = prefs(ctx).edit().putInt(KEY_REMIND_MIN, min).apply()

    fun isAlarmsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ALARMS_ENABLED, true)
    fun setAlarmsEnabled(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_ALARMS_ENABLED, enabled).apply()

    fun isChangeAlertsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_CHANGE_ALERTS, true)
    fun setChangeAlertsEnabled(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_CHANGE_ALERTS, enabled).apply()

    fun getLastSignature(ctx: Context): String = prefs(ctx).getString(KEY_LAST_SIGNATURE, "") ?: ""
    fun setLastSignature(ctx: Context, sig: String) = prefs(ctx).edit().putString(KEY_LAST_SIGNATURE, sig).apply()

    fun getCachedSlots(ctx: Context): String = prefs(ctx).getString(KEY_CACHED_SLOTS, "") ?: ""
    fun setCachedSlots(ctx: Context, slots: String) = prefs(ctx).edit().putString(KEY_CACHED_SLOTS, slots).apply()

    fun getCachedIntervals(ctx: Context): String = prefs(ctx).getString(KEY_CACHED_INTERVALS, "") ?: ""
    fun setCachedIntervals(ctx: Context, intervals: String) = prefs(ctx).edit().putString(KEY_CACHED_INTERVALS, intervals).apply()

    fun getLastSync(ctx: Context): String = prefs(ctx).getString(KEY_LAST_SYNC, "") ?: ""
    fun setLastSync(ctx: Context, ts: String) = prefs(ctx).edit().putString(KEY_LAST_SYNC, ts).apply()

    fun getLastError(ctx: Context): String = prefs(ctx).getString(KEY_LAST_ERROR, "") ?: ""
    fun setLastError(ctx: Context, err: String) = prefs(ctx).edit().putString(KEY_LAST_ERROR, err).apply()
}
