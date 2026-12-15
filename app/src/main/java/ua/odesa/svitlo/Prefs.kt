package ua.odesa.svitlo

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val PREF_NAME = "odesa_svitlo_prefs"

    private const val KEY_QUEUE = "selected_queue"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_CHANGE_NOTIFY = "change_notify_enabled"
    private const val KEY_REMINDER_ENABLED = "reminder_enabled"
    private const val KEY_REMINDER_MINS = "reminder_minutes"
    private const val KEY_CACHED_JSON = "cached_schedule_json"
    private const val KEY_LAST_NOTIFIED_REM = "last_notified_rem_key"
    private const val KEY_LAST_DIFF_SIG = "last_diff_sig_"

    val ALL_QUEUES = listOf(
        "1.1", "1.2", "2.1", "2.2", "3.1", "3.2",
        "4.1", "4.2", "5.1", "5.2", "6.1", "6.2"
    )

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getQueue(context: Context): String {
        val q = prefs(context).getString(KEY_QUEUE, "2.1") ?: "2.1"
        return if (ALL_QUEUES.contains(q)) q else "2.1"
    }

    fun setQueue(context: Context, queue: String) {
        if (ALL_QUEUES.contains(queue)) {
            prefs(context).edit().putString(KEY_QUEUE, queue).apply()
        }
    }

    fun getThemeMode(context: Context): String =
        prefs(context).getString(KEY_THEME, "auto") ?: "auto"

    fun setThemeMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_THEME, mode).apply()
    }

    fun isChangeNotifyEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CHANGE_NOTIFY, true)

    fun setChangeNotifyEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CHANGE_NOTIFY, enabled).apply()
    }

    fun isReminderEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_REMINDER_ENABLED, true)

    fun setReminderEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_REMINDER_ENABLED, enabled).apply()
    }

    fun getReminderMinutes(context: Context): Int =
        prefs(context).getInt(KEY_REMINDER_MINS, 15)

    fun setReminderMinutes(context: Context, mins: Int) {
        prefs(context).edit().putInt(KEY_REMINDER_MINS, mins).apply()
    }

    fun getCachedJson(context: Context): String? =
        prefs(context).getString(KEY_CACHED_JSON, null)

    fun setCachedJson(context: Context, rawJson: String) {
        prefs(context).edit().putString(KEY_CACHED_JSON, rawJson).apply()
    }

    fun getLastNotifiedReminderKey(context: Context): String =
        prefs(context).getString(KEY_LAST_NOTIFIED_REM, "") ?: ""

    fun setLastNotifiedReminderKey(context: Context, key: String) {
        prefs(context).edit().putString(KEY_LAST_NOTIFIED_REM, key).apply()
    }

    fun getLastDiffSignature(context: Context, queue: String): String =
        prefs(context).getString(KEY_LAST_DIFF_SIG + queue, "") ?: ""

    fun setLastDiffSignature(context: Context, queue: String, sig: String) {
        prefs(context).edit().putString(KEY_LAST_DIFF_SIG + queue, sig).apply()
    }
}
