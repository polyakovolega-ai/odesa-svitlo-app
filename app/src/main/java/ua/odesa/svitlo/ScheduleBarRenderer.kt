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
        val safeW = widthDp.coerceIn(120f, 360f)
        val safeH = heightDp.coerceIn(44f, 64f)
        val scale = context.resources.displayMetrics.density.coerceIn(1.5f, 2.75f)
        val widthPx = (safeW * scale).toInt().coerceAtLeast(240)
        val heightPx = (safeH * scale).toInt().coerceAtLeast((44f * scale).toInt())

        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)

        val sidePad = 3.5f * scale
        val topBadgeSpace = if (showNowBadge) 15.0f * scale else 3.5f * scale
        val bottomTicksSpace = 16.0f * scale
        val barTop = topBadgeSpace
        val barBottom = (heightPx - bottomTicksSpace).coerceAtLeast(barTop + 11f * scale)
        val barLeft = sidePad
        val barRight = widthPx - sidePad
        val totalBarWidth = barRight - barLeft

        val cellGap = (if (safeW < 170f) 1.3f else 1.6f) * scale
        val hourWidth = (totalBarWidth - cellGap * 23f) / 24f
        val cornerR = (hourWidth * 0.35f).coerceIn(1.6f * scale, 3.0f * scale)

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

        val tickTextSizeDp = if (safeW < 165f) 7.4f else 8.0f
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TICKS
            textSize = tickTextSizeDp * scale
            typeface = Typeface.MONOSPACE
        }
        val tickLabels = listOf("00:00", "06:00", "12:00", "18:00", "24:00")
        val tickFractions = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val tickY = heightPx - 2.2f * scale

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

        val needleLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_NEEDLE
            strokeWidth = 1.6f * scale
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val needleDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_NEEDLE
            style = Paint.Style.FILL
        }
        val dotCenterY = barBottom + 2.8f * scale
        val dotRadius = 2.0f * scale
        canvas.drawLine(needleX, barTop - 2.0f * scale, needleX, dotCenterY, needleLinePaint)
        canvas.drawCircle(needleX, dotCenterY, dotRadius, needleDotPaint)

        if (showNowBadge) {
            val badgeText = String.format(Locale.US, "Зараз %02d:%02d", curH, curM)
            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFE0F2FE.toInt()
                textSize = (if (safeW < 165f) 7.6f else 8.0f) * scale
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val textW = badgeTextPaint.measureText(badgeText)
            val padH = 4.5f * scale
            val pillW = textW + padH * 2f
            val pillH = 11.5f * scale
            val pillLeft = (needleX - pillW / 2f).coerceIn(barLeft, barRight - pillW)
            val pillTop = 0.5f * scale
            val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)

            val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_PILL_BG
                style = Paint.Style.FILL
            }
            val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_PILL_BORDER
                style = Paint.Style.STROKE
                strokeWidth = 0.8f * scale
            }
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillBgPaint)
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillStrokePaint)

            val fm = badgeTextPaint.fontMetrics
            val baseline = pillRect.centerY() - (fm.ascent + fm.descent) / 2f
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
