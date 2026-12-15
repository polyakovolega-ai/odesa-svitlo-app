package ua.odesa.svitlo

import android.content.Context
import android.content.SharedPreferences
import java.util.Calendar

object Prefs {
    private const val PREF_NAME = "odesa_svitlo_prefs"

    const val SCHEDULE_JSON_URL = "https://polyakovolega-ai.github.io/odesa-svitlo/schedule.json"

    val ALL_QUEUES = listOf(
        "1.1", "1.2", "2.1", "2.2", "3.1", "3.2",
        "4.1", "4.2", "5.1", "5.2", "6.1", "6.2"
    )

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    // --- Черга ---
    fun getQueue(context: Context): String {
        val q = prefs(context).getString("selected_queue", "2.1") ?: "2.1"
        return if (ALL_QUEUES.contains(q)) q else "2.1"
    }

    fun setQueue(context: Context, queue: String) {
        if (ALL_QUEUES.contains(queue)) {
            prefs(context).edit().putString("selected_queue", queue).apply()
        }
    }

    // --- Кеш графіка та статуси синхронізації ---
    fun getCachedRawJson(context: Context): String =
        prefs(context).getString("cached_schedule_json", "") ?: ""

    fun setCachedRawJson(context: Context, rawJson: String) {
        prefs(context).edit().putString("cached_schedule_json", rawJson).apply()
    }

    fun getCachedJson(context: Context): String? =
        getCachedRawJson(context).ifEmpty { null }

    fun setCachedJson(context: Context, rawJson: String) =
        setCachedRawJson(context, rawJson)

    fun getCachedSlots(context: Context): String =
        prefs(context).getString("cached_slots_48", "") ?: ""

    fun setCachedSlots(context: Context, slots: String) {
        prefs(context).edit().putString("cached_slots_48", slots).apply()
    }

    fun getCachedIntervals(context: Context): String =
        prefs(context).getString("cached_intervals", "") ?: ""

    fun setCachedIntervals(context: Context, intervals: String) {
        prefs(context).edit().putString("cached_intervals", intervals).apply()
    }

    fun getLastSync(context: Context): String =
        prefs(context).getString("last_sync_time", "") ?: ""

    fun setLastSync(context: Context, time: String) {
        prefs(context).edit().putString("last_sync_time", time).apply()
    }

    fun getLastError(context: Context): String =
        prefs(context).getString("last_sync_error", "") ?: ""

    fun setLastError(context: Context, error: String) {
        prefs(context).edit().putString("last_sync_error", error).apply()
    }

    fun getSyncIntervalMinutes(context: Context): Int =
        prefs(context).getInt("sync_interval_minutes", 15)

    fun setSyncIntervalMinutes(context: Context, mins: Int) {
        prefs(context).edit().putInt("sync_interval_minutes", mins).apply()
    }

    // --- Сигнатури змін графіка ---
    fun getLastScheduleSig(context: Context): String =
        prefs(context).getString("last_schedule_sig", "") ?: ""

    fun setLastScheduleSig(context: Context, sig: String) {
        prefs(context).edit().putString("last_schedule_sig", sig).apply()
    }

    fun getLastTomorrowKey(context: Context): String =
        prefs(context).getString("last_tomorrow_key", "") ?: ""

    fun setLastTomorrowKey(context: Context, key: String) {
        prefs(context).edit().putString("last_tomorrow_key", key).apply()
    }

    fun getLastEmergencySig(context: Context): String =
        prefs(context).getString("last_emergency_sig", "") ?: ""

    fun setLastEmergencySig(context: Context, sig: String) {
        prefs(context).edit().putString("last_emergency_sig", sig).apply()
    }

    fun getLastDiffSignature(context: Context, queue: String): String =
        prefs(context).getString("last_diff_sig_$queue", "") ?: ""

    fun setLastDiffSignature(context: Context, queue: String, sig: String) {
        prefs(context).edit().putString("last_diff_sig_$queue", sig).apply()
    }

    // --- Налаштування сповіщень і будильників ---
    fun isChangeAlertsEnabled(context: Context): Boolean =
        prefs(context).getBoolean("change_alerts_enabled", true)

