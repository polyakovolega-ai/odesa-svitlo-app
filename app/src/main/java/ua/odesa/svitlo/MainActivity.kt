package ua.odesa.svitlo

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var btnNavBack: ImageButton
    private lateinit var tvTopQueueBadge: TextView

    private val siteUrl = "https://polyakovolega-ai.github.io/odesa-svitlo/"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        applySavedTheme()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        NotificationHelper.ensureChannels(this)
        requestNotificationPermissionIfNeeded()

        btnNavBack = findViewById(R.id.btnNavBack)
        tvTopQueueBadge = findViewById(R.id.tvTopQueueBadge)
        val btnSettings: ImageButton = findViewById(R.id.btnOpenSettings)
        webView = findViewById(R.id.webView)

        updateTopHeader()

        btnNavBack.setOnClickListener {
            if (webView.canGoBack()) {
                webView.goBack()
            } else {
                btnNavBack.visibility = View.GONE
            }
        }

        btnSettings.setOnClickListener {
            showSettingsDialog()
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            textZoom = Prefs.getFontScalePercent(this@MainActivity)
        }

        webView.addJavascriptInterface(AndroidWebBridge(), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                btnNavBack.visibility = if (webView.canGoBack()) View.VISIBLE else View.GONE
                syncQueueToWeb()
            }
        }
        webView.webChromeClient = WebChromeClient()

        webView.loadUrl(siteUrl)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        SyncWorker.schedulePeriodic(this)
        SyncWorker.enqueueNow(this)
        WidgetUpdater.updateAllWidgets(this)
        AppUpdater.checkForUpdates(this, silent = true)
    }

    override fun onResume() {
        super.onResume()
        WidgetUpdater.updateAllWidgets(this)
        SvitloWidgetProvider.updateAllWidgets(this)
    }

    private fun updateTopHeader() {
        tvTopQueueBadge.text = "⚡ Світло Одеса • Черга ${Prefs.getQueue(this)}"
    }

    private fun syncQueueToWeb() {
        val q = Prefs.getQueue(this)
        val theme = Prefs.getThemeMode(this)
        val js = """
            (function() {
                try {
                    if (localStorage.getItem('dtek_q') !== '$q' && typeof setActiveQueue === 'function') {
                        setActiveQueue('$q');
                    }
                    if (typeof applyThemePref === 'function') {
                        applyThemePref('$theme', true);
                    }
                } catch(e) {}
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun applySavedTheme() {
        when (Prefs.getThemeMode(this)) {
            "light" -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            "dark" -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        }
    }

    private fun showSettingsDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null)

        val spinnerQueue = dialogView.findViewById<Spinner>(R.id.spinnerQueue)
        val spinnerTheme = dialogView.findViewById<Spinner>(R.id.spinnerTheme)
        val cbChangeNotify = dialogView.findViewById<CheckBox>(R.id.cbChangeNotify)
        val cbTomorrowNotify = dialogView.findViewById<CheckBox>(R.id.cbTomorrowNotify)
        val cbReminderNotify = dialogView.findViewById<CheckBox>(R.id.cbReminderNotify)
        val spinnerRemMins = dialogView.findViewById<Spinner>(R.id.spinnerRemMins)
        val cbQuietHours = dialogView.findViewById<CheckBox>(R.id.cbQuietHours)

        val queues = Prefs.ALL_QUEUES
        spinnerQueue.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            queues.map { "Черга $it" }
        )
        spinnerQueue.setSelection(queues.indexOf(Prefs.getQueue(this)).coerceAtLeast(0))

        val themeLabels = listOf("Авто (як у системі)", "Світла", "Темна")
        val themeValues = listOf("auto", "light", "dark")
        spinnerTheme.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, themeLabels)
        spinnerTheme.setSelection(themeValues.indexOf(Prefs.getThemeMode(this)).coerceAtLeast(0))

        cbChangeNotify.isChecked = Prefs.isChangeAlertsEnabled(this)
        cbTomorrowNotify.isChecked = Prefs.isNotifyTomorrowEnabled(this)
        cbReminderNotify.isChecked = Prefs.isNotifyBeforeOff(this) || Prefs.isNotifyBeforeOn(this)
        cbQuietHours.isChecked = Prefs.isQuietHoursEnabled(this)

        val remOptions = listOf(5, 10, 15, 20, 30, 45, 60)
        spinnerRemMins.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            remOptions.map { "за $it хв" }
        )
        spinnerRemMins.setSelection(remOptions.indexOf(Prefs.getRemindMinutes(this)).coerceAtLeast(2))

        dialogView.findViewById<Button>(R.id.btnPin1x1).setOnClickListener {
            requestPinWidget(Widget1x1Provider::class.java)
        }
        dialogView.findViewById<Button>(R.id.btnPin2x1).setOnClickListener {
            requestPinWidget(Widget2x1Provider::class.java)
        }
        dialogView.findViewById<Button>(R.id.btnPin2x2).setOnClickListener {
            requestPinWidget(Widget2x2Provider::class.java)
        }
        dialogView.findViewById<Button>(R.id.btnPin4x1).setOnClickListener {
            requestPinWidget(Widget4x1Provider::class.java)
        }
        dialogView.findViewById<Button>(R.id.btnPin3x2).setOnClickListener {
            requestPinWidget(Widget3x2Provider::class.java)
        }
        dialogView.findViewById<Button>(R.id.btnPin4x2).setOnClickListener {
            requestPinWidget(Widget4x2Provider::class.java)
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<Button>(R.id.btnCheckUpdates).setOnClickListener {
            AppUpdater.checkForUpdates(this, silent = false)
        }

        dialogView.findViewById<Button>(R.id.btnChangelog).setOnClickListener {
            AppUpdater.showChangelogHistoryDialog(this)
        }

        dialogView.findViewById<Button>(R.id.btnSaveSettings).setOnClickListener {
            val chosenQueue = queues[spinnerQueue.selectedItemPosition]
            val chosenTheme = themeValues[spinnerTheme.selectedItemPosition]
            val chosenMins = remOptions[spinnerRemMins.selectedItemPosition]

            Prefs.setQueue(this, chosenQueue)
            Prefs.setThemeMode(this, chosenTheme)
            Prefs.setChangeAlertsEnabled(this, cbChangeNotify.isChecked)
            Prefs.setNotifyTomorrowEnabled(this, cbTomorrowNotify.isChecked)
            Prefs.setNotifyBeforeOff(this, cbReminderNotify.isChecked)
            Prefs.setNotifyBeforeOn(this, cbReminderNotify.isChecked)
            Prefs.setRemindMinutes(this, chosenMins)
            Prefs.setQuietHoursEnabled(this, cbQuietHours.isChecked)

            updateTopHeader()
            applySavedTheme()
            syncQueueToWeb()
            WidgetUpdater.updateAllWidgets(this)
            SvitloWidgetProvider.updateAllWidgets(this)
            SyncWorker.enqueueNow(this)

            Toast.makeText(this, "Налаштування збережено", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun requestPinWidget(providerClass: Class<*>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = AppWidgetManager.getInstance(this)
            val provider = ComponentName(this, providerClass)
            if (mgr.isRequestPinAppWidgetSupported) {
                mgr.requestPinAppWidget(provider, null, null)
                return
            }
        }
        Toast.makeText(
            this,
            "Утримуйте палець на порожньому місці робочого столу → Віджети → Світло Одеса",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    1001
                )
            }
        }
    }

    inner class AndroidWebBridge {
        @JavascriptInterface
        fun onQueueSelected(queue: String) {
            if (Prefs.ALL_QUEUES.contains(queue)) {
                Prefs.setQueue(this@MainActivity, queue)
                runOnUiThread {
                    updateTopHeader()
                    WidgetUpdater.updateAllWidgets(this@MainActivity)
                    SvitloWidgetProvider.updateAllWidgets(this@MainActivity)
                }
            }
        }
    }
}
