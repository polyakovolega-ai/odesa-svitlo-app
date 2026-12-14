package ua.odesa.svitlo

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
    val slots48: BooleanArray, // true = світло є, false = відключення
    val offIntervals: List<TimeInterval>,
    val tomorrowSlots48: BooleanArray? = null
) {
    val signature: String
        get() = offIntervals.joinToString(", ") { it.format() }.ifEmpty { "без відключень" }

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

    fun fetchAndParse(queue: String): DaySchedule? {
        val url = URL("${Prefs.SCHEDULE_JSON_URL}?t=${System.currentTimeMillis()}")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 10000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "OdesaSvitloApp/1.0")
        }
        return try {
            if (conn.responseCode != 200) return null
            val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            parseJson(text, queue)
        } finally {
            conn.disconnect()
        }
    }

    fun parseJson(jsonText: String, queue: String): DaySchedule? {
        val root = JSONObject(jsonText)

        // Try common root layouts for today's schedule
        val todayNode = findQueueNode(root, queue, listOf("today", "queues", "groups", "schedule", "data", "fact"))
            ?: return null

        val slots = parseNodeToSlots48(todayNode) ?: return null
        val intervals = slotsToOffIntervals(slots)

        // Optional tomorrow schedule
        val tomorrowRoot = root.optJSONObject("tomorrow")
        val tomorrowSlots = if (tomorrowRoot != null) {
            val tNode = findQueueNode(tomorrowRoot, queue, listOf("queues", "groups", "schedule", "data"))
            if (tNode != null) parseNodeToSlots48(tNode) else null
        } else {
            val qObj = findQueueObject(root, queue)
            val tVal = qObj?.opt("tomorrow")
            if (tVal != null) parseNodeToSlots48(tVal) else null
        }

        return DaySchedule(queue, slots, intervals, tomorrowSlots)
    }

    private fun findQueueObject(root: JSONObject, queue: String): JSONObject? {
        val containers = listOf("queues", "groups", "data", "schedule")
        for (c in containers) {
            val obj = root.optJSONObject(c)
            if (obj != null && obj.has(queue)) {
                return obj.optJSONObject(queue)
            }
        }
        return root.optJSONObject(queue)
    }

    private fun findQueueNode(root: JSONObject, queue: String, containers: List<String>): Any? {
        // 1. Direct queue key at root
        if (root.has(queue)) {
            val v = root.get(queue)
            if (v is JSONObject && v.has("today")) return v.get("today")
            if (v is JSONObject && v.has("slots")) return v.get("slots")
            if (v is JSONObject && v.has("intervals")) return v.get("intervals")
            return v
        }
        // 2. Inside container (e.g. root.today["2.1"] or root.queues["2.1"])
        for (c in containers) {
            val sub = root.optJSONObject(c) ?: continue
            if (sub.has(queue)) {
                val v = sub.get(queue)
                if (v is JSONObject) {
                    if (v.has("today")) return v.get("today")
                    if (v.has("slots")) return v.get("slots")
                    if (v.has("intervals")) return v.get("intervals")
                    if (v.has("off")) return v.get("off")
                }
                return v
            }
            // Nested e.g. root.today.queues["2.1"]
            for (c2 in listOf("queues", "groups", "data", "schedule")) {
                val sub2 = sub.optJSONObject(c2)
                if (sub2 != null && sub2.has(queue)) {
                    return sub2.get(queue)
                }
            }
        }
        return null
    }

    private fun parseNodeToSlots48(node: Any): BooleanArray? {
        // Case A: JSONArray
        if (node is JSONArray) {
            if (node.length() == 48) {
                val slots = BooleanArray(48) { true }
                for (i in 0 until 48) {
                    slots[i] = isSlotLightOn(node.get(i))
                }
                return slots
            }
            if (node.length() == 24) {
                val slots = BooleanArray(48) { true }
                for (i in 0 until 24) {
                    val on = isSlotLightOn(node.get(i))
                    slots[i * 2] = on
                    slots[i * 2 + 1] = on
                }
                return slots
            }
            // Array of interval strings ["02:00-06:00", ...] or objects [{start, end}]
            val slots = BooleanArray(48) { true }
            for (i in 0 until node.length()) {
                val item = node.get(i)
                when (item) {
                    is String -> markOffIntervalsFromString(item, slots)
                    is JSONObject -> {
                        val s = item.optString("start", item.optString("from", ""))
                        val e = item.optString("end", item.optString("to", ""))
                        if (s.isNotEmpty() && e.isNotEmpty()) {
                            markOffRange(parseTimeToMin(s), parseTimeToMin(e), slots)
                        }
                    }
                }
            }
            return slots
        }

        // Case B: String of intervals "12:30-16:30, 23:00-24:00"
        if (node is String) {
            val slots = BooleanArray(48) { true }
            markOffIntervalsFromString(node, slots)
            return slots
        }

        // Case C: JSONObject with "slots", "intervals", "hours", or hour keys "0".."23"
        if (node is JSONObject) {
            for (k in listOf("slots", "intervals", "off", "outages", "today")) {
                if (node.has(k)) {
                    val res = parseNodeToSlots48(node.get(k))
                    if (res != null) return res
                }
            }
            // Hour map "0".."23" or "00".."23"
            if (node.has("0") || node.has("00") || node.has("1")) {
                val slots = BooleanArray(48) { true }
                for (h in 0 until 24) {
                    val v = node.opt(h.toString()) ?: node.opt(String.format("%02d", h)) ?: continue
                    val on = isSlotLightOn(v)
                    slots[h * 2] = on
                    slots[h * 2 + 1] = on
                }
                return slots
            }
        }
        return null
    }

    private fun isSlotLightOn(v: Any?): Boolean {
        return when (v) {
            is Boolean -> v
            is Number -> v.toInt() == 1 || v.toInt() > 0 && v.toInt() != 2 // 1=on, 0=off
            is String -> {
                val s = v.trim().lowercase()
                when (s) {
                    "0", "off", "no", "false", "outage", "blackout", "definite", "red" -> false
                    else -> true
                }
            }
            else -> true
        }
    }

    private val INTERVAL_REGEX = Regex("""(\d{1,2}:\d{2})\s*[-–—]\s*(\d{1,2}:\d{2})""")

    private fun markOffIntervalsFromString(text: String, slots: BooleanArray) {
        INTERVAL_REGEX.findAll(text).forEach { m ->
            val s = parseTimeToMin(m.groupValues[1])
            val e = parseTimeToMin(m.groupValues[2])
            markOffRange(s, e, slots)
        }
    }

    private fun parseTimeToMin(hhmm: String): Int {
        val parts = hhmm.trim().split(":")
        if (parts.size != 2) return -1
        val h = parts[0].toIntOrNull() ?: return -1
        val m = parts[1].toIntOrNull() ?: return -1
        return (h * 60 + m).coerceIn(0, 1440)
    }

    private fun markOffRange(startMin: Int, endMin: Int, slots: BooleanArray) {
        if (startMin < 0 || endMin <= startMin) return
        val startIdx = (startMin / 30).coerceIn(0, 47)
        val endIdx = ((endMin + 29) / 30).coerceIn(0, 48)
        for (i in startIdx until endIdx) {
            slots[i] = false
        }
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
        if (start != -1) {
            list.add(TimeInterval(start, 1440))
        }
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
