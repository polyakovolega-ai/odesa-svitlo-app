package ua.odesa.svitlo

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object AppUpdater {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/polyakovolega-ai/odesa-svitlo-app/releases/latest"
    private const val RELEASES_LIST_API =
        "https://api.github.com/repos/polyakovolega-ai/odesa-svitlo-app/releases?per_page=1"

    private fun fetchUrl(urlStr: String): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 10000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "OdesaSvitloApp")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else ""
            code to body
        } finally {
            conn.disconnect()
        }
    }

    fun checkForUpdates(activity: Activity, silent: Boolean = true) {
        Thread {
            try {
                var (code, body) = fetchUrl(LATEST_RELEASE_API)
                val releaseJson: JSONObject? = when {
                    code == 200 -> JSONObject(body)
                    code == 404 -> {
                        val (listCode, listBody) = fetchUrl(RELEASES_LIST_API)
                        code = listCode
                        if (listCode == 200) {
                            val arr = JSONArray(listBody)
                            if (arr.length() > 0) arr.getJSONObject(0) else null
                        } else null
                    }
                    else -> null
                }

                if (releaseJson == null) {
                    if (!silent) {
                        val msg = if (code == 404) {
                            "Реліз не знайдено (404). Перевірте публічність репозиторію."
                        } else {
                            "Не вдалося перевірити оновлення (код $code)"
                        }
                        activity.runOnUiThread {
                            Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                    return@Thread
                }

                val tagName = releaseJson.optString("tag_name", "")
                val remoteBuild = tagName.substringAfterLast('.').toLongOrNull() ?: 0L

                val assets = releaseJson.optJSONArray("assets")
                var apkUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.optString("name", "").endsWith(".apk")) {
                            apkUrl = a.optString("browser_download_url", "")
                            break
                        }
                    }
                }

                val pInfo = activity.packageManager.getPackageInfo(activity.packageName, 0)
                val currentCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pInfo.versionCode.toLong()
                }
                val currentName = pInfo.versionName ?: "1.0"

                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    if (remoteBuild > currentCode && apkUrl.isNotEmpty()) {
                        showUpdateDialog(activity, currentName, tagName, apkUrl)
                    } else if (!silent) {
                        Toast.makeText(
                            activity,
                            "Встановлено останню версію (v$currentName) ✓",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } catch (_: Exception) {
                if (!silent) {
                    activity.runOnUiThread {
                        Toast.makeText(activity, "Помилка мережі при перевірці оновлень", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }.start()
    }

    private fun showUpdateDialog(activity: Activity, currentVer: String, newTag: String, apkUrl: String) {
        fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
        fun bg(fill: String, stroke: String, r: Int) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(r).toFloat()
            setColor(Color.parseColor(fill))
            setStroke(dp(1), Color.parseColor(stroke))
        }

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = bg("#12192B", "#243047", 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        card.addView(TextView(activity).apply {
            text = "Доступне оновлення $newTag"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        })

        val statusView = TextView(activity).apply {
            text = "Поточна версія: v$currentVer\nДодаток завантажить APK і відкриє вікно встановлення."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13.5f
            setPadding(0, dp(8), 0, dp(16))
        }
        card.addView(statusView)

        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

        val btnLater = TextView(activity).apply {
            text = "Пізніше"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = bg("#1B2438", "#2E3B56", 14)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }

        val btnUpdate = TextView(activity).apply {
            text = "Оновити"
            setTextColor(Color.parseColor("#0B1020"))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = bg("#F59E0B", "#F59E0B", 14)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f)
        }

        btnRow.addView(btnLater)
        btnRow.addView(btnUpdate)
        card.addView(btnRow)

        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(card)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }

        btnLater.setOnClickListener { dialog.dismiss() }
        btnUpdate.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !activity.packageManager.canRequestPackageInstalls()
            ) {
                Toast.makeText(
                    activity,
                    "Дозвольте встановлення оновлень для «Світло Одеса» і повторіть",
                    Toast.LENGTH_LONG
                ).show()
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")
                    )
                )
                return@setOnClickListener
            }

            btnUpdate.isEnabled = false
            btnLater.isEnabled = false
            btnUpdate.text = "Завантаження..."
            downloadAndInstall(activity, apkUrl, statusView, btnUpdate, dialog)
        }

        dialog.show()
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.90).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun downloadAndInstall(
        activity: Activity,
        apkUrl: String,
        statusView: TextView,
        btnUpdate: TextView,
        dialog: Dialog
    ) {
        Thread {
            try {
                val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val outFile = File(updatesDir, "odesa-svitlo-update.apk")

                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", "OdesaSvitloApp")
                }

                val total = conn.contentLength.toLong()
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(8192)
                        var downloaded = 0L
                        var read: Int
                        var lastPct = -1
                        while (input.read(buf).also { read = it } != -1) {
                            output.write(buf, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = ((downloaded * 100) / total).toInt()
                                if (pct != lastPct && pct % 5 == 0) {
                                    lastPct = pct
                                    activity.runOnUiThread {
                                        statusView.text = "Завантаження оновлення: $pct%"
                                    }
                                }
                            }
                        }
                    }
                }
                conn.disconnect()

                activity.runOnUiThread {
                    dialog.dismiss()
                    val uri = FileProvider.getUriForFile(
                        activity,
                        "${activity.packageName}.fileprovider",
                        outFile
                    )
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    activity.startActivity(intent)
                }
            } catch (_: Exception) {
                activity.runOnUiThread {
                    statusView.text = "Помилка завантаження. Спробуйте ще раз."
                    btnUpdate.isEnabled = true
                    btnUpdate.text = "Повторити"
                }
            }
        }.start()
    }
}