    fun setChangeAlertsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("change_alerts_enabled", enabled).apply()
    }

    fun isNotifyTomorrowEnabled(context: Context): Boolean =
        prefs(context).getBoolean("notify_tomorrow_enabled", true)

    fun setNotifyTomorrowEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("notify_tomorrow_enabled", enabled).apply()
    }

    fun isNotifyEmergencyEnabled(context: Context): Boolean =
        prefs(context).getBoolean("notify_emergency_enabled", true)

    fun setNotifyEmergencyEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("notify_emergency_enabled", enabled).apply()
    }

    fun isNotifyBeforeOff(context: Context): Boolean =
        prefs(context).getBoolean("notify_before_off", true)

    fun setNotifyBeforeOff(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("notify_before_off", enabled).apply()
    }

    fun isNotifyBeforeOn(context: Context): Boolean =
        prefs(context).getBoolean("notify_before_on", true)

    fun setNotifyBeforeOn(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("notify_before_on", enabled).apply()
    }

    fun getRemindMinutes(context: Context): Int =
        prefs(context).getInt("remind_minutes", 15)

    fun setRemindMinutes(context: Context, mins: Int) {
        prefs(context).edit().putInt("remind_minutes", mins).apply()
    }

    // --- Тихі години ---
    fun isQuietHoursEnabled(context: Context): Boolean =
        prefs(context).getBoolean("quiet_hours_enabled", false)

    fun setQuietHoursEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("quiet_hours_enabled", enabled).apply()
    }

    fun getQuietStartMinutes(context: Context): Int =
        prefs(context).getInt("quiet_start_minutes", 23 * 60)

    fun setQuietStartMinutes(context: Context, mins: Int) {
        prefs(context).edit().putInt("quiet_start_minutes", mins).apply()
    }

    fun getQuietEndMinutes(context: Context): Int =
        prefs(context).getInt("quiet_end_minutes", 7 * 60)

    fun setQuietEndMinutes(context: Context, mins: Int) {
        prefs(context).edit().putInt("quiet_end_minutes", mins).apply()
    }

    fun isInQuietHours(context: Context, cal: Calendar = Calendar.getInstance()): Boolean {
        if (!isQuietHoursEnabled(context)) return false
        val start = getQuietStartMinutes(context)
        val end = getQuietEndMinutes(context)
        if (start == end) return false
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (start < end) {
            nowMin in start until end
        } else {
            nowMin >= start || nowMin < end
        }
    }

    // --- Налаштування класичного віджета ---
    fun isWidgetTransparent(context: Context): Boolean =
        prefs(context).getBoolean("widget_transparent", false)

    fun setWidgetTransparent(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("widget_transparent", enabled).apply()
    }

    fun isWidgetShowTimeline(context: Context): Boolean =
        prefs(context).getBoolean("widget_show_timeline", true)

    fun setWidgetShowTimeline(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("widget_show_timeline", enabled).apply()
    }

    // --- Оновлення додатку (AppUpdater) ---
    fun setLatestKnownBuild(context: Context, build: Long) {
        prefs(context).edit().putLong("latest_known_build", build).apply()
    }

    fun getLatestKnownBuild(context: Context): Long =
        prefs(context).getLong("latest_known_build", 0L)

    fun setLatestKnownTag(context: Context, tag: String) {
        prefs(context).edit().putString("latest_known_tag", tag).apply()
    }

    fun getLatestKnownTag(context: Context): String =
        prefs(context).getString("latest_known_tag", "") ?: ""

    fun setLatestKnownChangelog(context: Context, changelog: String) {
        prefs(context).edit().putString("latest_known_changelog", changelog).apply()
    }

    fun getLatestKnownChangelog(context: Context): String =
        prefs(context).getString("latest_known_changelog", "") ?: ""

    fun getLastNotifiedUpdateCode(context: Context): Long =
        prefs(context).getLong("last_notified_update_code", 0L)

    fun setLastNotifiedUpdateCode(context: Context, code: Long) {
        prefs(context).edit().putLong("last_notified_update_code", code).apply()
    }

    // --- Інтерфейс ---
    fun getFontScalePercent(context: Context): Int =
        prefs(context).getInt("font_scale_percent", 100)

    fun setFontScalePercent(context: Context, percent: Int) {
        prefs(context).edit().putInt("font_scale_percent", percent).apply()
    }

    fun getThemeMode(context: Context): String =
        prefs(context).getString("theme_mode", "auto") ?: "auto"

    fun setThemeMode(context: Context, mode: String) {
        prefs(context).edit().putString("theme_mode", mode).apply()
    }
}
