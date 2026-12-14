package ua.odesa.svitlo

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.webkit.JavascriptInterface
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var btnSettings: ImageButton

    private var speedDialOverlay: FrameLayout? = null
    private var updateDotBadge: View? = null
    private var settingsOverlay: View? = null

    @Volatile
    private var scheduleServedFromCache = false

    private val colPageBg = "#0B1020"
    private val colCardBg = "#12192B"
    private val colCardBorder = "#243047"
    private val colPillBg = "#1B2438"
    private val colPillBorder = "#2E3B56"
    private val colAccent = "#F59E0B"
    private val colTextPrimary = "#F8FAFC"
    private val colTextMuted = "#94A3B8"
    private val colTextDark = "#0B1020"
    private val colTrackOff = "#334155"

    companion object {
        private const val OFFLINE_BASE_URL = "https://offline.odesa.svitlo/"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        NotificationHelper.ensureChannel(this)
        requestNotificationPermissionIfNeeded()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                    return handleScheduleJsonRequest(request)
                }
            })
        }

        swipeRefresh = findViewById(R.id.swipe_refresh)
        webView = findViewById(R.id.webview)
        btnSettings = findViewById(R.id.btn_native_settings)

        btnSettings.setOnClickListener {
            if (speedDialOverlay != null) {
                closeSpeedDial()
            } else {
                openSpeedDial()
            }
        }
        setupGearUpdateBadge()

        swipeRefresh.setOnRefreshListener {
            triggerManualRefresh(showToast = false)
        }

        webView.setBackgroundColor(Color.parseColor(colPageBg))
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        webView.addJavascriptInterface(WebAppBridge(), "AndroidBridge")
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return handleScheduleJsonRequest(request)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return if (url.startsWith("https://polyakovolega-ai.github.io/") || url.startsWith(OFFLINE_BASE_URL)) {
                    false
                } else {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    true
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                swipeRefresh.isRefreshing = false
                if (!url.startsWith(OFFLINE_BASE_URL)) {
                    applyWebUiConstructor()
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    swipeRefresh.isRefreshing = false
                    showOfflineFallbackPage("Немає підключення до інтернету")
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                    swipeRefresh.isRefreshing = false
                    showOfflineFallbackPage("Сервер тимчасово недоступний (код ${errorResponse.statusCode})")
                }
            }
        }

        webView.loadUrl(Prefs.SITE_URL)

        SyncWorker.schedulePeriodic(this)
        SyncWorker.enqueueNow(this)
        AppUpdater.checkForUpdates(this, silent = true) {
            refreshGearUpdateBadge()
        }
    }

    private fun setupGearUpdateBadge() {
        val contentRoot = findViewById<ViewGroup>(android.R.id.content)
        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#EF4444"))
                setStroke(dp(2), Color.parseColor(colPageBg))
            }
            isClickable = false
            isFocusable = false
            elevation = dp(10).toFloat()
            visibility = View.GONE
        }
        updateDotBadge = dot

        btnSettings.post {
            val loc = IntArray(2)
            btnSettings.getLocationInWindow(loc)
            val rootLoc = IntArray(2)
            contentRoot.getLocationInWindow(rootLoc)

            val btnLeft = loc[0] - rootLoc[0]
            val btnTop = loc[1] - rootLoc[1]
            val dotSize = dp(11)

            val lp = FrameLayout.LayoutParams(dotSize, dotSize).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = (btnLeft + btnSettings.width - dotSize + dp(1)).coerceAtLeast(0)
                topMargin = (btnTop - dp(1)).coerceAtLeast(0)
            }
            dot.layoutParams = lp
            if (dot.parent == null) {
                contentRoot.addView(dot)
            }
            refreshGearUpdateBadge()
        }
    }

    private fun refreshGearUpdateBadge() {
        val dot = updateDotBadge ?: return
        val (currentBuild, _) = AppUpdater.getCurrentVersion(this)
        val hasUpdate = Prefs.getLatestKnownBuild(this) > currentBuild
        dot.visibility = if (hasUpdate) View.VISIBLE else View.GONE
    }

    private fun triggerManualRefresh(showToast: Boolean) {
        scheduleServedFromCache = false
        swipeRefresh.isRefreshing = true
        webView.loadUrl(Prefs.SITE_URL)
        SyncWorker.enqueueNow(this)
        if (showToast) {
            Toast.makeText(this, "🔄 Оновлення графіка...", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSpeedDial() {
        if (speedDialOverlay != null || settingsOverlay != null) return

        val contentRoot = findViewById<ViewGroup>(android.R.id.content)
        val scale = Prefs.getFontScalePercent(this) / 100f
        val compact = Prefs.isCompactMode(this)

        val loc = IntArray(2)
        btnSettings.getLocationInWindow(loc)
        val rootLoc = IntArray(2)
        contentRoot.getLocationInWindow(rootLoc)

        val btnLeft = loc[0] - rootLoc[0]
        val btnTop = loc[1] - rootLoc[1]
        val btnW = btnSettings.width.coerceAtLeast(dp(48))
        val btnH = btnSettings.height.coerceAtLeast(dp(48))
        val rightMargin = (contentRoot.width - (btnLeft + btnW)).coerceAtLeast(dp(16))
        val bottomAboveGear = (contentRoot.height - btnTop + dp(12)).coerceAtLeast(dp(76))

        btnSettings.animate()
            .rotation(45f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        val backdrop = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#8A050811"))
            isClickable = true
            isFocusable = true
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { closeSpeedDial() }
        }

        // Прозора зона поверх шестірні, щоб повторне натискання на шестірню згортало меню
        val gearCloseTarget = View(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = FrameLayout.LayoutParams(btnW, btnH).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = btnLeft.coerceAtLeast(0)
                topMargin = btnTop.coerceAtLeast(0)
            }
            setOnClickListener { closeSpeedDial() }
        }
        backdrop.addView(gearCloseTarget)

        val menuColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                this.rightMargin = rightMargin
                this.bottomMargin = bottomAboveGear
            }
        }

        fun makeDialItem(
            label: String,
            accentBorder: Boolean = false,
            bottomGapDp: Int = 10,
            onClick: () -> Unit
        ): TextView {
            return TextView(this).apply {
                text = label
                textSize = 14f * scale
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(if (accentBorder) "#FBBF24" else colTextPrimary))
                background = roundedBg(
                    if (accentBorder) "#182034" else colCardBg,
                    if (accentBorder) colAccent else colPillBorder,
                    16
                )
                elevation = dp(8).toFloat()
                setPadding(dp(16), dp(12), dp(16), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (bottomGapDp > 0) bottomMargin = dp(bottomGapDp)
                }
                setOnClickListener { onClick() }
            }
        }

        val itemSettings = makeDialItem("⚙️  Налаштування", accentBorder = false, bottomGapDp = 10) {
            closeSpeedDial {
                openFullScreenSettings()
            }
        }

        val itemRefresh = makeDialItem("🔄  Оновити", accentBorder = false, bottomGapDp = 10) {
            closeSpeedDial {
                triggerManualRefresh(showToast = true)
            }
        }

        val compactLabel = if (compact) "⊞  Повний вигляд" else "⚡  Компактний вигляд"
        val itemCompact = makeDialItem(compactLabel, accentBorder = compact, bottomGapDp = 0) {
            val nextCompact = !Prefs.isCompactMode(this)
            Prefs.setCompactMode(this, nextCompact)
            closeSpeedDial {
                if (webView.url?.startsWith(OFFLINE_BASE_URL) != true) {
                    applyWebUiConstructor()
                }
                Toast.makeText(
                    this,
                    if (nextCompact) "⚡ Компактний вигляд" else "⊞ Повний вигляд",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        menuColumn.addView(itemSettings)
        menuColumn.addView(itemRefresh)
        menuColumn.addView(itemCompact)
        backdrop.addView(menuColumn)

        speedDialOverlay = backdrop
        contentRoot.addView(backdrop)

        backdrop.animate()
            .alpha(1f)
            .setDuration(180L)
            .start()

        val itemsFromBottom = listOf(itemCompact, itemRefresh, itemSettings)
        itemsFromBottom.forEachIndexed { idx, view ->
            view.alpha = 0f
            view.translationY = dp(14).toFloat()
            view.scaleX = 0.94f
            view.scaleY = 0.94f
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(idx * 35L)
                .setDuration(200L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
        }
    }

    private fun closeSpeedDial(onClosed: (() -> Unit)? = null) {
        val overlay = speedDialOverlay ?: run {
            onClosed?.invoke()
            return
        }
        speedDialOverlay = null

        btnSettings.animate()
            .rotation(0f)
            .setDuration(200L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        overlay.animate()
            .alpha(0f)
            .setDuration(160L)
            .withEndAction {
                (overlay.parent as? ViewGroup)?.removeView(overlay)
                onClosed?.invoke()
            }
            .start()
    }

    private fun handleScheduleJsonRequest(request: WebResourceRequest): WebResourceResponse? {
        val urlStr = request.url.toString()
        if (!urlStr.contains("schedule.json")) return null

        val headers = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Cache-Control" to "no-store"
        )

        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "OdesaSvitloApp/1.6")
            }
            val code = conn.responseCode
            if (code == 200) {
                val jsonText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                conn.disconnect()
                if (jsonText.trim().startsWith("{")) {
                    Prefs.setCachedRawJson(this, jsonText)
                    scheduleServedFromCache = false
                    return WebResourceResponse(
                        "application/json",
                        "UTF-8",
                        200,
                        "OK",
                        headers,
                        ByteArrayInputStream(jsonText.toByteArray(Charsets.UTF_8))
                    )
                }
            } else {
                conn.disconnect()
            }
            buildCachedScheduleResponse(headers)
        } catch (_: Exception) {
            buildCachedScheduleResponse(headers)
        }
    }

    private fun buildCachedScheduleResponse(headers: Map<String, String>): WebResourceResponse? {
        scheduleServedFromCache = true
        val cachedJson = Prefs.getCachedRawJson(this)
        if (cachedJson.isEmpty()) return null
        return WebResourceResponse(
            "application/json",
            "UTF-8",
            200,
            "OK",
            headers,
            ByteArrayInputStream(cachedJson.toByteArray(Charsets.UTF_8))
        )
    }

    private fun showOfflineFallbackPage(reason: String) {
        val queue = Prefs.getQueue(this)
        val lastSync = Prefs.getLastSync(this).ifEmpty { "невідомо" }
        val slots = ScheduleParser.slotsFromCachedString(Prefs.getCachedSlots(this))
        val scale = Prefs.getFontScalePercent(this) / 100f
        fun fpx(base: Float): String = String.format(Locale.US, "%.1fpx", base * scale)

        val scheduleHtml = if (slots != null) {
            val nowMin = ScheduleParser.nowMinutesOfDay()
            val intervals = ScheduleParser.slotsToOffIntervals(slots)
            val schedule = DaySchedule(queue, slots, intervals)
            val isLightOn = schedule.isLightNow(nowMin)
            val next = schedule.getNextTransition(nowMin)

            val statusBadge = if (isLightOn) "● СВІТЛО Є" else "● ВІДКЛЮЧЕННЯ"
            val statusColor = if (isLightOn) "#34D399" else "#F87171"
            val statusCardBg = if (isLightOn) "#0E2229" else "#231420"
            val statusCardBorder = if (isLightOn) "#1E464D" else "#4C1D29"
            val statusTitle = if (isLightOn) "Світло зараз є" else "Світла немає"

            val nextLine = if (next != null) {
                val targetMin = if (next.isDayTomorrow) next.minuteOfDay + 1440 else next.minuteOfDay
                val diff = (targetMin - nowMin).coerceAtLeast(0)
                val h = diff / 60
                val m = diff % 60
                val leftStr = if (h > 0) "${h} год ${m} хв" else "${m} хв"
                val timeStr = TimeInterval.formatMin(next.minuteOfDay)
                if (next.turningLightOn) {
                    "Орієнтовне увімкнення о <b>$timeStr</b> (через $leftStr)"
                } else {
                    "Орієнтовне відключення о <b>$timeStr</b> (через $leftStr)"
                }
            } else {
                "До кінця доби змін не заплановано"
            }

            val barsHtml = buildString {
                for (i in 0 until 48) {
                    val color = if (slots[i]) "#22C55E" else "#EF4444"
                    append("<div class='slot' style='background:$color'></div>")
                }
            }
            val nowPercent = ((nowMin / 1440.0) * 100.0).coerceIn(0.0, 100.0)

            val intervalsHtml = if (intervals.isEmpty()) {
                "<div class='interval-item'><span style='color:#34D399'>Сьогодні без відключень</span></div>"
            } else {
                intervals.joinToString("") { iv ->
                    val durMin = (iv.endMin - iv.startMin).coerceAtLeast(0)
                    val dh = durMin / 60
                    val dm = durMin % 60
                    val durText = if (dm > 0) "${dh}.5 год" else "${dh} год"
                    """
                    <div class='interval-item'>
                      <div>
                        <div class='iv-time'><span class='dot-red'></span> ${iv.format()}</div>
                        <div class='iv-sub'>Відключення</div>
                      </div>
                      <div class='iv-badge'>$durText</div>
                    </div>
                    """.trimIndent()
                }
            }

            """
            <div class='card' style='background:$statusCardBg;border-color:$statusCardBorder'>
              <div class='badge' style='color:$statusColor'>$statusBadge</div>
              <div class='status-title'>$statusTitle</div>
              <div class='status-sub'>Черга $queue • Збережений графік</div>
              <div class='next-box'>$nextLine</div>
            </div>

            <div class='card'>
              <div class='card-title'>Графік на добу (офлайн-копія)</div>
              <div class='timeline-wrap'>
                <div class='timeline'>$barsHtml</div>
                <div class='now-pin' style='left:${String.format(Locale.US, "%.2f", nowPercent)}%'></div>
              </div>
              <div class='hours-scale'>
                <span>00:00</span><span>06:00</span><span>12:00</span><span>18:00</span><span>24:00</span>
              </div>
            </div>

            <div class='card'>
              <div class='card-title'>Інтервали за графіком</div>
              $intervalsHtml
            </div>
            """.trimIndent()
        } else {
            """
            <div class='card' style='text-align:center;padding:28px 18px'>
              <div style='font-size:34px;margin-bottom:10px'>📡</div>
              <div class='status-title' style='font-size:${fpx(18f)}'>Збереженого графіка ще немає</div>
              <div class='status-sub' style='margin-top:8px;line-height:1.45'>
                Підключіться до мережі хоча б один раз, щоб додаток зберіг розклад для роботи без інтернету.
              </div>
            </div>
            """.trimIndent()
        }

        val html = """
            <!DOCTYPE html>
            <html lang="uk">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
              <style>
                * { box-sizing: border-box; margin: 0; padding: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }
                body { background: #0B1020; color: #F8FAFC; padding: 12px 12px 84px 12px; }
                .header {
                  background: #12192B; border: 1px solid #243047; border-radius: 16px;
                  padding: 12px 14px; margin-bottom: 12px;
                  display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px;
                }
                .h-left { display: flex; align-items: center; gap: 10px; }
                .bolt-circle {
                  width: 34px; height: 34px; border-radius: 50%; flex-shrink: 0;
                  background: #231E18; border: 1px solid #F59E0B;
                  display: flex; align-items: center; justify-content: center;
                  color: #FACC15; font-size: 16px;
                }
                .h-title { font-size: ${fpx(16f)}; font-weight: 800; color: #FBBF24; cursor: pointer; }
                .h-sub { font-size: ${fpx(11.5f)}; color: #94A3B8; margin-top: 2px; }
                .q-pill {
                  background: #F59E0B; color: #0B1020; font-weight: 800; font-size: ${fpx(13f)};
                  padding: 6px 12px; border-radius: 10px;
                }
                .card {
                  background: #12192B; border: 1px solid #243047; border-radius: 18px;
                  padding: 15px; margin-bottom: 12px;
                }
                .badge { font-size: ${fpx(11.5f)}; font-weight: 800; letter-spacing: 0.4px; margin-bottom: 6px; }
                .status-title { font-size: ${fpx(22f)}; font-weight: 800; }
                .status-sub { font-size: ${fpx(12.5f)}; color: #94A3B8; margin-top: 3px; }
                .next-box {
                  margin-top: 12px; padding: 10px 12px; border-radius: 12px;
                  background: rgba(11,16,32,0.55); font-size: ${fpx(13f)}; color: #E2E8F0; line-height: 1.4;
                }
                .card-title { font-size: ${fpx(14f)}; font-weight: 700; margin-bottom: 12px; color: #E2E8F0; }
                .timeline-wrap { position: relative; padding: 4px 0; }
                .timeline { display: flex; gap: 2px; height: 22px; }
                .slot { flex: 1; border-radius: 3px; }
                .now-pin {
                  position: absolute; top: 0; bottom: 0; width: 2.5px;
                  background: #FFFFFF; border-radius: 2px; box-shadow: 0 0 6px #FFFFFF;
                }
                .hours-scale {
                  display: flex; justify-content: space-between;
                  font-size: ${fpx(11f)}; color: #64748B; margin-top: 6px;
                }
                .interval-item {
                  background: #172036; border: 1px solid #26334D; border-radius: 12px;
                  padding: 11px 13px; margin-top: 8px;
                  display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px;
                }
                .iv-time { font-size: ${fpx(15f)}; font-weight: 700; display: flex; align-items: center; gap: 8px; }
                .dot-red { width: 8px; height: 8px; border-radius: 50%; background: #EF4444; display: inline-block; flex-shrink: 0; }
                .iv-sub { font-size: ${fpx(11.5f)}; color: #94A3B8; margin-top: 2px; padding-left: 16px; }
                .iv-badge {
                  background: #2C1822; color: #FCA5A5; border: 1px solid #5B2333;
                  font-size: ${fpx(12f)}; font-weight: 700; padding: 4px 10px; border-radius: 999px;
                }
                .modal-backdrop {
                  display: none; position: fixed; inset: 0; z-index: 99999;
                  background: rgba(5, 8, 17, 0.8); align-items: center; justify-content: center; padding: 16px;
                }
                .modal-card {
                  background: #12192B; border: 1px solid #2E3B56; border-radius: 20px;
                  padding: 20px; max-width: 360px; width: 100%;
                }
                .m-title { font-size: ${fpx(17f)}; font-weight: 800; color: #FBBF24; margin-bottom: 10px; }
                .m-text { font-size: ${fpx(13.5f)}; color: #CBD5E1; line-height: 1.45; margin-bottom: 12px; }
                .m-status {
                  background: #0F1F2E; border: 1px solid #1E3A4C; border-radius: 12px;
                  padding: 10px 12px; font-size: ${fpx(12.5f)}; color: #34D399; margin-bottom: 14px;
                }
                .m-actions { display: flex; gap: 8px; }
                .m-btn {
                  flex: 1; border: none; border-radius: 12px; padding: 11px;
                  font-size: ${fpx(13.5f)}; font-weight: 700; cursor: pointer;
                }
              </style>
            </head>
            <body>
              <div class="header">
                <div class="h-left" onclick="document.getElementById('offline-modal').style.display='flex'">
                  <div class="bolt-circle">⚡</div>
                  <div>
                    <div class="h-title">Офлайн <span style="font-size:13px;opacity:0.85;">ⓘ</span></div>
                    <div class="h-sub">Натисніть для пояснення</div>
                  </div>
                </div>
                <div class="q-pill">Черга $queue</div>
              </div>

              $scheduleHtml

              <div id="offline-modal" class="modal-backdrop" onclick="if(event.target===this) this.style.display='none'">
                <div class="modal-card">
                  <div class="m-title">📡 Автономний режим (Офлайн)</div>
                  <div class="m-text">
                    $reason.<br><br>
                    Зараз додаток показує останній збережений у пам'яті графік для черги <b>$queue</b>, щоб ви бачили інтервали та таймер навіть без мережі.
                  </div>
                  <div class="m-status">✓ Останнє оновлення: $lastSync</div>
                  <div class="m-actions">
                    <button class="m-btn" style="background:#1B2438;color:#F8FAFC;border:1px solid #2E3B56"
                      onclick="if(window.AndroidBridge) AndroidBridge.retryLoad()">Оновити</button>
                    <button class="m-btn" style="background:#F59E0B;color:#0B1020"
                      onclick="document.getElementById('offline-modal').style.display='none'">Зрозуміло</button>
                  </div>
                </div>
              </div>
            </body>
            </html>
        """.trimIndent()

        webView.loadDataWithBaseURL(OFFLINE_BASE_URL, html, "text/html", "UTF-8", null)
    }

    private fun applyWebUiConstructor() {
        val compact = Prefs.isCompactMode(this)
        val showWeather = !compact && Prefs.isShowWeather(this)
        val showNotices = !compact && Prefs.isShowNotices(this)
        val showHistory = !compact && Prefs.isShowHistory(this)
        val showFavorites = !compact && Prefs.isShowFavorites(this)
        val showLiveVoting = !compact && Prefs.isShowLiveVoting(this)
        val fontScalePct = Prefs.getFontScalePercent(this)

        val isCacheFallback = scheduleServedFromCache
        val safeLastSync = Prefs.getLastSync(this).ifEmpty { "раніше" }.replace("'", "\\'")
        val safeQueue = Prefs.getQueue(this).replace("'", "\\'")

        val js = """
            (function() {
              var style = document.getElementById('app-hide-css');
              if (!style) {
                style = document.createElement('style');
                style.id = 'app-hide-css';
                style.textContent = '.app-hide-block { display: none !important; }';
                (document.head || document.documentElement).appendChild(style);
              }

              var oldBanner = document.getElementById('app-net-banner');
              if (oldBanner) oldBanner.remove();

              function ensureOfflineModal() {
                if (document.getElementById('app-offline-modal')) return;
                var modal = document.createElement('div');
                modal.id = 'app-offline-modal';
                modal.style.cssText = 'display:none;position:fixed;inset:0;z-index:99999;background:rgba(5,8,17,0.8);align-items:center;justify-content:center;padding:16px;';
                modal.innerHTML =
                  '<div style="background:#12192B;border:1px solid #2E3B56;border-radius:20px;padding:20px;max-width:360px;width:100%;font-family:-apple-system,BlinkMacSystemFont,Roboto,sans-serif;box-shadow:0 20px 40px rgba(0,0,0,0.6);">' +
                    '<div style="font-size:17px;font-weight:800;color:#FBBF24;margin-bottom:10px;">📡 Автономний режим (Офлайн)</div>' +
                    '<div style="font-size:13.5px;color:#CBD5E1;line-height:1.45;margin-bottom:12px;">' +
                      'На даний момент зв\'язок із сервером відсутній або вимкнено інтернет.<br><br>' +
                      'Додаток показує останній збережений у пам\'яті графік для черги <b style="color:#F8FAFC;">$safeQueue</b>, щоб ви бачили інтервали та таймер навіть без мережі.' +
                    '</div>' +
                    '<div style="background:#0F1F2E;border:1px solid #1E3A4C;border-radius:12px;padding:10px 12px;font-size:12.5px;color:#34D399;margin-bottom:14px;">' +
                      '✓ Останнє оновлення: $safeLastSync' +
                    '</div>' +
                    '<div style="display:flex;gap:8px;">' +
                      '<button id="app-offline-retry" style="flex:1;background:#1B2438;color:#F8FAFC;border:1px solid #2E3B56;border-radius:12px;padding:11px;font-size:13.5px;font-weight:700;cursor:pointer;">Оновити</button>' +
                      '<button id="app-offline-close" style="flex:1;background:#F59E0B;color:#0B1020;border:none;border-radius:12px;padding:11px;font-size:13.5px;font-weight:700;cursor:pointer;">Зрозуміло</button>' +
                    '</div>' +
                  '</div>';
                document.body.appendChild(modal);

                modal.addEventListener('click', function(e) {
                  if (e.target === modal) modal.style.display = 'none';
                });
                document.getElementById('app-offline-close').addEventListener('click', function() {
                  modal.style.display = 'none';
                });
                document.getElementById('app-offline-retry').addEventListener('click', function() {
                  modal.style.display = 'none';
                  if (window.AndroidBridge) window.AndroidBridge.retryLoad();
                });
              }

              function findHeaderTitle() {
                var all = document.querySelectorAll('h1, h2, h3, div, span, p');
                for (var i = 0; i < all.length; i++) {
                  var el = all[i];
                  if (el.dataset && el.dataset.appOfflineTitle === '1') return el;
                  if (el.children.length === 0) {
                    var t = (el.textContent || '').trim();
                    if (t === 'Світло Одеса') return el;
                  }
                }
                return null;
              }

              function findSiteOfflinePill() {
                var all = document.querySelectorAll('div, span, p');
                for (var i = 0; i < all.length; i++) {
                  var el = all[i];
                  if (el.children.length === 0) {
                    var t = (el.textContent || '').trim();
                    if (t.indexOf('ОФЛАЙН') !== -1 && t.indexOf('КЕШ') !== -1) return el;
                  }
                }
                return null;
              }

              function updateOfflineHeader() {
                ensureOfflineModal();
                var isOffline = (!navigator.onLine) || $isCacheFallback;
                var titleEl = findHeaderTitle();
                var sitePill = findSiteOfflinePill();

                if (titleEl) {
                  if (!titleEl.dataset.origText) {
                    titleEl.dataset.origText = (titleEl.textContent || '').trim();
                    titleEl.dataset.appOfflineTitle = '1';
                    titleEl.addEventListener('click', function(e) {
                      if (titleEl.dataset.isOfflineNow === '1') {
                        e.preventDefault();
                        e.stopPropagation();
                        var m = document.getElementById('app-offline-modal');
                        if (m) m.style.display = 'flex';
                      }
                    });
                  }

                  if (isOffline) {
                    titleEl.dataset.isOfflineNow = '1';
                    titleEl.innerHTML = 'Офлайн <span style="font-size:13px;opacity:0.85;">ⓘ</span>';
                    titleEl.style.color = '#FBBF24';
                    titleEl.style.cursor = 'pointer';
                    if (sitePill) sitePill.style.display = 'none';
                  } else {
                    titleEl.dataset.isOfflineNow = '0';
                    titleEl.textContent = titleEl.dataset.origText || 'Світло Одеса';
                    titleEl.style.color = '';
                    titleEl.style.cursor = '';
                    if (sitePill) sitePill.style.display = '';
                  }
                }
              }

              if (!window._appOfflineBound) {
                window._appOfflineBound = true;
                window.addEventListener('offline', updateOfflineHeader);
                window.addEventListener('online', updateOfflineHeader);
              }

              var protectedMarkers = [
                'Світло Одеса',
                'Графік на добу',
                'Інтервали за графіком',
                'До зміни статусу',
                'Орієнтовне',
                'Чорне море',
                'Міські сповіщення',
                'Історія змін за день',
                'Перевірити як прийде',
                'В обране'
              ];

              function hasProtectedMarker(el, skipMarker) {
                var txt = el.textContent || '';
                for (var i = 0; i < protectedMarkers.length; i++) {
                  if (protectedMarkers[i] !== skipMarker && txt.indexOf(protectedMarkers[i]) !== -1) {
                    return true;
                  }
                }
                return false;
              }

              function findDeepest(marker) {
                var all = document.querySelectorAll('div, section, article, button, p, span, h1, h2, h3, h4, label, a');
                var best = null;
                for (var i = 0; i < all.length; i++) {
                  var el = all[i];
                  var txt = el.textContent || '';
                  if (txt.indexOf(marker) !== -1) {
                    if (!best || txt.length <= (best.textContent || '').length) {
                      best = el;
                    }
                  }
                }
                return best;
              }

              function setCardVisible(marker, visible) {
                var cur = findDeepest(marker);
                if (!cur) return;
                while (cur && cur.parentElement && cur.tagName !== 'BODY' && cur.tagName !== 'HTML') {
                  if (hasProtectedMarker(cur.parentElement, marker)) {
                    if (!hasProtectedMarker(cur, marker)) {
                      if (visible) {
                        cur.classList.remove('app-hide-block');
                      } else {
                        cur.classList.add('app-hide-block');
                      }
                    }
                    return;
                  }
                  cur = cur.parentElement;
                }
              }

              function setLiveVotingVisible(visible) {
                var all = document.querySelectorAll('div, section, article, button, p, span, h1, h2, h3, h4, label');
                var best = null;
                for (var i = 0; i < all.length; i++) {
                  var el = all[i];
                  var txt = (el.textContent || '').trim();
                  if (!txt || txt.length > 350) continue;
                  var isLiveMatch =
                    /голосуван/i.test(txt) ||
                    /\blive\b/i.test(txt) ||
                    txt.indexOf('Чи є світло') !== -1 ||
                    txt.indexOf('Підтвердити наявність') !== -1;
                  if (isLiveMatch && !hasProtectedMarker(el, '')) {
                    if (!best || txt.length <= (best.textContent || '').trim().length) {
                      best = el;
                    }
                  }
                }
                if (!best) return;
                var cur = best;
                while (cur && cur.parentElement && cur.tagName !== 'BODY' && cur.tagName !== 'HTML') {
                  if (hasProtectedMarker(cur.parentElement, '')) {
                    if (!hasProtectedMarker(cur, '')) {
                      if (visible) {
                        cur.classList.remove('app-hide-block');
                      } else {
                        cur.classList.add('app-hide-block');
                      }
                    }
                    return;
                  }
                  cur = cur.parentElement;
                }
              }

              function applyAdaptiveFontScale(pct) {
                var scaleStyle = document.getElementById('app-font-scale-css');
                if (!scaleStyle) {
                  scaleStyle = document.createElement('style');
                  scaleStyle.id = 'app-font-scale-css';
                  (document.head || document.documentElement).appendChild(scaleStyle);
                }

                var nodes = document.querySelectorAll('div, span, p, a, button, label, h1, h2, h3, h4, small, strong, b');
                if (pct === 100) {
                  scaleStyle.textContent = '';
                  for (var i = 0; i < nodes.length; i++) {
                    var el = nodes[i];
                    if (el.dataset && el.dataset.appOrigFs) {
                      el.style.fontSize = el.dataset.appOrigInlineFs || '';
                      delete el.dataset.appOrigFs;
                    }
                  }
                  return;
                }

                var mult = pct / 100.0;
                var heroMult = 1.0 + (mult - 1.0) * 0.45;
                scaleStyle.textContent =
                  'body, body * { box-sizing: border-box !important; }' +
                  'div, section, article, header, footer, button, a, label, span, p { max-width: 100% !important; }';

                for (var j = 0; j < nodes.length; j++) {
                  var node = nodes[j];
                  if (node.closest && node.closest('#app-offline-modal')) continue;

                  var hasDirectText = false;
                  for (var c = 0; c < node.childNodes.length; c++) {
                    if (node.childNodes[c].nodeType === 3 && node.childNodes[c].nodeValue.trim().length > 0) {
                      hasDirectText = true;
                      break;
                    }
                  }
                  if (!hasDirectText) continue;

                  if (!node.dataset.appOrigFs) {
                    var cs = window.getComputedStyle(node);
                    var parsed = parseFloat(cs.fontSize);
                    if (!parsed || isNaN(parsed)) continue;
                    node.dataset.appOrigFs = String(parsed);
                    node.dataset.appOrigInlineFs = node.style.fontSize || '';
                  }

                  var orig = parseFloat(node.dataset.appOrigFs);
                  var factor = (orig >= 32) ? heroMult : mult;
                  node.style.setProperty('font-size', (orig * factor).toFixed(1) + 'px', 'important');

                  var parent = node.parentElement;
                  if (parent && parent.children.length <= 6) {
                    var pcs = window.getComputedStyle(parent);
                    if (pcs.display === 'flex') {
                      parent.style.flexWrap = 'wrap';
                      parent.style.rowGap = '6px';
                    }
                  }
                }
              }

              function applyAll() {
                updateOfflineHeader();
                setCardVisible('Перевірити як прийде', false);
                setCardVisible('Чорне море', $showWeather);
                setCardVisible('Міські сповіщення', $showNotices);
                setCardVisible('Історія змін за день', $showHistory);
                setCardVisible('В обране', $showFavorites);
                setLiveVotingVisible($showLiveVoting);
                applyAdaptiveFontScale($fontScalePct);
              }

              applyAll();
              setTimeout(applyAll, 400);
              setTimeout(applyAll, 1200);
              setTimeout(applyAll, 2500);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (settingsOverlay != null) {
            closeFullScreenSettings()
            return
        }
        if (speedDialOverlay != null) {
            closeSpeedDial()
            return
        }
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun roundedBg(fillHex: String, strokeHex: String? = null, radiusDp: Int = 14): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun createStyledDialog(content: View): Dialog {
        return Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(content)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
    }

    private fun showStyledDialog(dialog: Dialog) {
        dialog.show()
        val maxH = (resources.displayMetrics.heightPixels * 0.88).toInt()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.93).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.window?.decorView?.post {
            if ((dialog.window?.decorView?.height ?: 0) > maxH) {
                dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.93).toInt(), maxH)
            }
        }
    }

    private fun createStyledSwitch(checked: Boolean): SwitchCompat {
        return SwitchCompat(this).apply {
            isChecked = checked
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.parseColor(colAccent), Color.parseColor(colTrackOff))
            )
        }
    }

    private fun makeDivider(): View {
        return View(this).apply {
            setBackgroundColor(Color.parseColor("#1E293B"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
            ).apply {
                topMargin = dp(16)
                bottomMargin = dp(16)
            }
        }
    }

    private fun makeSectionHeader(textStr: String, scale: Float): TextView {
        return TextView(this).apply {
            text = textStr.uppercase()
            setTextColor(Color.parseColor(colAccent))
            textSize = 11.5f * scale
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(10))
        }
    }

    private fun makeSwitchRow(
        titleText: String,
        subText: String,
        sw: SwitchCompat,
        scale: Float,
        topPadDp: Int = 0
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (topPadDp > 0) setPadding(0, dp(topPadDp), 0, 0)
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            }
        }
        val t = TextView(this).apply {
            text = titleText
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 14.5f * scale
            setTypeface(null, Typeface.BOLD)
        }
        val s = TextView(this).apply {
            text = subText
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12f * scale
        }
        col.addView(t)
        col.addView(s)
        row.addView(col)
        row.addView(sw)
        return row
    }

    private fun makePillSelector(
        values: IntArray,
        suffix: String,
        initial: Int,
        scale: Float,
        onSelected: (Int) -> Unit
    ): LinearLayout {
        var current = initial
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pills = mutableListOf<TextView>()

        fun refresh() {
            pills.forEachIndexed { i, tv ->
                val active = values[i] == current
                tv.background = roundedBg(
                    if (active) colAccent else colPillBg,
                    if (active) colAccent else colPillBorder,
                    12
                )
                tv.setTextColor(Color.parseColor(if (active) colTextDark else colTextPrimary))
            }
        }

        values.forEachIndexed { i, v ->
            val pill = TextView(this).apply {
                text = if (suffix.isEmpty()) "$v" else "$v$suffix"
                textSize = 13f * scale
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(10), dp(4), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = dp(8)
                }
                setOnClickListener {
                    current = v
                    refresh()
                    onSelected(v)
                }
            }
            pills.add(pill)
            row.addView(pill)
        }
        refresh()
        return row
    }

    private fun closeFullScreenSettings(onClosed: (() -> Unit)? = null) {
        val overlay = settingsOverlay ?: run {
            onClosed?.invoke()
            return
        }
        settingsOverlay = null
        overlay.animate()
            .alpha(0f)
            .translationY(dp(28).toFloat())
            .setDuration(200L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                (overlay.parent as? ViewGroup)?.removeView(overlay)
                onClosed?.invoke()
            }
            .start()
    }

    private fun openFullScreenSettings() {
        if (settingsOverlay != null) return

        val contentRoot = findViewById<ViewGroup>(android.R.id.content)
        val scale = Prefs.getFontScalePercent(this) / 100f

        var selectedQueue = Prefs.getQueue(this)
        var selectedRemind = Prefs.getRemindMinutes(this)
        var selectedSync = Prefs.getSyncIntervalMinutes(this)
        var selectedCompact = Prefs.isCompactMode(this)
        var selectedFontPct = Prefs.getFontScalePercent(this)
        var quietStart = Prefs.getQuietStartHour(this)
        var quietEnd = Prefs.getQuietEndHour(this)

        val rootOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(colPageBg))
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Закріплена верхня шапка
        val headerBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(colCardBg))
            setPadding(dp(20), dp(28), dp(20), dp(14))
        }
        headerBar.addView(TextView(this).apply {
            text = "Центр керування"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 20f * scale
            setTypeface(null, Typeface.BOLD)
        })
        headerBar.addView(TextView(this).apply {
            text = "Графік, сповіщення, вигляд екрана та віджет"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12.5f * scale
            setPadding(0, dp(3), 0, 0)
        })
        rootOverlay.addView(headerBar)

        rootOverlay.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#1E293B"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        })

        // Прокручуваний контент на всю висоту між шапкою та нижньою панеллю
        val bodyCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(24))
        }

        // 1. ІНТЕРФЕЙС ТА ШРИФТ
        bodyCol.addView(makeSectionHeader("Інтерфейс та шрифт", scale))

        bodyCol.addView(TextView(this).apply {
            text = "Режим головного екрана:"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12.5f * scale
            setPadding(0, 0, 0, dp(6))
        })

        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pillFull = TextView(this).apply {
            text = "⊞ Повний"
            textSize = 13.5f * scale
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        val pillCompact = TextView(this).apply {
            text = "⚡ Компактний"
            textSize = 13.5f * scale
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        fun refreshModePills() {
            pillFull.background = roundedBg(
                if (!selectedCompact) colAccent else colPillBg,
                if (!selectedCompact) colAccent else colPillBorder,
                12
            )
            pillFull.setTextColor(Color.parseColor(if (!selectedCompact) colTextDark else colTextPrimary))

            pillCompact.background = roundedBg(
                if (selectedCompact) colAccent else colPillBg,
                if (selectedCompact) colAccent else colPillBorder,
                12
            )
            pillCompact.setTextColor(Color.parseColor(if (selectedCompact) colTextDark else colTextPrimary))
        }
        pillFull.setOnClickListener {
            selectedCompact = false
            refreshModePills()
        }
        pillCompact.setOnClickListener {
            selectedCompact = true
            refreshModePills()
        }
        refreshModePills()
        modeRow.addView(pillFull)
        modeRow.addView(pillCompact)
        bodyCol.addView(modeRow)

        bodyCol.addView(TextView(this).apply {
            text = "Розмір шрифту в додатку:"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12.5f * scale
            setPadding(0, dp(12), 0, dp(6))
        })
        bodyCol.addView(makePillSelector(intArrayOf(100, 115, 130), "%", selectedFontPct, scale) {
            selectedFontPct = it
        })

        bodyCol.addView(makeDivider())

        // 2. ЧЕРГА ТА ГРАФІК
        bodyCol.addView(makeSectionHeader("Черга та оновлення", scale))

        val queueRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        queueRow.addView(TextView(this).apply {
            text = "Домашня черга:"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 14.5f * scale
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val queuePill = TextView(this).apply {
            text = "Черга $selectedQueue  ⌄"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 14f * scale
            setTypeface(null, Typeface.BOLD)
            background = roundedBg(colPillBg, colPillBorder, 12)
            setPadding(dp(16), dp(9), dp(16), dp(9))
        }
        queuePill.setOnClickListener {
            showQueuePickerDialog(selectedQueue) { picked ->
                selectedQueue = picked
                queuePill.text = "Черга $selectedQueue  ⌄"
            }
        }
        queueRow.addView(queuePill)
        bodyCol.addView(queueRow)

        bodyCol.addView(TextView(this).apply {
            text = "Попереджати за:"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12.5f * scale
            setPadding(0, dp(12), 0, dp(6))
        })
        bodyCol.addView(makePillSelector(intArrayOf(15, 30, 45, 60), " хв", selectedRemind, scale) {
            selectedRemind = it
        })

        bodyCol.addView(TextView(this).apply {
            text = "Фонова перевірка графіка:"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12.5f * scale
            setPadding(0, dp(12), 0, dp(6))
        })
        bodyCol.addView(makePillSelector(intArrayOf(15, 30, 60), " хв", selectedSync, scale) {
            selectedSync = it
        })

        bodyCol.addView(makeDivider())

        // 3. РОЗУМНІ СПОВІЩЕННЯ
        bodyCol.addView(makeSectionHeader("Сповіщення", scale))

        val swOff = createStyledSwitch(Prefs.isNotifyBeforeOff(this))
        bodyCol.addView(makeSwitchRow("Перед відключенням", "Нагадувати, коли скоро зникне світло", swOff, scale))

        val swOn = createStyledSwitch(Prefs.isNotifyBeforeOn(this))
        bodyCol.addView(makeSwitchRow("Перед подачею світла", "Нагадувати, коли світло скоро увімкнуть", swOn, scale, 10))

        val swChanges = createStyledSwitch(Prefs.isChangeAlertsEnabled(this))
        bodyCol.addView(makeSwitchRow("Зміна графіка", "Сповіщати при оновленні годин за день", swChanges, scale, 10))

        val swTomorrow = createStyledSwitch(Prefs.isNotifyTomorrowEnabled(this))
        bodyCol.addView(makeSwitchRow("Графік на завтра", "Одне сповіщення, коли з'явиться розклад", swTomorrow, scale, 10))

        val swEmergency = createStyledSwitch(Prefs.isNotifyEmergencyEnabled(this))
        bodyCol.addView(makeSwitchRow("Екстрені відключення", "Пріоритетний алерт при аваріях", swEmergency, scale, 10))

        val swQuiet = createStyledSwitch(Prefs.isQuietHoursEnabled(this))
        bodyCol.addView(makeSwitchRow("Тихі години", "Не турбувати вночі (окрім аварій)", swQuiet, scale, 10))

        val quietIntervalPill = TextView(this).apply {
            text = "Інтервал тиші: ${String.format("%02d:00 – %02d:00", quietStart, quietEnd)}  ✎"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 13f * scale
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        quietIntervalPill.setOnClickListener {
            showQuietHoursDialog(quietStart, quietEnd) { s, e ->
                quietStart = s
                quietEnd = e
                quietIntervalPill.text = "Інтервал тиші: ${String.format("%02d:00 – %02d:00", quietStart, quietEnd)}  ✎"
            }
        }
        bodyCol.addView(quietIntervalPill)

        bodyCol.addView(makeDivider())

        // 4. КОНСТРУКТОР БЛОКІВ ЕКРАНА
        bodyCol.addView(makeSectionHeader("Блоки на екрані (для повного режиму)", scale))

        val swWeather = createStyledSwitch(Prefs.isShowWeather(this))
        bodyCol.addView(makeSwitchRow("Погода та Чорне море", "Температура, вітер, море", swWeather, scale))

        val swNotices = createStyledSwitch(Prefs.isShowNotices(this))
        bodyCol.addView(makeSwitchRow("Міські сповіщення", "Новини про ремонти та аварії", swNotices, scale, 10))

        val swHistory = createStyledSwitch(Prefs.isShowHistory(this))
        bodyCol.addView(makeSwitchRow("Історія змін за день", "Хронологія оновлень графіка", swHistory, scale, 10))

        val swFavorites = createStyledSwitch(Prefs.isShowFavorites(this))
        bodyCol.addView(makeSwitchRow("Обране / Порівняти", "Верхня панель інших черг", swFavorites, scale, 10))

        val swLiveVoting = createStyledSwitch(Prefs.isShowLiveVoting(this))
        bodyCol.addView(makeSwitchRow("Live-голосування", "Блок опитування про наявність світла", swLiveVoting, scale, 10))

        // Якщо користувач у компактному режимі змінив тумблери блоків — автоматично вмикаємо повний режим
        val blockSwitches = listOf(swWeather, swNotices, swHistory, swFavorites, swLiveVoting)
        blockSwitches.forEach { sw ->
            sw.setOnCheckedChangeListener { _, _ ->
                if (selectedCompact) {
                    selectedCompact = false
                    refreshModePills()
                }
            }
        }

        bodyCol.addView(makeDivider())

        // 5. ВІДЖЕТ
        bodyCol.addView(makeSectionHeader("Віджет на робочий стіл", scale))

        val swWidgetTimeline = createStyledSwitch(Prefs.isWidgetShowTimeline(this))
        bodyCol.addView(makeSwitchRow("24-годинна шкала", "Кольорова лінія доби у віджеті", swWidgetTimeline, scale))

        val swWidgetTrans = createStyledSwitch(Prefs.isWidgetTransparent(this))
        bodyCol.addView(makeSwitchRow("Напівпрозорий фон", "Краще поєднується зі шпалерами", swWidgetTrans, scale, 10))

        val btnPinWidget = TextView(this).apply {
            text = "📌  Додати віджет на робочий стіл"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 13.5f * scale
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        bodyCol.addView(btnPinWidget)

        bodyCol.addView(makeDivider())

        // Статус + Інструменти
        val lastSync = Prefs.getLastSync(this).ifEmpty { "ще не було" }
        val intervals = Prefs.getCachedIntervals(this).ifEmpty { "—" }
        bodyCol.addView(TextView(this).apply {
            text = "✓ Оновлено о $lastSync\nСьогодні: $intervals"
            setTextColor(Color.parseColor("#34D399"))
            textSize = 12.5f * scale
            background = roundedBg("#0F1F2E", "#1E3A4C", 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        })

        val btnTools = TextView(this).apply {
            text = "Звук сповіщень, тест та дозволи"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 13.5f * scale
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        bodyCol.addView(btnTools)

        bodyCol.addView(makeDivider())

        // 6. ПРО ДОДАТОК
        bodyCol.addView(makeSectionHeader("Про додаток", scale))

        val (currentBuild, currentVerName) = AppUpdater.getCurrentVersion(this)
        val knownLatestBuild = Prefs.getLatestKnownBuild(this)
        val knownLatestTag = Prefs.getLatestKnownTag(this)
        val hasKnownUpdate = knownLatestBuild > currentBuild && knownLatestTag.isNotEmpty()

        val aboutBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colCardBg, colCardBorder, 16)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        val versionHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val versionCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
        }
        versionCol.addView(TextView(this).apply {
            text = "Світло Одеса"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 15f * scale
            setTypeface(null, Typeface.BOLD)
        })
        versionCol.addView(TextView(this).apply {
            text = "Версія v$currentVerName (збірка #$currentBuild)"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12f * scale
            setPadding(0, dp(2), 0, 0)
        })

        val btnCheckUpdate = TextView(this).apply {
            text = if (hasKnownUpdate) "Оновити до $knownLatestTag" else "Перевірити оновлення"
            setTextColor(Color.parseColor(if (hasKnownUpdate) colTextDark else colTextPrimary))
            textSize = 12.5f * scale
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(
                if (hasKnownUpdate) colAccent else colPillBg,
                if (hasKnownUpdate) colAccent else colPillBorder,
                11
            )
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }

        versionHeaderRow.addView(versionCol)
        versionHeaderRow.addView(btnCheckUpdate)
        aboutBox.addView(versionHeaderRow)

        val btnChangelogHistory = TextView(this).apply {
            text = "📋  Історія версій та змін"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 13f * scale
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        aboutBox.addView(btnChangelogHistory)

        bodyCol.addView(aboutBox)

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            addView(bodyCol)
        }
        rootOverlay.addView(scroll)

        rootOverlay.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#1E293B"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        })

        // Закріплена нижня панель кнопок
        val footerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor(colCardBg))
            setPadding(dp(20), dp(12), dp(20), dp(18))
        }

        val btnCancel = TextView(this).apply {
            text = "Закрити"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 14f * scale
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 14)
            setPadding(dp(12), dp(13), dp(12), dp(13))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
        }

        val btnSave = TextView(this).apply {
            text = "Зберегти"
            setTextColor(Color.parseColor(colTextDark))
            textSize = 14f * scale
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colAccent, colAccent, 14)
            setPadding(dp(12), dp(13), dp(12), dp(13))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f)
        }

        footerBar.addView(btnCancel)
        footerBar.addView(btnSave)
        rootOverlay.addView(footerBar)

        ViewCompat.setOnApplyWindowInsetsListener(rootOverlay) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            headerBar.setPadding(dp(20), bars.top + dp(14), dp(20), dp(14))
            footerBar.setPadding(dp(20), dp(12), dp(20), bars.bottom + dp(14))
            insets
        }

        btnPinWidget.setOnClickListener {
            closeFullScreenSettings {
                SvitloWidgetProvider.requestPinWidget(this)
            }
        }
        btnTools.setOnClickListener { showSystemPermissionsMenu() }
        btnCheckUpdate.setOnClickListener {
            btnCheckUpdate.text = "Перевірка..."
            AppUpdater.checkForUpdates(this, silent = false) { newTag ->
                refreshGearUpdateBadge()
                if (newTag != null) {
                    btnCheckUpdate.text = "Оновити до $newTag"
                    btnCheckUpdate.setTextColor(Color.parseColor(colTextDark))
                    btnCheckUpdate.background = roundedBg(colAccent, colAccent, 11)
                } else {
                    btnCheckUpdate.text = "Перевірити оновлення"
                    btnCheckUpdate.setTextColor(Color.parseColor(colTextPrimary))
                    btnCheckUpdate.background = roundedBg(colPillBg, colPillBorder, 11)
                }
            }
        }
        btnChangelogHistory.setOnClickListener {
            AppUpdater.showChangelogHistoryDialog(this)
        }
        btnCancel.setOnClickListener { closeFullScreenSettings() }
        btnSave.setOnClickListener {
            Prefs.setCompactMode(this, selectedCompact)
            Prefs.setFontScalePercent(this, selectedFontPct)
            Prefs.setQueue(this, selectedQueue)
            Prefs.setRemindMinutes(this, selectedRemind)
            Prefs.setSyncIntervalMinutes(this, selectedSync)

            Prefs.setNotifyBeforeOff(this, swOff.isChecked)
            Prefs.setNotifyBeforeOn(this, swOn.isChecked)
            Prefs.setChangeAlertsEnabled(this, swChanges.isChecked)
            Prefs.setNotifyTomorrowEnabled(this, swTomorrow.isChecked)
            Prefs.setNotifyEmergencyEnabled(this, swEmergency.isChecked)

            Prefs.setQuietHoursEnabled(this, swQuiet.isChecked)
            Prefs.setQuietStartHour(this, quietStart)
            Prefs.setQuietEndHour(this, quietEnd)

            Prefs.setShowWeather(this, swWeather.isChecked)
            Prefs.setShowNotices(this, swNotices.isChecked)
            Prefs.setShowHistory(this, swHistory.isChecked)
            Prefs.setShowFavorites(this, swFavorites.isChecked)
            Prefs.setShowLiveVoting(this, swLiveVoting.isChecked)

            Prefs.setWidgetShowTimeline(this, swWidgetTimeline.isChecked)
            Prefs.setWidgetTransparent(this, swWidgetTrans.isChecked)

            if (webView.url?.startsWith(OFFLINE_BASE_URL) == true) {
                showOfflineFallbackPage("Немає підключення до інтернету")
            } else {
                applyWebUiConstructor()
            }
            SyncWorker.schedulePeriodic(this)
            SyncWorker.enqueueNow(this)
            SvitloWidgetProvider.updateAllWidgets(this)

            Toast.makeText(this, "Збережено • Черга $selectedQueue", Toast.LENGTH_SHORT).show()
            closeFullScreenSettings()
        }

        // Плавна анімація появи без дьоргання
        rootOverlay.alpha = 0f
        rootOverlay.translationY = dp(32).toFloat()
        settingsOverlay = rootOverlay
        contentRoot.addView(rootOverlay)
        ViewCompat.requestApplyInsets(rootOverlay)

        rootOverlay.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(250L)
            .setInterpolator(DecelerateInterpolator(1.8f))
            .start()
    }

    private fun showQuietHoursDialog(curStart: Int, curEnd: Int, onSaved: (Int, Int) -> Unit) {
        val scale = Prefs.getFontScalePercent(this) / 100f
        var s = curStart
        var e = curEnd

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colCardBg, colCardBorder, 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        card.addView(TextView(this).apply {
            text = "Тихі години"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 18f * scale
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(14))
        })

        fun makeStepper(label: String, initial: Int, onChange: (Int) -> Unit): LinearLayout {
            var v = initial
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val valView = TextView(this).apply {
                text = String.format("%02d:00", v)
                setTextColor(Color.parseColor(colTextPrimary))
                textSize = 16f * scale
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
            }
            fun stepBtn(txt: String, delta: Int) = TextView(this).apply {
                text = txt
                setTextColor(Color.parseColor(colTextPrimary))
                textSize = 18f * scale
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = roundedBg(colPillBg, colPillBorder, 10)
                setPadding(dp(16), dp(6), dp(16), dp(6))
                setOnClickListener {
                    v = (v + delta + 24) % 24
                    valView.text = String.format("%02d:00", v)
                    onChange(v)
                }
            }
            row.addView(TextView(this).apply {
                text = label
                setTextColor(Color.parseColor(colTextMuted))
                textSize = 14.5f * scale
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(stepBtn("−", -1))
            row.addView(valView)
            row.addView(stepBtn("+", 1))
            return row
        }

        card.addView(makeStepper("Початок тиші:", s) { s = it })
        card.addView(makeStepper("Кінець тиші:", e) { e = it })

        val dialog = createStyledDialog(card)
        val okBtn = TextView(this).apply {
            text = "Готово"
            setTextColor(Color.parseColor(colTextDark))
            textSize = 14f * scale
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colAccent, colAccent, 14)
            setPadding(dp(12), dp(11), dp(12), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
            setOnClickListener {
                onSaved(s, e)
                dialog.dismiss()
            }
        }
        card.addView(okBtn)
        showStyledDialog(dialog)
    }

    private fun showQueuePickerDialog(current: String, onPicked: (String) -> Unit) {
        val scale = Prefs.getFontScalePercent(this) / 100f
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colCardBg, colCardBorder, 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        card.addView(TextView(this).apply {
            text = "Оберіть чергу"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 18f * scale
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(14))
        })

        val dialog = createStyledDialog(card)

        for (r in 0 until 4) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (r > 0) topMargin = dp(8) }
            }
            for (c in 0 until 3) {
                val q = Prefs.ALL_QUEUES[r * 3 + c]
                val active = q == current
                val chip = TextView(this).apply {
                    text = q
                    textSize = 15f * scale
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor(if (active) colTextDark else colTextPrimary))
                    background = roundedBg(
                        if (active) colAccent else colPillBg,
                        if (active) colAccent else colPillBorder,
                        12
                    )
                    setPadding(0, dp(12), 0, dp(12))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (c > 0) marginStart = dp(8)
                    }
                    setOnClickListener {
                        onPicked(q)
                        dialog.dismiss()
                    }
                }
                row.addView(chip)
            }
            card.addView(row)
        }

        showStyledDialog(dialog)
    }

    private fun showSystemPermissionsMenu() {
        val scale = Prefs.getFontScalePercent(this) / 100f
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colCardBg, colCardBorder, 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        card.addView(TextView(this).apply {
            text = "Звук, тест та дозволи"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 18f * scale
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(14))
        })

        val dialog = createStyledDialog(card)

        fun addActionButton(label: String, onClick: () -> Unit) {
            card.addView(TextView(this).apply {
                text = label
                setTextColor(Color.parseColor(colTextPrimary))
                textSize = 14f * scale
                setTypeface(null, Typeface.BOLD)
                background = roundedBg(colPillBg, colPillBorder, 14)
                setPadding(dp(16), dp(13), dp(16), dp(13))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
            })
        }

        addActionButton("🔔  Надіслати тестове сповіщення") {
            NotificationHelper.show(
                this, 9999,
                "⚡ Світло Одеса • Черга ${Prefs.getQueue(this)}",
                "Тестове локальне сповіщення (за ${Prefs.getRemindMinutes(this)} хв)."
            )
        }

        addActionButton("🎵  Вибрати звук сповіщення") {
            NotificationHelper.openSoundSettings(this)
        }

        addActionButton("⏰  Дозволити точні будильники") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
                if (!am.canScheduleExactAlarms()) {
                    startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
                } else {
                    Toast.makeText(this, "Точні будильники вже дозволені ✓", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(this, "На цій версії Android дозвіл не потрібен ✓", Toast.LENGTH_SHORT).show()
            }
        }

        addActionButton("🔋  Вимкнути оптимізацію батареї") {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } else {
                Toast.makeText(this, "Оптимізація батареї вже вимкнена ✓", Toast.LENGTH_SHORT).show()
            }
        }

        card.addView(TextView(this).apply {
            text = "Закрити"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 14f * scale
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
            setOnClickListener { dialog.dismiss() }
        })

        showStyledDialog(dialog)
    }

    inner class WebAppBridge {
        @JavascriptInterface
        fun isNativeApp(): Boolean = true

        @JavascriptInterface
        fun retryLoad() {
            runOnUiThread {
                scheduleServedFromCache = false
                webView.loadUrl(Prefs.SITE_URL)
                SyncWorker.enqueueNow(this@MainActivity)
            }
        }

        @JavascriptInterface
        fun syncSettings(queue: String, remindMinutes: Int, enabled: Boolean) {
            runOnUiThread {
                if (queue in Prefs.ALL_QUEUES) Prefs.setQueue(this@MainActivity, queue)
                if (remindMinutes in listOf(10, 15, 20, 30, 45, 60)) Prefs.setRemindMinutes(this@MainActivity, remindMinutes)
                Prefs.setAlarmsEnabled(this@MainActivity, enabled)
                SyncWorker.enqueueNow(this@MainActivity)
            }
        }

        @JavascriptInterface
        fun testNotification() {
            NotificationHelper.show(
                this@MainActivity, 9998,
                "⚡ Світло Одеса • Черга ${Prefs.getQueue(this@MainActivity)}",
                "Тест з інтерфейсу сайту через нативний додаток ✓"
            )
        }
    }
}
