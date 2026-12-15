package ua.odesa.svitlo

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class IntervalItem(
    val startSlot: Int,
    val endSlot: Int,
    val state: Int // 0 = light ON, 1 = light OFF, 2 = grey/maybe, -1 = unpublished
) {
    val startTime: String get() = WidgetScheduleParser.slotToTime(startSlot)
    val endTime: String get() = WidgetScheduleParser.slotToTime(endSlot)
    val rangeText: String get() = "$startTime–$endTime"
    val durationHoursText: String get() = WidgetScheduleParser.formatSlotsDuration(endSlot - startSlot)
}

data class QueueDaySnapshot(
    val queue: String,
    val updatedAtRaw: String,
    val updatedLabel: String,
    val emergencyActive: Boolean,
    val emergencyText: String,
    val todayStates: IntArray,
    val tomorrowStates: IntArray,
    val hasTomorrow: Boolean,
    val curSlot: Int,
    val curState: Int,
    val secondsToChange: Int,
    val nextChangeLabel: String,
    val nextLightWindowText: String,
    val nextEventShortText: String,
    val todayOffSlotsCount: Int,
    val upcomingIntervals: List<IntervalItem>
)

data class ScheduleDiffReport(
    val changed: Boolean,
    val headline: String,
    val details: String
)

object WidgetScheduleParser {

    fun slotToTime(slot: Int): String {
        val c = slot.coerceIn(0, 48)
        val h = c / 2
        val m = (c % 2) * 30
        return String.format(Locale.US, "%02d:%02d", h, m)
    }

    fun formatSlotsDuration(slots: Int): String {
        val halfHours = slots.coerceAtLeast(0)
        return if (halfHours % 2 == 0) {
            "${halfHours / 2} год"
        } else {
            String.format(Locale.US, "%.1f год", halfHours / 2.0)
        }
    }

    fun formatCountdownShort(totalSeconds: Int): String {
        if (totalSeconds <= 0) return "Без змін"
        val hrs = totalSeconds / 3600
        val mins = (totalSeconds % 3600) / 60
        return String.format(Locale.US, "%02d:%02d", hrs, mins)
    }

    fun formatCountdownWords(totalSeconds: Int): String {
        if (totalSeconds <= 0) return "Без змін"
        val hrs = totalSeconds / 3600
        val mins = (totalSeconds % 3600) / 60
        return if (hrs > 0) {
            String.format(Locale.US, "%02d год %02d хв", hrs, mins)
        } else {
            String.format(Locale.US, "%d хв", mins.coerceAtLeast(1))
        }
    }

