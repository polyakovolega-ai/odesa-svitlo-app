package ua.odesa.svitlo

import android.content.Context
import java.util.Calendar

object Prefs {
    private const val FILE = "odesa_svitlo_prefs"

    const val SITE_URL = "https://polyakovolega-ai.github.io/odesa-svitlo/"
    const val SCHEDULE_JSON_URL = "https://polyakovolega-ai.github.io/odesa-svitlo/schedule.json"

    val ALL_QUEUES = listOf(
        "1.1", "1.2", "2.1", "2.2", "3.1", "3.2",
        "4.1", "4.2", "5.1", "5.2", "6.1", "6.2"
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // Основні
    fun getQueue(ctx: Context): String = sp(ctx).getString("queue", "2.1") ?: "2.1"
    fun setQueue(ctx: Context, q: String) = sp(ctx).edit().putString("queue", q).apply()

    fun getRemindMinutes(ctx: Context): Int = sp(ctx).getInt("remind_min", 30)
    fun setRemindMinutes(ctx: Context, min: Int) = sp(ctx).edit().putInt("remind_min", min).apply()

    fun getSyncIntervalMinutes(ctx: Context): Int = sp(ctx).getInt("sync_interval_min", 15)
    fun setSyncIntervalMinutes(ctx: Context, min: Int) = sp(ctx).edit().putInt("sync_interval_min", min).apply()

    // Режим відображення, тема та масштаб шрифту
    fun isCompactMode(ctx: Context): Boolean = sp(ctx).getBoolean("ui_compact_mode", false)
    fun setCompactMode(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("ui_compact_mode", v).apply()

    fun isShowCompactInGear(ctx: Context): Boolean = sp(ctx).getBoolean("ui_show_compact_in_gear", true)
    fun setShowCompactInGear(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("ui_show_compact_in_gear", v).apply()

    fun getThemeMode(ctx: Context): String = sp(ctx).getString("ui_theme_mode", "auto") ?: "auto"
    fun setThemeMode(ctx: Context, mode: String) {
        val clean = if (mode in listOf("auto", "light", "dark")) mode else "auto"
        sp(ctx).edit().putString("ui_theme_mode", clean).apply()
    }

    fun getFontScalePercent(ctx: Context): Int = sp(ctx).getInt("ui_font_scale_pct", 100)
    fun setFontScalePercent(ctx: Context, pct: Int) =
        sp(ctx).edit().putInt("ui_font_scale_pct", pct.coerceIn(90, 150)).apply()

    // Сповіщення
    fun isAlarmsEnabled(ctx: Context): Boolean = isNotifyBeforeOff(ctx) || isNotifyBeforeOn(ctx)
    fun setAlarmsEnabled(ctx: Context, enabled: Boolean) {
        sp(ctx).edit()
            .putBoolean("notify_before_off", enabled)
            .putBoolean("notify_before_on", enabled)
            .apply()
    }

    fun isNotifyBeforeOff(ctx: Context): Boolean = sp(ctx).getBoolean("notify_before_off", true)
    fun setNotifyBeforeOff(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("notify_before_off", v).apply()

    fun isNotifyBeforeOn(ctx: Context): Boolean = sp(ctx).getBoolean("notify_before_on", true)
    fun setNotifyBeforeOn(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("notify_before_on", v).apply()

    fun isChangeAlertsEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("change_alerts", true)
    fun setChangeAlertsEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("change_alerts", v).apply()

    fun isNotifyTomorrowEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("notify_tomorrow", true)
    fun setNotifyTomorrowEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("notify_tomorrow", v).apply()

    fun isNotifyEmergencyEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("notify_emergency", true)
    fun setNotifyEmergencyEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("notify_emergency", v).apply()

    // Тихі години
    fun isQuietHoursEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("quiet_enabled", false)
    fun setQuietHoursEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("quiet_enabled", v).apply()

    fun getQuietStartHour(ctx: Context): Int = sp(ctx).getInt("quiet_start_h", 23)
    fun setQuietStartHour(ctx: Context, h: Int) = sp(ctx).edit().putInt("quiet_start_h", h.coerceIn(0, 23)).apply()

    fun getQuietEndHour(ctx: Context): Int = sp(ctx).getInt("quiet_end_h", 7)
    fun setQuietEndHour(ctx: Context, h: Int) = sp(ctx).edit().putInt("quiet_end_h", h.coerceIn(0, 23)).apply()

    fun isInQuietHours(ctx: Context, cal: Calendar = Calendar.getInstance()): Boolean {
        if (!isQuietHoursEnabled(ctx)) return false
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val start = getQuietStartHour(ctx)
        val end = getQuietEndHour(ctx)
        return when {
            start == end -> false
            start < end -> h in start until end
            else -> h >= start || h < end
        }
    }

    // Конструктор блоків екрана
    fun isShowWeather(ctx: Context): Boolean = sp(ctx).getBoolean("ui_show_weather", true)
    fun setShowWeather(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("ui_show_weather", v).apply()

    fun isShowNotices(ctx: Context): Boolean = sp(ctx).getBoolean("ui_show_notices", true)
    fun setShowNotices(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("ui_show_notices", v).apply()

    fun isShowHistory(ctx: Context): Boolean = sp(ctx).getBoolean("ui_show_history", true)
    fun setShowHistory(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("ui_show_history", v).apply()

    fun isShowFavorites(ctx: Context): Boolean = sp(ctx).getBoolean("ui_show_favorites", true)
    fun setShowFavorites(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("ui_show_favorites", v).apply()

    fun isShowLiveVoting(ctx: Context): Boolean = sp(ctx).getBoolean("ui_show_live_voting", true)
    fun setShowLiveVoting(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("ui_show_live_voting", v).apply()

    // Налаштування віджета
    fun isWidgetShowTimeline(ctx: Context): Boolean = sp(ctx).getBoolean("widget_show_timeline", true)
    fun setWidgetShowTimeline(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("widget_show_timeline", v).apply()

    fun isWidgetTransparent(ctx: Context): Boolean = sp(ctx).getBoolean("widget_transparent", false)
    fun setWidgetTransparent(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("widget_transparent", v).apply()

    // Кеш та службові дані
    fun getCachedRawJson(ctx: Context): String = sp(ctx).getString("cached_raw_json", "") ?: ""
    fun setCachedRawJson(ctx: Context, json: String) = sp(ctx).edit().putString("cached_raw_json", json).apply()

    fun getLastSync(ctx: Context): String = sp(ctx).getString("last_sync", "") ?: ""
    fun setLastSync(ctx: Context, v: String) = sp(ctx).edit().putString("last_sync", v).apply()

    fun getCachedIntervals(ctx: Context): String = sp(ctx).getString("cached_intervals", "") ?: ""
    fun setCachedIntervals(ctx: Context, v: String) = sp(ctx).edit().putString("cached_intervals", v).apply()

    fun getCachedSlots(ctx: Context): String = sp(ctx).getString("cached_slots", "") ?: ""
    fun setCachedSlots(ctx: Context, v: String) = sp(ctx).edit().putString("cached_slots", v).apply()

    fun getLastError(ctx: Context): String = sp(ctx).getString("last_error", "") ?: ""
    fun setLastError(ctx: Context, v: String) = sp(ctx).edit().putString("last_error", v).apply()

    fun getLastScheduleSig(ctx: Context): String = sp(ctx).getString("last_sched_sig", "") ?: ""
    fun setLastScheduleSig(ctx: Context, v: String) = sp(ctx).edit().putString("last_sched_sig", v).apply()

    fun getLastTomorrowKey(ctx: Context): String = sp(ctx).getString("last_tomorrow_key", "") ?: ""
    fun setLastTomorrowKey(ctx: Context, v: String) = sp(ctx).edit().putString("last_tomorrow_key", v).apply()

    fun getLastEmergencySig(ctx: Context): String = sp(ctx).getString("last_emergency_sig", "") ?: ""
    fun setLastEmergencySig(ctx: Context, v: String) = sp(ctx).edit().putString("last_emergency_sig", v).apply()

    // Оновлення додатку
    fun getLastNotifiedUpdateCode(ctx: Context): Long = sp(ctx).getLong("last_notified_update_code", 0L)
    fun setLastNotifiedUpdateCode(ctx: Context, code: Long) = sp(ctx).edit().putLong("last_notified_update_code", code).apply()

    fun getLatestKnownBuild(ctx: Context): Long = sp(ctx).getLong("latest_known_build", 0L)
    fun setLatestKnownBuild(ctx: Context, build: Long) = sp(ctx).edit().putLong("latest_known_build", build).apply()

    fun getLatestKnownTag(ctx: Context): String = sp(ctx).getString("latest_known_tag", "") ?: ""
    fun setLatestKnownTag(ctx: Context, tag: String) = sp(ctx).edit().putString("latest_known_tag", tag).apply()

    fun getLatestKnownChangelog(ctx: Context): String = sp(ctx).getString("latest_known_changelog", "") ?: ""
    fun setLatestKnownChangelog(ctx: Context, text: String) = sp(ctx).edit().putString("latest_known_changelog", text).apply()
}
