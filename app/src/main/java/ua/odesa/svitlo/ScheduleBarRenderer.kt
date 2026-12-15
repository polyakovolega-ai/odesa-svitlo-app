package ua.odesa.svitlo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.util.Calendar
import java.util.Locale

object ScheduleBarRenderer {

    private const val COLOR_GREEN = 0xFF10B981.toInt()
    private const val COLOR_RED = 0xFFEF4444.toInt()
    private const val COLOR_AMBER = 0xFFF59E0B.toInt()
    private const val COLOR_NODATA = 0xFF334155.toInt()
    private const val COLOR_NEEDLE = 0xFF38BDF8.toInt()
    private const val COLOR_PILL_BG = 0xFF1E3A5F.toInt()
    private const val COLOR_PILL_BORDER = 0xFF38BDF8.toInt()
    private const val COLOR_TICKS = 0xFF94A3B8.toInt()

    fun renderBarBitmap(
        context: Context,
        states48: IntArray,
        nowCal: Calendar = Calendar.getInstance(),
        widthDp: Float = 240f,
        heightDp: Float = 52f,
        showNowBadge: Boolean = true
    ): Bitmap {
        val density = context.resources.displayMetrics.density.coerceAtLeast(1.5f)
        val widthPx = (widthDp * density).toInt().coerceAtLeast(240)
        val heightPx = (heightDp * density).toInt().coerceAtLeast(56)

        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)

        val sidePad = 4f * density
        val topBadgeSpace = if (showNowBadge) 16f * density else 4f * density
        val bottomTicksSpace = 13f * density
        val barTop = topBadgeSpace
        val barBottom = (heightPx - bottomTicksSpace).coerceAtLeast(barTop + 10f * density)
        val barLeft = sidePad
        val barRight = widthPx - sidePad
        val totalBarWidth = barRight - barLeft

        val cellGap = 1.6f * density
        val hourWidth = (totalBarWidth - cellGap * 23f) / 24f
        val cornerR = 3f * density

        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val clipPath = Path()
        val hourRect = RectF()
        val halfRect = RectF()

        for (h in 0 until 24) {
            val left = barLeft + h * (hourWidth + cellGap)
            val right = left + hourWidth
            hourRect.set(left, barTop, right, barBottom)

            clipPath.reset()
            clipPath.addRoundRect(hourRect, cornerR, cornerR, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)

            val midX = left + hourWidth / 2f

            val st1 = if (h * 2 < states48.size) states48[h * 2] else 0
            cellPaint.color = colorForState(st1)
            halfRect.set(left, barTop, midX, barBottom)
            canvas.drawRect(halfRect, cellPaint)

            val st2 = if (h * 2 + 1 < states48.size) states48[h * 2 + 1] else 0
            cellPaint.color = colorForState(st2)
            halfRect.set(midX, barTop, right, barBottom)
            canvas.drawRect(halfRect, cellPaint)

            canvas.restore()
        }

        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TICKS
            textSize = 8.5f * density
            typeface = Typeface.MONOSPACE
        }
        val tickLabels = listOf("00:00", "06:00", "12:00", "18:00", "24:00")
        val tickFractions = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val tickY = heightPx - 2.5f * density

        for (i in tickLabels.indices) {
            val label = tickLabels[i]
            val tw = tickPaint.measureText(label)
            val rawX = barLeft + totalBarWidth * tickFractions[i] - tw / 2f
            val clampedX = rawX.coerceIn(barLeft, barRight - tw)
            canvas.drawText(label, clampedX, tickY, tickPaint)
        }

        val curH = nowCal.get(Calendar.HOUR_OF_DAY)
        val curM = nowCal.get(Calendar.MINUTE)
        val fraction = ((curH + curM / 60f) / 24f).coerceIn(0f, 1f)
        val needleX = barLeft + totalBarWidth * fraction

        val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_NEEDLE
            strokeWidth = 1.8f * density
            style = Paint.Style.FILL_AND_STROKE
        }
        canvas.drawLine(needleX, barTop - 2f * density, needleX, barBottom + 2.5f * density, needlePaint)
        canvas.drawCircle(needleX, barBottom + 2.5f * density, 2.3f * density, needlePaint)

        if (showNowBadge) {
            val badgeText = String.format(Locale.US, "Зараз %02d:%02d", curH, curM)
            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFE0F2FE.toInt()
                textSize = 8.2f * density
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val textW = badgeTextPaint.measureText(badgeText)
            val padH = 5f * density
            val pillW = textW + padH * 2f
            val pillH = 12.5f * density
            val pillLeft = (needleX - pillW / 2f).coerceIn(barLeft, barRight - pillW)
            val pillTop = 1f * density
            val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)

            val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_PILL_BG
                style = Paint.Style.FILL
            }
            val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_PILL_BORDER
                style = Paint.Style.STROKE
                strokeWidth = 0.8f * density
            }
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillBgPaint)
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillStrokePaint)

            val baseline = pillTop + pillH * 0.76f
            canvas.drawText(badgeText, pillLeft + padH, baseline, badgeTextPaint)
        }

        return bmp
    }

    private fun colorForState(state: Int): Int = when (state) {
        1 -> COLOR_RED
        2 -> COLOR_AMBER
        -1 -> COLOR_NODATA
        else -> COLOR_GREEN
    }
}
