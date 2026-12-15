package ua.odesa.svitlo

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import java.util.Calendar

object WidgetUpdater {

    const val ACTION_REFRESH = "ua.odesa.svitlo.ACTION_WIDGET_REFRESH"
    const val ACTION_TICK = "ua.odesa.svitlo.ACTION_WIDGET_TICK"

    fun requestPinWidget(ctx: Context, providerClass: Class<*>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val provider = ComponentName(ctx, providerClass)
            if (mgr.isRequestPinAppWidgetSupported) {
                mgr.requestPinAppWidget(provider, null, null)
                return
            }
        }
        Toast.makeText(
            ctx,
            "Затисніть порожнє місце на екрані → Віджети → Світло Одеса",
            Toast.LENGTH_LONG
        ).show()
    }

    fun hasAnyActiveWidgets(context: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(context)
        val providers = listOf(
            Widget1x1Provider::class.java,
            Widget2x1Provider::class.java,
            Widget2x2Provider::class.java,
            Widget4x1Provider::class.java,
            Widget3x2Provider::class.java,
            Widget4x2Provider::class.java
        )
        return providers.any { cls ->
            mgr.getAppWidgetIds(ComponentName(context, cls)).isNotEmpty()
        }
    }

    fun scheduleNextMinuteTick(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, WidgetMinuteTickReceiver::class.java).apply {
            action = ACTION_TICK
        }
        val pi = PendingIntent.getBroadcast(
            context,
            9011,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (!hasAnyActiveWidgets(context)) {
            alarmManager.cancel(pi)
            return
        }

        val now = System.currentTimeMillis()
        val nextMinute = ((now / 60_000L) + 1L) * 60_000L + 150L
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC, nextMinute, pi)
            } else {
                alarmManager.set(AlarmManager.RTC, nextMinute, pi)
            }
        } catch (_: Exception) {
        }
    }

    fun updateAllWidgets(context: Context) {
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx)
        val queue = Prefs.getQueue(appCtx)
        val rawJson = Prefs.getCachedRawJson(appCtx)
        val transparent = Prefs.isWidgetTransparent(appCtx)
        val showTimeline = Prefs.isWidgetShowTimeline(appCtx)
        val nowCal = Calendar.getInstance()
        val snap = WidgetScheduleParser.parseSnapshot(rawJson, queue, nowCal)

        val ids1x1 = mgr.getAppWidgetIds(ComponentName(appCtx, Widget1x1Provider::class.java))
        if (ids1x1.isNotEmpty()) update1x1(appCtx, mgr, ids1x1, snap, transparent)

        val ids2x1 = mgr.getAppWidgetIds(ComponentName(appCtx, Widget2x1Provider::class.java))
        if (ids2x1.isNotEmpty()) update2x1(appCtx, mgr, ids2x1, snap, transparent)

        val ids2x2 = mgr.getAppWidgetIds(ComponentName(appCtx, Widget2x2Provider::class.java))
        if (ids2x2.isNotEmpty()) update2x2(appCtx, mgr, ids2x2, snap, nowCal, transparent, showTimeline)

        val ids4x1 = mgr.getAppWidgetIds(ComponentName(appCtx, Widget4x1Provider::class.java))
        if (ids4x1.isNotEmpty()) update4x1(appCtx, mgr, ids4x1, snap, nowCal, transparent, showTimeline)

        val ids3x2 = mgr.getAppWidgetIds(ComponentName(appCtx, Widget3x2Provider::class.java))
        if (ids3x2.isNotEmpty()) update3x2(appCtx, mgr, ids3x2, snap, nowCal, transparent, showTimeline)

        val ids4x2 = mgr.getAppWidgetIds(ComponentName(appCtx, Widget4x2Provider::class.java))
        if (ids4x2.isNotEmpty()) update4x2(appCtx, mgr, ids4x2, snap, nowCal, transparent, showTimeline)

        scheduleNextMinuteTick(appCtx)
    }

    private fun widgetMinWidthDp(mgr: AppWidgetManager, id: Int, fallbackDp: Float): Float {
        return try {
            val w = mgr.getAppWidgetOptions(id)?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            if (w > 40) w.toFloat() else fallbackDp
        } catch (_: Exception) {
            fallbackDp
        }
    }

    private fun widgetMinHeightDp(mgr: AppWidgetManager, id: Int, fallbackDp: Float): Float {
        return try {
            val h = mgr.getAppWidgetOptions(id)?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
            if (h > 30) h.toFloat() else fallbackDp
        } catch (_: Exception) {
            fallbackDp
        }
    }

    private fun openAppPendingIntent(context: Context, reqCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun refreshPendingIntent(context: Context, reqCode: Int): PendingIntent {
        val intent = Intent(context, WidgetRefreshReceiver::class.java).apply {
            action = ACTION_REFRESH
        }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun update1x1(
        context: Context,
        mgr: AppWidgetManager,
        ids: IntArray,
        snap: QueueDaySnapshot,
        transparent: Boolean
    ) {
        val isOff = snap.curState == 1
        val bgRes = when {
            isOff && transparent -> R.drawable.widget_bg_red_glow_trans
            isOff -> R.drawable.widget_bg_red_glow
            transparent -> R.drawable.widget_bg_green_glow_trans
            else -> R.drawable.widget_bg_green_glow
        }
        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_1x1)
            rv.setInt(R.id.w1x1_root, "setBackgroundResource", bgRes)
            rv.setTextViewText(R.id.w1x1_queue, "Черга ${snap.queue}")
            rv.setImageViewResource(
                R.id.w1x1_icon,
                if (isOff) R.drawable.ic_power_off else R.drawable.ic_bolt
            )
            rv.setTextViewText(R.id.w1x1_status, if (isOff) "СВІТЛА НЕМАЄ" else "СВІТЛО Є")
            rv.setTextColor(R.id.w1x1_status, if (isOff) 0xFFF87171.toInt() else 0xFF34D399.toInt())
            rv.setTextViewText(R.id.w1x1_timer, WidgetScheduleParser.formatCountdownShort(snap.secondsToChange))
            rv.setOnClickPendingIntent(R.id.w1x1_root, openAppPendingIntent(context, 101))
            mgr.updateAppWidget(id, rv)
        }
    }

    fun update2x1(
        context: Context,
        mgr: AppWidgetManager,
        ids: IntArray,
        snap: QueueDaySnapshot,
        transparent: Boolean
    ) {
        val isOff = snap.curState == 1
        val bgRes = if (transparent) R.drawable.widget_bg_translucent else R.drawable.widget_bg_dark
        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_2x1)
            rv.setInt(R.id.w2x1_root, "setBackgroundResource", bgRes)
            applyStatusPill(rv, R.id.w2x1_status_pill, snap.curState, compact = true)
            rv.setTextViewText(R.id.w2x1_queue, "Черга ${snap.queue}")
            rv.setTextViewText(R.id.w2x1_label, if (isOff) "До включення:" else "До відключення:")
            rv.setTextViewText(R.id.w2x1_timer, WidgetScheduleParser.formatCountdownWords(snap.secondsToChange))
            rv.setTextColor(R.id.w2x1_timer, if (isOff) 0xFFF87171.toInt() else 0xFFF8FAFC.toInt())
            rv.setTextViewText(R.id.w2x1_next, snap.nextEventShortText)
            rv.setOnClickPendingIntent(R.id.w2x1_root, openAppPendingIntent(context, 201))
            mgr.updateAppWidget(id, rv)
        }
    }

    fun update2x2(
        context: Context,
        mgr: AppWidgetManager,
        ids: IntArray,
        snap: QueueDaySnapshot,
        nowCal: Calendar,
        transparent: Boolean,
        showTimeline: Boolean
    ) {
        val isOff = snap.curState == 1
        val bgRes = if (transparent) R.drawable.widget_bg_translucent else R.drawable.widget_bg_dark

        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_2x2)
            rv.setInt(R.id.w2x2_root, "setBackgroundResource", bgRes)
            rv.setTextViewText(R.id.w2x2_header, "⚡ Світло Одеса • Черга ${snap.queue}")
            rv.setTextViewText(R.id.w2x2_status, if (isOff) "⊘ СВІТЛА НЕМАЄ" else "⚡ СВІТЛО Є")
            rv.setTextColor(R.id.w2x2_status, if (isOff) 0xFFF87171.toInt() else 0xFF34D399.toInt())
            rv.setTextViewText(R.id.w2x2_timer, WidgetScheduleParser.formatCountdownShort(snap.secondsToChange))
            rv.setTextColor(R.id.w2x2_timer, if (isOff) 0xFFF87171.toInt() else 0xFFF8FAFC.toInt())
            if (showTimeline) {
                val barW = (widgetMinWidthDp(mgr, id, 172f) - 24f).coerceIn(135f, 340f)
                val barH = (widgetMinHeightDp(mgr, id, 145f) - 82f).coerceIn(48f, 60f)
                val bmp = ScheduleBarRenderer.renderBarBitmap(
                    context = context,
                    states48 = snap.todayStates,
                    nowCal = nowCal,
                    widthDp = barW,
                    heightDp = barH,
                    showNowBadge = true
                )
                rv.setViewVisibility(R.id.w2x2_bar_img, View.VISIBLE)
                rv.setImageViewBitmap(R.id.w2x2_bar_img, bmp)
            } else {
                rv.setViewVisibility(R.id.w2x2_bar_img, View.GONE)
            }
            rv.setTextViewText(
                R.id.w2x2_next,
                if (isOff) "Світло: ${snap.nextLightWindowText}" else snap.nextEventShortText
            )
            rv.setOnClickPendingIntent(R.id.w2x2_root, openAppPendingIntent(context, 202))
            mgr.updateAppWidget(id, rv)
        }
    }

    fun update4x1(
        context: Context,
        mgr: AppWidgetManager,
        ids: IntArray,
        snap: QueueDaySnapshot,
        nowCal: Calendar,
        transparent: Boolean,
        showTimeline: Boolean
    ) {
        val isOff = snap.curState == 1
        val bgRes = if (transparent) R.drawable.widget_bg_translucent else R.drawable.widget_bg_dark

        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_4x1)
            rv.setInt(R.id.w4x1_root, "setBackgroundResource", bgRes)
            rv.setTextViewText(R.id.w4x1_queue, "Черга ${snap.queue}")
            applyStatusPill(rv, R.id.w4x1_status_pill, snap.curState, compact = true)
            rv.setTextViewText(R.id.w4x1_timer, WidgetScheduleParser.formatCountdownWords(snap.secondsToChange))
            rv.setTextColor(R.id.w4x1_timer, if (isOff) 0xFFF87171.toInt() else 0xFFF8FAFC.toInt())
            if (showTimeline) {
                val barW = (widgetMinWidthDp(mgr, id, 310f) - 122f).coerceIn(155f, 320f)
                val barH = (widgetMinHeightDp(mgr, id, 70f) - 24f).coerceIn(44f, 54f)
                val bmp = ScheduleBarRenderer.renderBarBitmap(
                    context = context,
                    states48 = snap.todayStates,
                    nowCal = nowCal,
                    widthDp = barW,
                    heightDp = barH,
                    showNowBadge = true
                )
                rv.setViewVisibility(R.id.w4x1_bar_img, View.VISIBLE)
                rv.setImageViewBitmap(R.id.w4x1_bar_img, bmp)
            } else {
                rv.setViewVisibility(R.id.w4x1_bar_img, View.GONE)
            }
            rv.setTextViewText(R.id.w4x1_next, snap.nextEventShortText)
            rv.setOnClickPendingIntent(R.id.w4x1_root, openAppPendingIntent(context, 401))
            mgr.updateAppWidget(id, rv)
        }
    }

    fun update3x2(
        context: Context,
        mgr: AppWidgetManager,
        ids: IntArray,
        snap: QueueDaySnapshot,
        nowCal: Calendar,
        transparent: Boolean,
        showTimeline: Boolean
    ) {
        val isOff = snap.curState == 1
        val bgRes = if (transparent) R.drawable.widget_bg_translucent else R.drawable.widget_bg_dark

        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_3x2)
            rv.setInt(R.id.w3x2_root, "setBackgroundResource", bgRes)
            applyStatusPill(rv, R.id.w3x2_status_pill, snap.curState, compact = true)
            rv.setTextViewText(R.id.w3x2_queue, "Черга ${snap.queue}")
            rv.setTextViewText(R.id.w3x2_timer, WidgetScheduleParser.formatCountdownShort(snap.secondsToChange))
            rv.setTextColor(R.id.w3x2_timer, if (isOff) 0xFFF87171.toInt() else 0xFFF8FAFC.toInt())
            rv.setTextViewText(
                R.id.w3x2_timer_sub,
                if (isOff) "до включення (${snap.nextChangeLabel})" else "до відключення (${snap.nextChangeLabel})"
            )
            rv.setTextViewText(R.id.w3x2_next_window, snap.nextLightWindowText)
            if (showTimeline) {
                val totalW = widgetMinWidthDp(mgr, id, 255f)
                val barW = ((totalW - 34f) * 0.56f).coerceIn(135f, 280f)
                val bmp = ScheduleBarRenderer.renderBarBitmap(
                    context = context,
                    states48 = snap.todayStates,
                    nowCal = nowCal,
                    widthDp = barW,
                    heightDp = 48f,
                    showNowBadge = true
                )
                rv.setViewVisibility(R.id.w3x2_bar_img, View.VISIBLE)
                rv.setImageViewBitmap(R.id.w3x2_bar_img, bmp)
            } else {
                rv.setViewVisibility(R.id.w3x2_bar_img, View.GONE)
            }

            bindIntervalRows(
                rv,
                snap.upcomingIntervals,
                listOf(
                    Triple(R.id.w3x2_iv1_row, R.id.w3x2_iv1_dot, R.id.w3x2_iv1_text),
                    Triple(R.id.w3x2_iv2_row, R.id.w3x2_iv2_dot, R.id.w3x2_iv2_text),
                    Triple(R.id.w3x2_iv3_row, R.id.w3x2_iv3_dot, R.id.w3x2_iv3_text)
                )
            )

            rv.setTextViewText(R.id.w3x2_updated, "Оновлено: ${snap.updatedLabel}")
            rv.setOnClickPendingIntent(R.id.w3x2_refresh_btn, refreshPendingIntent(context, 3021))
            rv.setOnClickPendingIntent(R.id.w3x2_root, openAppPendingIntent(context, 3020))
            mgr.updateAppWidget(id, rv)
        }
    }

    fun update4x2(
        context: Context,
        mgr: AppWidgetManager,
        ids: IntArray,
        snap: QueueDaySnapshot,
        nowCal: Calendar,
        transparent: Boolean,
        showTimeline: Boolean
    ) {
        val isOff = snap.curState == 1
        val bgRes = if (transparent) R.drawable.widget_bg_translucent else R.drawable.widget_bg_dark
        val totalOffText = WidgetScheduleParser.formatSlotsDuration(snap.todayOffSlotsCount)
        val statusFooter = if (snap.emergencyActive) "🚨 Екстрені відключення" else "● Графік діє"
        val tomFooter = if (snap.hasTomorrow) "Прогноз на завтра доступний" else "Завтра очікується ввечері"

        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_4x2)
            rv.setInt(R.id.w4x2_root, "setBackgroundResource", bgRes)
            rv.setTextViewText(R.id.w4x2_header, "⚡ Світло Одеса • Черга ${snap.queue}")
            rv.setTextViewText(R.id.w4x2_off_total, "Без світла: $totalOffText")

            applyStatusPill(rv, R.id.w4x2_status_pill, snap.curState, compact = false)
            rv.setTextViewText(R.id.w4x2_timer, WidgetScheduleParser.formatCountdownShort(snap.secondsToChange))
            rv.setTextColor(R.id.w4x2_timer, if (isOff) 0xFFF87171.toInt() else 0xFFF8FAFC.toInt())
            rv.setTextViewText(
                R.id.w4x2_timer_label,
                if (isOff) "До включення (${snap.nextChangeLabel})" else "До відключення (${snap.nextChangeLabel})"
            )
            rv.setTextViewText(R.id.w4x2_next_window, "Вікно: ${snap.nextLightWindowText}")
            if (showTimeline) {
                val totalW = widgetMinWidthDp(mgr, id, 325f)
                val barW = ((totalW - 40f) * 0.57f).coerceIn(155f, 320f)
                val bmp = ScheduleBarRenderer.renderBarBitmap(
                    context = context,
                    states48 = snap.todayStates,
                    nowCal = nowCal,
                    widthDp = barW,
                    heightDp = 48f,
                    showNowBadge = true
                )
                rv.setViewVisibility(R.id.w4x2_bar_img, View.VISIBLE)
                rv.setImageViewBitmap(R.id.w4x2_bar_img, bmp)
            } else {
                rv.setViewVisibility(R.id.w4x2_bar_img, View.GONE)
            }

            bindIntervalRows(
                rv,
                snap.upcomingIntervals,
                listOf(
                    Triple(R.id.w4x2_iv1_row, R.id.w4x2_iv1_dot, R.id.w4x2_iv1_text),
                    Triple(R.id.w4x2_iv2_row, R.id.w4x2_iv2_dot, R.id.w4x2_iv2_text),
                    Triple(R.id.w4x2_iv3_row, R.id.w4x2_iv3_dot, R.id.w4x2_iv3_text)
                )
            )

            rv.setTextViewText(R.id.w4x2_footer, "$statusFooter • Оновлено ${snap.updatedLabel} • $tomFooter")
            rv.setOnClickPendingIntent(R.id.w4x2_refresh_btn, refreshPendingIntent(context, 4021))
            rv.setOnClickPendingIntent(R.id.w4x2_root, openAppPendingIntent(context, 4020))
            mgr.updateAppWidget(id, rv)
        }
    }

    private fun applyStatusPill(rv: RemoteViews, viewId: Int, state: Int, compact: Boolean) {
        when (state) {
            1 -> {
                rv.setInt(viewId, "setBackgroundResource", R.drawable.pill_red)
                rv.setTextViewText(viewId, if (compact) "⊘ Світла немає" else "⊘ СВІТЛА НЕМАЄ")
                rv.setTextColor(viewId, 0xFFF87171.toInt())
            }
            2 -> {
                rv.setInt(viewId, "setBackgroundResource", R.drawable.pill_amber)
                rv.setTextViewText(viewId, if (compact) "◐ Сіра зона" else "◐ МОЖЛИВІ ЗМІНИ")
                rv.setTextColor(viewId, 0xFFFBBF24.toInt())
            }
            else -> {
                rv.setInt(viewId, "setBackgroundResource", R.drawable.pill_green)
                rv.setTextViewText(viewId, if (compact) "⚡ Світло є" else "⚡ СВІТЛО Є")
                rv.setTextColor(viewId, 0xFF34D399.toInt())
            }
        }
    }

    private fun bindIntervalRows(
        rv: RemoteViews,
        intervals: List<IntervalItem>,
        rows: List<Triple<Int, Int, Int>>
    ) {
        for (i in rows.indices) {
            val (rowId, dotId, textId) = rows[i]
            if (i < intervals.size) {
                val iv = intervals[i]
                rv.setViewVisibility(rowId, View.VISIBLE)
                val dotRes = when (iv.state) {
                    1 -> R.drawable.dot_red
                    2 -> R.drawable.dot_amber
                    else -> R.drawable.dot_green
                }
                val label = when (iv.state) {
                    1 -> "Відключення"
                    2 -> "Сіра зона"
                    else -> "Світло є"
                }
                rv.setImageViewResource(dotId, dotRes)
                rv.setTextViewText(textId, "${iv.rangeText}  $label")
            } else {
                rv.setViewVisibility(rowId, View.GONE)
            }
        }
    }
}