    fun parseSnapshot(rawJson: String?, queue: String, nowCal: Calendar = Calendar.getInstance()): QueueDaySnapshot {
        val todayStates = IntArray(48) { 0 }
        val tomorrowStates = IntArray(48) { -1 }
        var hasTomorrow = false
        var updatedAtRaw = ""
        var emergencyActive = false
        var emergencyText = ""

        if (!rawJson.isNullOrBlank()) {
            try {
                val root = JSONObject(rawJson)
                updatedAtRaw = root.optString("updated_at", "")

                val emObj = root.optJSONObject("emergency")
                if (emObj != null && emObj.optBoolean("active", false)) {
                    emergencyActive = true
                    emergencyText = emObj.optString("text", "Діють екстрені відключення")
                }

                val offSlotsToday = extractSlotsForQueue(root, queue, "queues_30m", "queues")
                for (s in offSlotsToday) {
                    if (s in 0..47) todayStates[s] = 1
                }
                val maybeSlotsToday = extractSlotsForQueue(root, queue, "maybe_queues_30m", "maybe_queues")
                for (s in maybeSlotsToday) {
                    if (s in 0..47 && todayStates[s] == 0) todayStates[s] = 2
                }

                val tomDateStr = root.optString("tomorrow_date", "")
                val isTomValid = isTomorrowDateMatching(tomDateStr, nowCal)
                if (isTomValid) {
                    val offSlotsTom = extractSlotsForQueue(root, queue, "tomorrow_queues_30m", "tomorrow_queues")
                    val maybeSlotsTom = extractSlotsForQueue(root, queue, "tomorrow_maybe_queues_30m", "tomorrow_maybe_queues")
                    if (offSlotsTom.isNotEmpty() || maybeSlotsTom.isNotEmpty()) {
                        hasTomorrow = true
                        for (i in 0..47) tomorrowStates[i] = 0
                        for (s in offSlotsTom) {
                            if (s in 0..47) tomorrowStates[s] = 1
                        }
                        for (s in maybeSlotsTom) {
                            if (s in 0..47 && tomorrowStates[s] == 0) tomorrowStates[s] = 2
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        val curH = nowCal.get(Calendar.HOUR_OF_DAY)
        val curM = nowCal.get(Calendar.MINUTE)
        val curS = nowCal.get(Calendar.SECOND)
        val curSlot = (curH * 2 + if (curM >= 30) 1 else 0).coerceIn(0, 47)
        val curState = todayStates[curSlot]
        val nowTotalSec = curH * 3600 + curM * 60 + curS

        var targetSec = -1
        var nextChangeLabel = ""
        for (s in (curSlot + 1)..47) {
            if (todayStates[s] != curState) {
                targetSec = s * 1800 - nowTotalSec
                nextChangeLabel = "о ${slotToTime(s)}"
                break
            }
        }
        if (targetSec < 0 && curState == 1) {
            val endOfDaySec = 48 * 1800 - nowTotalSec
            if (hasTomorrow) {
                var extraSlots = 0
                while (extraSlots < 48 && tomorrowStates[extraSlots] == 1) {
                    extraSlots++
                }
                if (extraSlots > 0) {
                    targetSec = endOfDaySec + extraSlots * 1800
                    nextChangeLabel = "завтра о ${slotToTime(extraSlots)}"
                } else {
                    targetSec = endOfDaySec
                    nextChangeLabel = "до 24:00"
                }
            } else {
                targetSec = endOfDaySec
                nextChangeLabel = "до 24:00"
            }
        }

        val allIntervals = groupIntervals(todayStates)
        val upcoming = allIntervals.filter { it.endSlot > curSlot }

        val greenIntervals = allIntervals.filter { it.state == 0 && it.endSlot > curSlot }
        val nextLightWindowText = if (greenIntervals.isEmpty()) {
            "до кінця доби не очікується"
        } else {
            val first = greenIntervals[0]
            if (curSlot in first.startSlot until first.endSlot) {
                "зараз до ${first.endTime}"
            } else {
                "${first.startTime}–${first.endTime}"
            }
        }

        val nextOpposite = allIntervals.firstOrNull { it.startSlot > curSlot && it.state != curState }
        val nextEventShortText = when {
            nextOpposite != null -> "Далі: ${nextOpposite.rangeText}"
            targetSec > 0 && nextChangeLabel.isNotEmpty() -> "Зміна $nextChangeLabel"
            else -> "До кінця доби без змін"
        }

        val todayOffCount = todayStates.count { it == 1 }
        val updatedLabel = formatUpdatedLabel(updatedAtRaw, nowCal)

        return QueueDaySnapshot(
            queue = queue,
            updatedAtRaw = updatedAtRaw,
            updatedLabel = updatedLabel,
            emergencyActive = emergencyActive,
            emergencyText = emergencyText,
            todayStates = todayStates,
            tomorrowStates = tomorrowStates,
            hasTomorrow = hasTomorrow,
            curSlot = curSlot,
            curState = curState,
            secondsToChange = targetSec,
            nextChangeLabel = nextChangeLabel,
            nextLightWindowText = nextLightWindowText,
            nextEventShortText = nextEventShortText,
            todayOffSlotsCount = todayOffCount,
            upcomingIntervals = upcoming
        )
    }

    private fun extractSlotsForQueue(root: JSONObject, queue: String, key30m: String, key1h: String): List<Int> {
        val obj30 = root.optJSONObject(key30m)
        if (obj30 != null && obj30.has(queue)) {
            val arr = obj30.optJSONArray(queue) ?: JSONArray()
            val list = ArrayList<Int>(arr.length())
            for (i in 0 until arr.length()) {
                val v = arr.optInt(i, -1)
                if (v in 0..47) list.add(v)
            }
            return list.distinct().sorted()
        }
        val obj1h = root.optJSONObject(key1h)
        if (obj1h != null && obj1h.has(queue)) {
            val arr = obj1h.optJSONArray(queue) ?: JSONArray()
            val list = ArrayList<Int>(arr.length() * 2)
            for (i in 0 until arr.length()) {
                val h = arr.optInt(i, -1)
                if (h in 0..23) {
                    list.add(h * 2)
                    list.add(h * 2 + 1)
                }
            }
            return list.distinct().sorted()
        }
        return emptyList()
    }

    fun groupIntervals(states: IntArray): List<IntervalItem> {
        val result = ArrayList<IntervalItem>()
        var start = 0
        for (s in 1..48) {
            if (s == 48 || states[s] != states[start]) {
                result.add(IntervalItem(start, s, states[start]))
                start = s
            }
        }
        return result
    }

    private fun isTomorrowDateMatching(tomDateStr: String, nowCal: Calendar): Boolean {
        if (tomDateStr.isBlank()) return true
        val tomCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        val expected = String.format(
            Locale.US,
            "%04d-%02d-%02d",
            tomCal.get(Calendar.YEAR),
            tomCal.get(Calendar.MONTH) + 1,
            tomCal.get(Calendar.DAY_OF_MONTH)
        )
        return tomDateStr.take(10) == expected
    }

    private fun formatUpdatedLabel(raw: String, nowCal: Calendar): String {
        if (raw.isBlank()) return "щойно"
        try {
            val clean = raw.trim().replace(" ", "T")
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
            if (clean.endsWith("Z")) {
                parser.timeZone = TimeZone.getTimeZone("UTC")
            }
            val dt: Date = parser.parse(clean.take(19)) ?: return raw.take(16)
            val dtCal = Calendar.getInstance().apply { time = dt }
            val hm = String.format(
                Locale.US,
                "%02d:%02d",
                dtCal.get(Calendar.HOUR_OF_DAY),
                dtCal.get(Calendar.MINUTE)
            )
            val sameDay = dtCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
                dtCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
            return if (sameDay) "сьогодні о $hm" else hm
        } catch (_: Exception) {
            return raw.take(16)
        }
    }
}

object ScheduleDiffCalculator {

    private val ISO_DATE_RE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun extractDateKey(updatedAtRaw: String?): String {
        val prefix = updatedAtRaw?.trim()?.take(10).orEmpty()
        return if (ISO_DATE_RE.matches(prefix)) prefix else ""
    }

    private fun slotsToRanges(slots: List<Int>): List<String> {
        if (slots.isEmpty()) return emptyList()
        val sorted = slots.filter { it in 0..47 }.distinct().sorted()
        if (sorted.isEmpty()) return emptyList()
        val ranges = ArrayList<String>()
        var start = sorted[0]
        var prev = sorted[0]
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur == prev + 1) {
                prev = cur
            } else {
                ranges.add("${WidgetScheduleParser.slotToTime(start)}–${WidgetScheduleParser.slotToTime(prev + 1)}")
                start = cur
                prev = cur
            }
        }
        ranges.add("${WidgetScheduleParser.slotToTime(start)}–${WidgetScheduleParser.slotToTime(prev + 1)}")
        return ranges
    }

    fun compare(
        oldSnap: QueueDaySnapshot,
        newSnap: QueueDaySnapshot,
        includeTomorrow: Boolean = true
    ): ScheduleDiffReport {
        if (oldSnap.updatedAtRaw.isBlank() || oldSnap.queue != newSnap.queue) {
            return ScheduleDiffReport(changed = false, headline = "", details = "")
        }

        val oldDate = extractDateKey(oldSnap.updatedAtRaw)
        val newDate = extractDateKey(newSnap.updatedAtRaw)
        val isDifferentDay = oldDate.isNotEmpty() && newDate.isNotEmpty() && oldDate != newDate

        val fromSlot = newSnap.curSlot.coerceIn(0, 47)

        val oldFutureOff = ArrayList<Int>()
        val newFutureOff = ArrayList<Int>()
        val addedSlots = ArrayList<Int>()
        val removedSlots = ArrayList<Int>()

        if (!isDifferentDay) {
            for (s in fromSlot..47) {
                val oldIsOff = oldSnap.todayStates[s] == 1
                val newIsOff = newSnap.todayStates[s] == 1
                if (oldIsOff) oldFutureOff.add(s)
                if (newIsOff) newFutureOff.add(s)
                if (!oldIsOff && newIsOff) addedSlots.add(s)
                if (oldIsOff && !newIsOff) removedSlots.add(s)
            }
        }

        val todayChanged = !isDifferentDay && (addedSlots.isNotEmpty() || removedSlots.isNotEmpty())
        val tomorrowJustAppeared = includeTomorrow && !oldSnap.hasTomorrow && newSnap.hasTomorrow
        val tomorrowChanged = includeTomorrow && oldSnap.hasTomorrow && newSnap.hasTomorrow &&
            !oldSnap.tomorrowStates.contentEquals(newSnap.tomorrowStates)

        if (!todayChanged && !tomorrowJustAppeared && !tomorrowChanged) {
            return ScheduleDiffReport(changed = false, headline = "", details = "")
        }

        val oldOffSlots = oldFutureOff.size
        val newOffSlots = newFutureOff.size
        val deltaSlots = newOffSlots - oldOffSlots
        val oldDur = WidgetScheduleParser.formatSlotsDuration(oldOffSlots)
        val newDur = WidgetScheduleParser.formatSlotsDuration(newOffSlots)
        val scopePrefix = if (fromSlot > 0) "до кінця доби: " else ""

        val headline = when {
            todayChanged && deltaSlots < 0 -> {
                val diff = WidgetScheduleParser.formatSlotsDuration(-deltaSlots)
                "Світла стало більше на $diff (${scopePrefix}було $oldDur, стало $newDur)"
            }
            todayChanged && deltaSlots > 0 -> {
                val diff = WidgetScheduleParser.formatSlotsDuration(deltaSlots)
                "Відключень побільшало на $diff (${scopePrefix}було $oldDur, стало $newDur)"
            }
            todayChanged && deltaSlots == 0 -> {
                "Час відключень зсунувся, тривалість без змін (${scopePrefix}$newDur)"
            }
            tomorrowJustAppeared -> {
                val tomOff = newSnap.tomorrowStates.count { it == 1 }
                "З'явився графік на завтра (без світла ${WidgetScheduleParser.formatSlotsDuration(tomOff)})"
            }
            else -> {
                "Оновився графік на завтра"
            }
        }

        val lines = ArrayList<String>()

        if (todayChanged) {
            val removedRanges = slotsToRanges(removedSlots)
            val addedRanges = slotsToRanges(addedSlots)
            if (removedRanges.isNotEmpty()) {
                lines.add("Прибрали: ${removedRanges.joinToString(", ")}")
            }
            if (addedRanges.isNotEmpty()) {
                lines.add("Додали: ${addedRanges.joinToString(", ")}")
            }
            val remainingIntervals = WidgetScheduleParser.groupIntervals(newSnap.todayStates)
                .filter { it.state == 1 && it.endSlot > fromSlot }
                .map { it.rangeText }
            val currentSummary = if (remainingIntervals.isEmpty()) "без відключень" else remainingIntervals.joinToString(", ")
            val summaryLabel = if (fromSlot > 0) "Залишок сьогодні" else "Сьогодні"
            lines.add("$summaryLabel: $currentSummary")
        }

        if (tomorrowJustAppeared || tomorrowChanged) {
            val tomIntervals = WidgetScheduleParser.groupIntervals(newSnap.tomorrowStates)
                .filter { it.state == 1 }
                .map { it.rangeText }
            val tomSummary = if (tomIntervals.isEmpty()) "без відключень" else tomIntervals.joinToString(", ")
            lines.add("Завтра: $tomSummary")
        }

        return ScheduleDiffReport(
            changed = true,
            headline = headline,
            details = lines.joinToString("\n")
        )
    }
}
