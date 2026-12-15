package ua.odesa.svitlo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

data class TimeInterval(val startMin: Int, val endMin: Int) {
    fun format(): String = "${formatMin(startMin)}–${formatMin(endMin)}"
    companion object {
        fun formatMin(m: Int): String {
            val clamped = m.coerceIn(0, 1440)
            val h = clamped / 60
            val min = clamped % 60
            return String.format("%02d:%02d", h, min)
        }
    }
}

data class TransitionEvent(
    val minuteOfDay: Int,
    val isDayTomorrow: Boolean,
    val turningLightOn: Boolean
)

data class DaySchedule(
    val queue: String,
    val slots48: BooleanArray,
    val offIntervals: List<TimeInterval>,
    val tomorrowSlots48: BooleanArray? = null,
    val emergencyActive: Boolean = false,
    val emergencyText: String = ""
) {
    val signature: String
        get() = offIntervals.joinToString(", ") { it.format() }.ifEmpty { "без відключень" }

    val tomorrowSignature: String?
        get() = tomorrowSlots48?.let { s ->
            ScheduleParser.slotsToOffIntervals(s)
                .joinToString(", ") { it.format() }
                .ifEmpty { "без відключень" }
        }

    val slotsString: String
        get() = slots48.joinToString("") { if (it) "1" else "0" }

    fun isLightNow(nowMin: Int): Boolean {
        val idx = (nowMin / 30).coerceIn(0, 47)
        return slots48[idx]
    }

    fun getTransitions(): List<TransitionEvent> {
        val list = mutableListOf<TransitionEvent>()
        for (i in 1 until 48) {
            if (slots48[i] != slots48[i - 1]) {
                list.add(TransitionEvent(i * 30, false, slots48[i]))
            }
        }
        if (tomorrowSlots48 != null) {
            if (tomorrowSlots48[0] != slots48[47]) {
                list.add(TransitionEvent(0, true, tomorrowSlots48[0]))
            }
            for (i in 1 until 48) {
                if (tomorrowSlots48[i] != tomorrowSlots48[i - 1]) {
                    list.add(TransitionEvent(i * 30, true, tomorrowSlots48[i]))
                }
            }
        }
        return list
    }

    fun getNextTransition(nowMin: Int): TransitionEvent? {
        return getTransitions().firstOrNull { ev ->
            if (ev.isDayTomorrow) true else ev.minuteOfDay > nowMin
        }
    }
}

object ScheduleParser {

    fun fetchAndParse(queue: String): DaySchedule? = fetchAndParse(null, queue)

    fun fetchAndParse(ctx: Context?, queue: String): DaySchedule? {
        val url = URL("${Prefs.SCHEDULE_JSON_URL}?t=${System.currentTimeMillis()}")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 10000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "OdesaSvitloApp/1.2")
        }
        return try {
            if (conn.responseCode != 200) return null
            val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val parsed = parseJson(text, queue)
            if (parsed != null && ctx != null) {
                Prefs.setCachedRawJson(ctx, text)
            }
            parsed
        } finally {
            conn.disconnect()
        }
    }

    fun parseJson(jsonText: String, queue: String): DaySchedule? {
        val root = JSONObject(jsonText)

        val slots = parseIndexArray(root.optJSONObject("queues_30m")?.optJSONArray(queue), isHalfHour = true)
            ?: parseIndexArray(root.optJSONObject("queues")?.optJSONArray(queue), isHalfHour = false)
            ?: return null

        val intervals = slotsToOffIntervals(slots)

        val tomorrowRoot = root.optJSONObject("tomorrow")
        val tomorrowSlots =
            parseIndexArray(root.optJSONObject("tomorrow_queues_30m")?.optJSONArray(queue), isHalfHour = true)
                ?: parseIndexArray(tomorrowRoot?.optJSONObject("queues_30m")?.optJSONArray(queue), isHalfHour = true)
                ?: parseIndexArray(root.optJSONObject("tomorrow_queues")?.optJSONArray(queue), isHalfHour = false)
                ?: parseIndexArray(tomorrowRoot?.optJSONObject("queues")?.optJSONArray(queue), isHalfHour = false)

        val emergencyObj = root.optJSONObject("emergency")
        val emergencyActive = emergencyObj?.optBoolean("active", false) ?: false
        val emergencyText = emergencyObj?.optString("text", "")?.trim() ?: ""

        return DaySchedule(queue, slots, intervals, tomorrowSlots, emergencyActive, emergencyText)
    }

    private fun parseIndexArray(arr: JSONArray?, isHalfHour: Boolean): BooleanArray? {
        if (arr == null) return null
        val slots = BooleanArray(48) { true }
        for (i in 0 until arr.length()) {
            val idx = arr.optInt(i, -1)
            if (isHalfHour) {
                if (idx in 0..47) slots[idx] = false
            } else {
                if (idx in 0..23) {
                    slots[idx * 2] = false
                    slots[idx * 2 + 1] = false
                }
            }
        }
        return slots
    }

    fun slotsToOffIntervals(slots: BooleanArray): List<TimeInterval> {
        val list = mutableListOf<TimeInterval>()
        var start = -1
        for (i in 0 until 48) {
            if (!slots[i] && start == -1) {
                start = i * 30
            } else if (slots[i] && start != -1) {
                list.add(TimeInterval(start, i * 30))
                start = -1
            }
        }
        if (start != -1) list.add(TimeInterval(start, 1440))
        return list
    }

    fun slotsFromCachedString(str: String): BooleanArray? {
        if (str.length != 48) return null
        return BooleanArray(48) { i -> str[i] == '1' }
    }

    fun nowMinutesOfDay(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }
}
