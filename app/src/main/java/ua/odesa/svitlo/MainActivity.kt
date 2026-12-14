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
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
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

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout

    private val colCardBg = "#12192B"
    private val colCardBorder = "#243047"
    private val colPillBg = "#1B2438"
    private val colPillBorder = "#2E3B56"
    private val colAccent = "#F59E0B"
    private val colTextPrimary = "#F8FAFC"
    private val colTextMuted = "#94A3B8"
    private val colTextDark = "#0B1020"
    private val colTrackOff = "#334155"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        NotificationHelper.ensureChannel(this)
        requestNotificationPermissionIfNeeded()

        swipeRefresh = findViewById(R.id.swipe_refresh)
        webView = findViewById(R.id.webview)
        val btnSettings: ImageButton = findViewById(R.id.btn_native_settings)

        btnSettings.setOnClickListener { showNativeSettingsDialog() }

        swipeRefresh.setOnRefreshListener {
            webView.reload()
            SyncWorker.enqueueNow(this)
        }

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
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return if (url.startsWith("https://polyakovolega-ai.github.io/")) {
                    false
                } else {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    true
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                swipeRefresh.isRefreshing = false
                val js = """
                    (function() {
                      function patchAppUi() {
                        document.querySelectorAll('*').forEach(function(el) {
                          if (el.children.length === 0 && el.textContent && el.textContent.indexOf('не підтримує сповіщення') !== -1) {
                            el.textContent = '✓ Сповіщення працюють через додаток (точні будильники)';
                            el.style.color = '#34D399';
                          }
                          if (el.tagName === 'BUTTON' && el.textContent && el.textContent.indexOf('Перевірити як прийде') !== -1 && !el.dataset.appPatched) {
                            el.dataset.appPatched = '1';
                            el.addEventListener('click', function(e) {
                              e.preventDefault();
                              e.stopImmediatePropagation();
                              if (window.AndroidBridge) window.AndroidBridge.testNotification();
                            }, true);
                          }
                        });
                      }
                      patchAppUi();
                      setTimeout(patchAppUi, 800);
                      setTimeout(patchAppUi, 2000);
                    })();
                """.trimIndent()
                view.evaluateJavascript(js, null)
            }
        }

        webView.loadUrl(Prefs.SITE_URL)

        SyncWorker.schedulePeriodic(this)
        SyncWorker.enqueueNow(this)
    }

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
            if (strokeHex != null) {
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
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
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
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

    private fun showNativeSettingsDialog() {
        var selectedQueue = Prefs.getQueue(this)
        var selectedRemind = Prefs.getRemindMinutes(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colCardBg, colCardBorder, 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        val title = TextView(this).apply {
            text = "Налаштування додатку"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            text = "Віджет та локальні будильники"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 13f
            setPadding(0, dp(3), 0, dp(16))
        }
        card.addView(title)
        card.addView(subtitle)

        val queueRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val queueLabel = TextView(this).apply {
            text = "Ваша черга:"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val queuePill = TextView(this).apply {
            text = "Черга $selectedQueue  ⌄"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 14f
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
        queueRow.addView(queueLabel)
        queueRow.addView(queuePill)
        card.addView(queueRow)

        val remindLabel = TextView(this).apply {
            text = "За скільки хвилин попереджати:"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 13f
            setPadding(0, dp(16), 0, dp(8))
        }
        card.addView(remindLabel)

        val remindValues = intArrayOf(15, 30, 45, 60)
        val remindRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val remindPills = mutableListOf<TextView>()

        fun refreshRemindPills() {
            remindPills.forEachIndexed { i, tv ->
                val active = remindValues[i] == selectedRemind
                tv.background = roundedBg(
                    if (active) colAccent else colPillBg,
                    if (active) colAccent else colPillBorder,
                    12
                )
                tv.setTextColor(Color.parseColor(if (active) colTextDark else colTextPrimary))
            }
        }

        remindValues.forEachIndexed { i, minVal ->
            val pill = TextView(this).apply {
                text = "$minVal хв"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = dp(8)
                }
                setOnClickListener {
                    selectedRemind = minVal
                    refreshRemindPills()
                }
            }
            remindPills.add(pill)
            remindRow.addView(pill)
        }
        refreshRemindPills()
        card.addView(remindRow)
        card.addView(makeDivider())

        val swAlarms = createStyledSwitch(Prefs.isAlarmsEnabled(this))
        card.addView(makeSwitchRow("Точні будильники", "Спрацьовують навіть у режимі сну", swAlarms))

        val swChanges = createStyledSwitch(Prefs.isChangeAlertsEnabled(this))
        card.addView(
            makeSwitchRow("Зміна графіка", "Сповіщати при оновленні годин", swChanges).apply {
                setPadding(0, dp(12), 0, 0)
            }
        )

        val lastSync = Prefs.getLastSync(this).ifEmpty { "ще не було" }
        val intervals = Prefs.getCachedIntervals(this).ifEmpty { "—" }
        val statusBox = TextView(this).apply {
            text = "✓ Оновлено о $lastSync\nСьогодні: $intervals"
            setTextColor(Color.parseColor("#34D399"))
            textSize = 12.5f
            background = roundedBg("#0F1F2E", "#1E3A4C", 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
            }
        }
        card.addView(statusBox)

        val btnTools = TextView(this).apply {
            text = "Перевірка сповіщень та дозволи"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(colPillBg, colPillBorder, 14)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }
        card.addView(btnTools)

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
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

        btnTools.setOnClickListener { showSystemPermissionsMenu() }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            Prefs.setQueue(this, selectedQueue)
            Prefs.setRemindMinutes(this, selectedRemind)
            Prefs.setAlarmsEnabled(this, swAlarms.isChecked)
            Prefs.setChangeAlertsEnabled(this, swChanges.isChecked)
            SyncWorker.enqueueNow(this)
            Toast.makeText(this, "Збережено • Черга $selectedQueue", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }

        showStyledDialog(dialog)
    }

    private fun makeSwitchRow(titleText: String, subText: String, sw: SwitchCompat): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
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
            textSize = 15f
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

    private fun showQueuePickerDialog(current: String, onPicked: (String) -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colCardBg, colCardBorder, 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        val title = TextView(this).apply {
            text = "Оберіть чергу"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(14))
        }
        card.addView(title)

        val dialog = createStyledDialog(card)

        for (r in 0 until 4) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (r > 0) topMargin = dp(8)
                }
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
        val title = TextView(this).apply {
            text = "Перевірка та дозволи"
            setTextColor(Color.parseColor(colTextPrimary))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(14))
        }
        card.addView(title)

        val dialog = createStyledDialog(card)

        fun addActionButton(label: String, onClick: () -> Unit) {
            val btn = TextView(this).apply {
                text = label
                setTextColor(Color.parseColor(colTextPrimary))
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                background = roundedBg(colPillBg, colPillBorder, 14)
                setPadding(dp(16), dp(13), dp(16), dp(13))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(10)
                }
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
            }
            card.addView(btn)
        }

        addActionButton("🔔  Надіслати тестове сповіщення") {
            NotificationHelper.show(
                this, 9999,
                "⚡ ДТЕК Одеса • Черга ${Prefs.getQueue(this)}",
                "Тестове локальне сповіщення (за ${Prefs.getRemindMinutes(this)} хв)."
            )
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

        val closeBtn = TextView(this).apply {
            text = "Закрити"
            setTextColor(Color.parseColor(colTextMuted))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
            setOnClickListener { dialog.dismiss() }
        }
        card.addView(closeBtn)

        showStyledDialog(dialog)
    }

    inner class WebAppBridge {
        @JavascriptInterface
        fun isNativeApp(): Boolean = true

        @JavascriptInterface
        fun syncSettings(queue: String, remindMinutes: Int, enabled: Boolean) {
            runOnUiThread {
                if (queue in Prefs.ALL_QUEUES) {
                    Prefs.setQueue(this@MainActivity, queue)
                }
                if (remindMinutes in listOf(10, 15, 20, 30, 45, 60)) {
                    Prefs.setRemindMinutes(this@MainActivity, remindMinutes)
                }
                Prefs.setAlarmsEnabled(this@MainActivity, enabled)
                SyncWorker.enqueueNow(this@MainActivity)
            }
        }

        @JavascriptInterface
        fun testNotification() {
            NotificationHelper.show(
                this@MainActivity, 9998,
                "⚡ ДТЕК Одеса • Черга ${Prefs.getQueue(this@MainActivity)}",
                "Тест з інтерфейсу сайту через нативний додаток ✓"
            )
        }
    }
}
