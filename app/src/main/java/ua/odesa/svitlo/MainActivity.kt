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
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout

    @Volatile
    private var scheduleServedFromCache = false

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
        val btnSettings: ImageButton = findViewById(R.id.btn_native_settings)

        btnSettings.setOnClickListener { showNativeSettingsDialog() }

        swipeRefresh.setOnRefreshListener {
            scheduleServedFromCache = false
            webView.loadUrl(Prefs.SITE_URL)
            SyncWorker.enqueueNow(this)
        }

        webView.setBackgroundColor(Color.parseColor("#0B1020"))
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
        AppUpdater.checkForUpdates(this, silent = true)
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
                setRequestProperty("User-Agent", "OdesaSvitloApp/1.4")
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
                <div class='now-pin' style='left:${String.format(java.util.Locale.US, "%.2f", nowPercent)}%'></div>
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
              <div class='status-title' style='font-size:18px'>Збереженого графіка ще немає</div>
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
                body { background: #0B1020; color: #F8FAFC; padding: 12px 12px 76px 12px; }
                .header {
                  background: #12192B; border: 1px solid #243047; border-radius: 16px;
                  padding: 12px 14px; margin-bottom: 12px;
                  display: flex; align-items: center; justify-content: space-between;
                }
                .h-left { display: flex; align-items: center; gap: 10px; }
                .bolt-circle {
                  width: 34px; height: 34px; border-radius: 50%;
                  background: #231E18; border: 1px solid #F59E0B;
                  display: flex; align-items: center; justify-content: center;
                  color: #FACC15; font-size: 16px;
                }
                .h-title { font-size: 16px; font-weight: 800; color: #FBBF24; cursor: pointer; }
                .h-sub { font-size: 11.5px; color: #94A3B8; margin-top: 2px; }
                .q-pill {
                  background: #F59E0B; color: #0B1020; font-weight: 800; font-size: 13px;
                  padding: 6px 12px; border-radius: 10px;
                }
                .card {
                  background: #12192B; border: 1px solid #243047; border-radius: 18px;
                  padding: 15px; margin-bottom: 12px;
                }
                .badge { font-size: 11.5px; font-weight: 800; letter-spacing: 0.4px; margin-bottom: 6px; }
                .status-title { font-size: 22px; font-weight: 800; }
                .status-sub { font-size: 12.5px; color: #94A3B8; margin-top: 3px; }
                .next-box {
                  margin-top: 12px; padding: 10px 12px; border-radius: 12px;
                  background: rgba(11,16,32,0.55); font-size: 13px; color: #E2E8F0;
                }
                .card-title { font-size: 14px; font-weight: 700; margin-bottom: 12px; color: #E2E8F0; }
                .timeline-wrap { position: relative; padding: 4px 0; }
                .timeline { display: flex; gap: 2px; height: 22px; }
                .slot { flex: 1; border-radius: 3px; }
                .now-pin {
                  position: absolute; top: 0; bottom: 0; width: 2.5px;
                  background: #FFFFFF; border-radius: 2px; box-shadow: 0 0 6px #FFFFFF;
                }
                .hours-scale {
                  display: flex; justify-content: space-between;
                  font-size: 11px; color: #64748B; margin-top: 6px;
                }
                .interval-item {
                  background: #172036; border: 1px solid #26334D; border-radius: 12px;
                  padding: 11px 13px; margin-top: 8px;
                  display: flex; align-items: center; justify-content: space-between;
                }
                .iv-time { font-size: 15px; font-weight: 700; display: flex; align-items: center; gap: 8px; }
                .dot-red { width: 8px; height: 8px; border-radius: 50%; background: #EF4444; display: inline-block; }
                .iv-sub { font-size: 11.5px; color: #94A3B8; margin-top: 2px; padding-left: 16px; }
                .iv-badge {
                  background: #2C1822; color: #FCA5A5; border: 1px solid #5B2333;
                  font-size: 12px; font-weight: 700; padding: 4px 10px; border-radius: 999px;
                }
                .modal-backdrop {
                  display: none; position: fixed; inset: 0; z-index: 99999;
                  background: rgba(5, 8, 17, 0.8); align-items: center; justify-content: center; padding: 16px;
                }
                .modal-card {
                  background: #12192B; border: 1px solid #2E3B56; border-radius: 20px;
                  padding: 20px; max-width: 360px; width: 100%;
                }
                .m-title { font-size: 17px; font-weight: 800; color: #FBBF24; margin-bottom: 10px; }
                .m-text { font-size: 13.5px; color: #CBD5E1; line-height: 1.45; margin-bottom: 12px; }
                .m-status {
                  background: #0F1F2E; border: 1px solid #1E3A4C; border-radius: 12px;
                  padding: 10px 12px; font-size: 12.5px; color: #34D399; margin-bottom: 14px;
                }
                .m-actions { display: flex; gap: 8px; }
                .m-btn {
                  flex: 1; border: none; border-radius: 12px; padding: 11px;
                  font-size: 13.5px; font-weight: 700; cursor: pointer;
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
        val showWeather = Prefs.isShowWeather(this)
        val showNotices = Prefs.isShowNotices(this)
        val showHistory = Prefs.isShowHistory(this)
        val showFavorites = Prefs.isShowFavorites(this)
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

              var allMarkers = [
                'Світло Одеса',
                'Графік на добу',
                'Інтервали за графіком',
                'Чорне море',
                'Міські сповіщення',
                'Історія змін за день',
                'Перевірити як прийде',
                'В обране'
              ];

              function hasOtherMarker(el, ownMarker) {
                var txt = el.textContent || '';
                for (var i = 0; i < allMarkers.length; i++) {
                  if (allMarkers[i] !== ownMarker && txt.indexOf(allMarkers[i]) !== -1) {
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
                  if (hasOtherMarker(cur.parentElement, marker)) {
                    if (!hasOtherMarker(cur, marker)) {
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

              function applyAll() {
                updateOfflineHeader();
                setCardVisible('Перевірити як прийде', false);
                setCardVisible('Чорне море', $showWeather);
                setCardVisible('Міські сповіщення', $showNotices);
                setCardVisible('Історія змін за день', $showHistory);
                setCardVisible('В обране', $showFavorites);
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
                topMargin = dp(14)
                bottomMargin = dp(14)
            }
        }
    }

    private fun makeSectionHeader(textStr: String): TextView {
        return TextView(this).apply {
            text = textStr.uppercase()
            setTextColor(Color.parseColor(colAccent))
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(10))
        }
    }

    private fun makeSwitchRow(titleText: String, subText: String, sw: SwitchCompat, topPadDp: Int = 0): LinearLayout {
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
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
        }
        val s = TextView(this).apply {
            text = subText
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12f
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
                text = "$v $suffix"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(9), 0, dp(9))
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

    private fun showNativeSettingsDialog() {
        var selectedQueue = Prefs.getQueue(this)
        var selectedRemind = Prefs.getRemindMinutes(this)
        var selectedSync = Prefs.getSyncIntervalMinutes(this)
        var quietStart = Prefs.getQuietStartHour(this)
        var quietEnd = Prefs.getQuietEndHour(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colCardBg, colCardBorder, 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        card.addView(TextView(this).apply {
            text = "Центр керування"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
        })
        card.addView(TextView(this).apply {
            text = "Графік, сповіщення, блоки екрана та віджет"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12.5f
            setPadding(0, dp(3), 0, dp(14))
        })

        // 1. ЧЕРГА ТА ГРАФІК
        card.addView(makeSectionHeader("Черга та оновлення"))

        val queueRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        queueRow.addView(TextView(this).apply {
            text = "Домашня черга:"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 14.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val queuePill = TextView(this).apply {
            text = "Черга $selectedQueue  ⌄"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            background = roundedBg(colPillBg, colPillBorder, 12)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        queuePill.setOnClickListener {
            showQueuePickerDialog(selectedQueue) { picked ->
                selectedQueue = picked
                queuePill.text = "Черга $selectedQueue  ⌄"
            }
        }
        queueRow.addView(queuePill)
        card.addView(queueRow)

        card.addView(TextView(this).apply {
            text = "Попереджати за:"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12.5f
            setPadding(0, dp(12), 0, dp(6))
        })
        card.addView(makePillSelector(intArrayOf(15, 30, 45, 60), "хв", selectedRemind) {
            selectedRemind = it
        })

        card.addView(TextView(this).apply {
            text = "Фонова перевірка графіка:"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12.5f
            setPadding(0, dp(12), 0, dp(6))
        })
        card.addView(makePillSelector(intArrayOf(15, 30, 60), "хв", selectedSync) {
            selectedSync = it
        })

        card.addView(makeDivider())

        // 2. РОЗУМНІ СПОВІЩЕННЯ
        card.addView(makeSectionHeader("Сповіщення"))

        val swOff = createStyledSwitch(Prefs.isNotifyBeforeOff(this))
        card.addView(makeSwitchRow("Перед відключенням", "Нагадувати, коли скоро зникне світло", swOff))

        val swOn = createStyledSwitch(Prefs.isNotifyBeforeOn(this))
        card.addView(makeSwitchRow("Перед подачею світла", "Нагадувати, коли світло скоро увімкнуть", swOn, 10))

        val swChanges = createStyledSwitch(Prefs.isChangeAlertsEnabled(this))
        card.addView(makeSwitchRow("Зміна графіка", "Сповіщати при оновленні годин за день", swChanges, 10))

        val swTomorrow = createStyledSwitch(Prefs.isNotifyTomorrowEnabled(this))
        card.addView(makeSwitchRow("Графік на завтра", "Одне сповіщення, коли з'явиться розклад", swTomorrow, 10))

        val swEmergency = createStyledSwitch(Prefs.isNotifyEmergencyEnabled(this))
        card.addView(makeSwitchRow("Екстрені відключення", "Пріоритетний алерт при аваріях", swEmergency, 10))

        val swQuiet = createStyledSwitch(Prefs.isQuietHoursEnabled(this))
        card.addView(makeSwitchRow("Тихі години", "Не турбувати вночі (окрім аварій)", swQuiet, 10))

        val quietIntervalPill = TextView(this).apply {
            text = "Інтервал тиші: ${String.format("%02d:00 – %02d:00", quietStart, quietEnd)}  ✎"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 13f
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 12)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        quietIntervalPill.setOnClickListener {
            showQuietHoursDialog(quietStart, quietEnd) { s, e ->
                quietStart = s
                quietEnd = e
                quietIntervalPill.text = "Інтервал тиші: ${String.format("%02d:00 – %02d:00", quietStart, quietEnd)}  ✎"
            }
        }
        card.addView(quietIntervalPill)

        card.addView(makeDivider())

        // 3. КОНСТРУКТОР БЛОКІВ ЕКРАНА
        card.addView(makeSectionHeader("Блоки на екрані"))

        val swWeather = createStyledSwitch(Prefs.isShowWeather(this))
        card.addView(makeSwitchRow("Погода та Чорне море", "Температура, вітер, море", swWeather))

        val swNotices = createStyledSwitch(Prefs.isShowNotices(this))
        card.addView(makeSwitchRow("Міські сповіщення", "Новини про ремонти та аварії", swNotices, 10))

        val swHistory = createStyledSwitch(Prefs.isShowHistory(this))
        card.addView(makeSwitchRow("Історія змін за день", "Хронологія оновлень графіка", swHistory, 10))

        val swFavorites = createStyledSwitch(Prefs.isShowFavorites(this))
        card.addView(makeSwitchRow("Обране / Порівняти", "Верхня панель інших черг", swFavorites, 10))

        card.addView(makeDivider())

        // 4. ВІДЖЕТ
        card.addView(makeSectionHeader("Віджет на робочий стіл"))

        val swWidgetTimeline = createStyledSwitch(Prefs.isWidgetShowTimeline(this))
        card.addView(makeSwitchRow("24-годинна шкала", "Кольорова лінія доби у віджеті", swWidgetTimeline))

        val swWidgetTrans = createStyledSwitch(Prefs.isWidgetTransparent(this))
        card.addView(makeSwitchRow("Напівпрозорий фон", "Краще поєднується зі шпалерами", swWidgetTrans, 10))

        val btnPinWidget = TextView(this).apply {
            text = "📌  Додати віджет на робочий стіл"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 14)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        card.addView(btnPinWidget)

        card.addView(makeDivider())

        // Статус + Інструменти
        val lastSync = Prefs.getLastSync(this).ifEmpty { "ще не було" }
        val intervals = Prefs.getCachedIntervals(this).ifEmpty { "—" }
        card.addView(TextView(this).apply {
            text = "✓ Оновлено о $lastSync\nСьогодні: $intervals"
            setTextColor(Color.parseColor("#34D399"))
            textSize = 12.5f
            background = roundedBg("#0F1F2E", "#1E3A4C", 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        })

        val btnTools = TextView(this).apply {
            text = "Звук сповіщень, тест та дозволи"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 14)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        card.addView(btnTools)

        card.addView(makeDivider())

        // 5. ПРО ДОДАТОК (Окрема секція: версія, оновлення, філософія, історія змін)
        card.addView(makeSectionHeader("Про додаток"))

        val (currentBuild, currentVerName) = AppUpdater.getCurrentVersion(this)
        val knownLatestBuild = Prefs.getLatestKnownBuild(this)
        val knownLatestTag = Prefs.getLatestKnownTag(this)
        val hasKnownUpdate = knownLatestBuild > currentBuild && knownLatestTag.isNotEmpty()

        val aboutBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#0F172A", "#1E293B", 16)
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
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        })
        versionCol.addView(TextView(this).apply {
            text = "Версія v$currentVerName (збірка #$currentBuild)"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12f
            setPadding(0, dp(2), 0, 0)
        })

        val btnCheckUpdate = TextView(this).apply {
            text = if (hasKnownUpdate) "Оновити до $knownLatestTag" else "Перевірити оновлення"
            setTextColor(Color.parseColor(if (hasKnownUpdate) colTextDark else colTextPrimary))
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(
                if (hasKnownUpdate) colAccent else colPillBg,
                if (hasKnownUpdate) colAccent else colPillBorder,
                11
            )
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        versionHeaderRow.addView(versionCol)
        versionHeaderRow.addView(btnCheckUpdate)
        aboutBox.addView(versionHeaderRow)

        aboutBox.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#1E293B"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
            ).apply {
                topMargin = dp(11)
                bottomMargin = dp(11)
            }
        })

        aboutBox.addView(TextView(this).apply {
            text = "Філософія додатку"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(4))
        })

        aboutBox.addView(TextView(this).apply {
            text = "Легкий автономний інструмент для одеситів без реклами, трекерів та зайвого шуму. " +
                "Зберігає розклад у пам'яті для роботи повністю офлайн, локально попереджає про відключення " +
                "без сторонніх хмарних серверів і дозволяє налаштувати екран під себе."
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 12.5f
            setLineSpacing(dp(2).toFloat(), 1f)
        })

        val btnChangelogHistory = TextView(this).apply {
            text = "📋  Історія версій та змін"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 12)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        aboutBox.addView(btnChangelogHistory)

        card.addView(aboutBox)

        // Нижні кнопки
        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }

        val btnCancel = TextView(this).apply {
            text = "Закрити"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 14)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }

        val btnSave = TextView(this).apply {
            text = "Зберегти"
            setTextColor(Color.parseColor(colTextDark))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colAccent, colAccent, 14)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f)
        }

        actionsRow.addView(btnCancel)
        actionsRow.addView(btnSave)
        card.addView(actionsRow)

        val scroll = ScrollView(this).apply { addView(card) }
        val dialog = createStyledDialog(scroll)

        btnPinWidget.setOnClickListener {
            dialog.dismiss()
            SvitloWidgetProvider.requestPinWidget(this)
        }
        btnTools.setOnClickListener { showSystemPermissionsMenu() }
        btnCheckUpdate.setOnClickListener {
            btnCheckUpdate.text = "Перевірка..."
            AppUpdater.checkForUpdates(this, silent = false) { newTag ->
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
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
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
            dialog.dismiss()
        }

        showStyledDialog(dialog)
    }

    private fun showQuietHoursDialog(curStart: Int, curEnd: Int, onSaved: (Int, Int) -> Unit) {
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
            textSize = 18f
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
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
            }
            fun stepBtn(txt: String, delta: Int) = TextView(this).apply {
                text = txt
                setTextColor(Color.parseColor(colTextPrimary))
                textSize = 18f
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
                textSize = 14.5f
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
            textSize = 14f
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
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colCardBg, colCardBorder, 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        card.addView(TextView(this).apply {
            text = "Оберіть чергу"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 18f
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
                    textSize = 15f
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
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colCardBg, colCardBorder, 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        card.addView(TextView(this).apply {
            text = "Звук, тест та дозволи"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(14))
        })

        val dialog = createStyledDialog(card)

        fun addActionButton(label: String, onClick: () -> Unit) {
            card.addView(TextView(this).apply {
                text = label
                setTextColor(Color.parseColor(colTextPrimary))
                textSize = 14f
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
            textSize = 14f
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
