package ua.odesa.svitlo

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout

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

    private fun showNativeSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }

        val lblQueue = TextView(this).apply { text = "Черга для віджета та будильників:" }
        val spQueue = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, Prefs.ALL_QUEUES)
            val idx = Prefs.ALL_QUEUES.indexOf(Prefs.getQueue(this@MainActivity)).coerceAtLeast(0)
            setSelection(idx)
        }

        val remindOptions = arrayOf("15 хв", "30 хв", "45 хв", "60 хв")
        val remindValues = intArrayOf(15, 30, 45, 60)
        val lblMin = TextView(this).apply {
            text = "Попереджати за:"
            setPadding(0, 24, 0, 0)
        }
        val spMin = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, remindOptions)
            val idx = remindValues.indexOf(Prefs.getRemindMinutes(this@MainActivity)).coerceAtLeast(1)
            setSelection(idx)
        }

        val cbAlarms = CheckBox(this).apply {
            text = "Точні локальні будильники (AlarmManager)"
            isChecked = Prefs.isAlarmsEnabled(this@MainActivity)
        }
        val cbChanges = CheckBox(this).apply {
            text = "Сповіщати при зміні графіка"
            isChecked = Prefs.isChangeAlertsEnabled(this@MainActivity)
        }

        val statusInfo = TextView(this).apply {
            setPadding(0, 20, 0, 0)
            val lastSync = Prefs.getLastSync(this@MainActivity).ifEmpty { "ще не було" }
            val intervals = Prefs.getCachedIntervals(this@MainActivity).ifEmpty { "—" }
            text = "Останнє оновлення: $lastSync\nСьогодні: $intervals"
            textSize = 12f
        }

        layout.addView(lblQueue)
        layout.addView(spQueue)
        layout.addView(lblMin)
        layout.addView(spMin)
        layout.addView(cbAlarms)
        layout.addView(cbChanges)
        layout.addView(statusInfo)

        AlertDialog.Builder(this)
            .setTitle("Налаштування додатку")
            .setView(layout)
            .setPositiveButton("Зберегти") { _, _ ->
                Prefs.setQueue(this, Prefs.ALL_QUEUES[spQueue.selectedItemPosition])
                Prefs.setRemindMinutes(this, remindValues[spMin.selectedItemPosition])
                Prefs.setAlarmsEnabled(this, cbAlarms.isChecked)
                Prefs.setChangeAlertsEnabled(this, cbChanges.isChecked)
                SyncWorker.enqueueNow(this)
                Toast.makeText(this, "Збережено. Оновлюємо графік...", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Тест / Дозволи") { _, _ ->
                showSystemPermissionsMenu()
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun showSystemPermissionsMenu() {
        val items = arrayOf(
            "🔔 Надіслати тестове сповіщення",
            "⏰ Дозволити точні будильники",
            "🔋 Вимкнути оптимізацію батареї"
        )
        AlertDialog.Builder(this)
            .setTitle("Перевірка та дозволи")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> NotificationHelper.show(
                        this, 9999,
                        "⚡ ДТЕК Одеса • Черга ${Prefs.getQueue(this)}",
                        "Тестове локальне сповіщення (за ${Prefs.getRemindMinutes(this)} хв)."
                    )
                    1 -> {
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
                    2 -> {
                        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            startActivity(intent)
                        } else {
                            Toast.makeText(this, "Оптимізація батареї вже вимкнена ✓", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .show()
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
