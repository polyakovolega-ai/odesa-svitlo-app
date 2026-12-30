package ua.odesa.svitlo

import android.app.Activity
import android.app.Dialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object AppUpdater {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/polyakovolega-ai/odesa-svitlo-app/releases/latest"
    private const val RELEASES_LIST_API =
        "https://api.github.com/repos/polyakovolega-ai/odesa-svitlo-app/releases?per_page=8"

    data class ReleaseInfo(
        val tagName: String,
        val buildCode: Long,
        val apkUrl: String,
        val changelog: String,
        val publishedDate: String = ""
    )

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

    private fun parseReleaseObject(obj: JSONObject): ReleaseInfo {
        val tagName = obj.optString("tag_name", "")
        val remoteBuild = tagName.substringAfterLast('.').toLongOrNull() ?: 0L
        val changelog = obj.optString("body", "").trim()
        val rawDate = obj.optString("published_at", "")
        val shortDate = if (rawDate.length >= 10) rawDate.substring(0, 10) else ""

        val assets = obj.optJSONArray("assets")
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
        return ReleaseInfo(tagName, remoteBuild, apkUrl, changelog, shortDate)
    }

    private fun fetchLatestRelease(): Pair<Int, ReleaseInfo?> {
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

        if (releaseJson == null) return code to null
        return code to parseReleaseObject(releaseJson)
    }

    fun getCurrentVersion(ctx: Context): Pair<Long, String> {
        val pInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pInfo.versionCode.toLong()
        }
        return code to (pInfo.versionName ?: "1.0")
    }

    private fun saveKnownRelease(ctx: Context, info: ReleaseInfo) {
        if (info.buildCode > 0L) {
            Prefs.setLatestKnownBuild(ctx, info.buildCode)
            Prefs.setLatestKnownTag(ctx, info.tagName)
            Prefs.setLatestKnownChangelog(ctx, info.changelog)
        }
    }

    fun checkInBackground(ctx: Context) {
        try {
            val (_, info) = fetchLatestRelease()
            if (info == null || info.apkUrl.isEmpty()) return

            saveKnownRelease(ctx, info)

            val (currentCode, _) = getCurrentVersion(ctx)
            if (info.buildCode <= currentCode) return
            if (info.buildCode <= Prefs.getLastNotifiedUpdateCode(ctx)) return

            Prefs.setLastNotifiedUpdateCode(ctx, info.buildCode)

            if (!Prefs.isInQuietHours(ctx)) {
                val notes = formatChangelogForNotification(info.changelog)
                val text = if (notes.isNotEmpty()) {
                    "Що нового:\n$notes\n\nНатисніть, щоб відкрити список змін."
                } else {
                    "Вийшла нова версія ${info.tagName}. Натисніть, щоб встановити."
                }
                NotificationHelper.show(
                    ctx,
                    5001,
                    "🆕 Доступне оновлення ${info.tagName}",
                    text,
                    openUpdateDialog = true
                )
            }
        } catch (_: Exception) {
        }
    }

    fun checkForUpdates(
        activity: Activity,
        silent: Boolean = true,
        onChecked: ((newTagAvailable: String?) -> Unit)? = null
    ) {
        Thread {
            try {
                val (code, info) = fetchLatestRelease()
                if (info == null) {
                    activity.runOnUiThread {
                        onChecked?.invoke(null)
                        if (!silent) {
                            val msg = if (code == 404) {
                                "Реліз не знайдено (404). Перевірте публічність репозиторію."
                            } else {
                                "Не вдалося перевірити оновлення (код $code)"
                            }
                            Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                    return@Thread
                }

                saveKnownRelease(activity, info)
                val (currentCode, currentName) = getCurrentVersion(activity)

                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    if (info.buildCode > currentCode && info.apkUrl.isNotEmpty()) {
                        Prefs.setLastNotifiedUpdateCode(activity, info.buildCode)
                        onChecked?.invoke(info.tagName)
                        showUpdateDialog(activity, currentName, info)
                    } else {
                        onChecked?.invoke(null)
                        if (!silent) {
                            Toast.makeText(
                                activity,
                                "Встановлено останню версію (v$currentName) ✓",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            } catch (_: Exception) {
                activity.runOnUiThread {
                    onChecked?.invoke(null)
                    if (!silent) {
                        Toast.makeText(activity, "Помилка мережі при перевірці оновлень", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }.start()
    }

    fun showChangelogHistoryDialog(activity: Activity) {
        val scale = Prefs.getFontScalePercent(activity) / 100f
        fun sp(base: Float) = base * scale
        fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
        fun bg(fill: String, stroke: String, r: Int) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(r).toFloat()
            setColor(Color.parseColor(fill))
            setStroke(dp(1), Color.parseColor(stroke))
        }

        val (currentCode, currentVer) = getCurrentVersion(activity)

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = bg("#12192B", "#243047", 22)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        card.addView(TextView(activity).apply {
            text = "Історія версій та змін"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = sp(18f)
            setTypeface(null, Typeface.BOLD)
        })

        card.addView(TextView(activity).apply {
            text = "Поточна версія: v$currentVer (збірка #$currentCode)"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = sp(12.5f)
            setPadding(0, dp(4), 0, dp(14))
        })

        // Блок свіжих релізів з GitHub
        val remoteSection = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = bg("#0F172A", "#1E293B", 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        remoteSection.addView(TextView(activity).apply {
            text = "ОСТАННІ РЕЛІЗИ (GITHUB):"
            setTextColor(Color.parseColor("#F59E0B"))
            textSize = sp(11f)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
        })
        val remoteStatus = TextView(activity).apply {
            text = "Завантаження списку релізів..."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = sp(12.5f)
        }
        remoteSection.addView(remoteStatus)
        card.addView(remoteSection)

        // Вбудована історія ключових змін (доступна навіть в офлайні)
        val milestones = listOf(
            "Розумна шестірня, чиста шапка та розумне збереження" to
                "• Прибрано дублюючі кнопки оновлення та теми з верхньої шапки головного екрана; вибір теми (Авто / Світла / Темна) перенесено в налаштування.\n" +
                "• Розумна шестірня швидких дій із тумблером у налаштуваннях для показу або приховування перемикача компактного вигляду.\n" +
                "• Стрілка повернення «←» у шапці «Центру керування» та кнопка «Зберегти зміни», яка з'являється лише після реальної зміни параметрів.\n" +
                "• Вирівняно базовий масштаб 1-в-1 із сайтом та штатний textZoom (100% / 110% / 120% / 130%).",
            "Автономне оновлення та історія версій" to
                "• Системне встановлення оновлень через PackageInstaller без згортання додатку.\n" +
                "• Шкала завантаження (0% → 100%) з лічильником мегабайтів і кнопкою «Встановити».\n" +
                "• Фонові сповіщення про нові версії з описом змін із комітів та перехід на бренд «Світло Одеса».",
            "Офлайн-режим, сповіщення та віджет" to
                "• Локальне кешування графіка для роботи без інтернету з індикатором «Офлайн ⓘ» у шапці.\n" +
                "• Сповіщення перед відключенням/подачею світла, при зміні графіка, появі розкладу на завтра та аваріях.\n" +
                "• Тихі години, віджет робочого стола з 24-годинною шкалою та конструктор блоків екрана."
        )

        val builtInBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = bg("#0F172A", "#1E293B", 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        builtInBox.addView(TextView(activity).apply {
            text = "КЛЮЧОВІ ЕТАПИ РОЗВИТКУ:"
            setTextColor(Color.parseColor("#34D399"))
            textSize = sp(11f)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
        })

        milestones.forEachIndexed { idx, (title, body) ->
            builtInBox.addView(TextView(activity).apply {
                text = title
                setTextColor(Color.parseColor("#F8FAFC"))
                textSize = sp(13.5f)
                setTypeface(null, Typeface.BOLD)
                setPadding(0, if (idx > 0) dp(10) else 0, 0, dp(3))
            })
            builtInBox.addView(TextView(activity).apply {
                text = body
                setTextColor(Color.parseColor("#CBD5E1"))
                textSize = sp(12.5f)
            })
        }
        card.addView(builtInBox)

        val btnClose = TextView(activity).apply {
            text = "Закрити"
            setTextColor(Color.parseColor("#0B1020"))
            textSize = sp(14f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = bg("#F59E0B", "#F59E0B", 14)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        card.addView(btnClose)

        val scroll = ScrollView(activity).apply { addView(card) }
        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(scroll)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        btnClose.setOnClickListener { dialog.dismiss() }

        dialog.show()
        val maxH = (activity.resources.displayMetrics.heightPixels * 0.85).toInt()
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.92).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.window?.decorView?.post {
            if ((dialog.window?.decorView?.height ?: 0) > maxH) {
                dialog.window?.setLayout(
                    (activity.resources.displayMetrics.widthPixels * 0.92).toInt(),
                    maxH
                )
            }
        }

        Thread {
            try {
                val (code, body) = fetchUrl(RELEASES_LIST_API)
                if (code == 200) {
                    val arr = JSONArray(body)
                    val list = mutableListOf<ReleaseInfo>()
                    for (i in 0 until arr.length()) {
                        list.add(parseReleaseObject(arr.getJSONObject(i)))
                    }
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        if (list.isEmpty()) {
                            remoteStatus.text = "Опублікованих релізів поки немає."
                        } else {
                            remoteSection.removeView(remoteStatus)
                            list.forEachIndexed { idx, rel ->
                                val datePart = if (rel.publishedDate.isNotEmpty()) " (${rel.publishedDate})" else ""
                                val currentMark = if (rel.buildCode == currentCode) " • поточна" else ""
                                remoteSection.addView(TextView(activity).apply {
                                    text = "${rel.tagName}$datePart$currentMark"
                                    setTextColor(
                                        Color.parseColor(
                                            if (rel.buildCode == currentCode) "#34D399" else "#FBBF24"
                                        )
                                    )
                                    textSize = sp(13f)
                                    setTypeface(null, Typeface.BOLD)
                                    setPadding(0, if (idx > 0) dp(8) else 0, 0, dp(2))
                                })
                                val desc = rel.changelog.ifEmpty { "Технічне оновлення збірки." }
                                remoteSection.addView(TextView(activity).apply {
                                    text = desc
                                    setTextColor(Color.parseColor("#CBD5E1"))
                                    textSize = sp(12.5f)
                                })
                            }
                        }
                    }
                } else {
                    activity.runOnUiThread {
                        remoteStatus.text = "Не вдалося завантажити список релізів (код $code). Доступна офлайн-історія нижче."
                    }
                }
            } catch (_: Exception) {
                activity.runOnUiThread {
                    remoteStatus.text = "Офлайн-режим: показана збережена історія змін нижче."
                }
            }
        }.start()
    }


    private fun formatChangelogForNotification(raw: String, maxLen: Int = 400): String {
        val cleaned = raw
            .replace(Regex("(?m)^#{1,6}\\s*"), "")
            .replace("**", "")
            .replace(Regex("\\n{3,}"), "\\n\\n")
            .trim()
        if (cleaned.isEmpty()) return ""
        return if (cleaned.length <= maxLen) cleaned else cleaned.take(maxLen - 1).trimEnd() + "…"
    }

    fun openUpdateDialogFromIntent(activity: Activity) {
        val (_, currentVer) = getCurrentVersion(activity)
        val tag = Prefs.getLatestKnownTag(activity)
        val buildCode = Prefs.getLatestKnownBuild(activity)
        val changelog = Prefs.getLatestKnownChangelog(activity)
        if (tag.isNotEmpty() && buildCode > 0L) {
            val info = ReleaseInfo(
                tagName = tag,
                buildCode = buildCode,
                apkUrl = "https://github.com/polyakovolega-ai/odesa-svitlo-app/releases/latest/download/odesa-svitlo.apk",
                changelog = changelog,
                publishedDate = ""
            )
            showUpdateDialog(activity, currentVer, info)
        } else {
            checkForUpdates(activity, silent = false)
        }
    }

    private fun showUpdateDialog(activity: Activity, currentVer: String, info: ReleaseInfo) {
        val scale = Prefs.getFontScalePercent(activity) / 100f
        fun sp(base: Float) = base * scale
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
            text = "Доступне оновлення ${info.tagName}"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = sp(18f)
            setTypeface(null, Typeface.BOLD)
        })

        val statusView = TextView(activity).apply {
            text = "Поточна версія: v$currentVer → ${info.tagName}"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = sp(13f)
            setPadding(0, dp(6), 0, dp(12))
        }
        card.addView(statusView)

        if (info.changelog.isNotEmpty()) {
            val notesBox = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = bg("#0F172A", "#1E293B", 14)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(14) }
            }
            notesBox.addView(TextView(activity).apply {
                text = "ЩО НОВОГО:"
                setTextColor(Color.parseColor("#F59E0B"))
                textSize = sp(11f)
                setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, 0, dp(4))
            })
            notesBox.addView(TextView(activity).apply {
                text = info.changelog
                setTextColor(Color.parseColor("#E2E8F0"))
                textSize = sp(13f)
            })
            card.addView(notesBox)
        }

        // Блок шкали прогресу завантаження
        val progressBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = bg("#0F172A", "#1E293B", 14)
            setPadding(dp(12), dp(10), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }

        val progressLabelsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }

        val pctLabel = TextView(activity).apply {
            text = "Підготовка: 0%"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = sp(12.5f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val sizeLabel = TextView(activity).apply {
            text = ""
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = sp(12f)
        }

        progressLabelsRow.addView(pctLabel)
        progressLabelsRow.addView(sizeLabel)
        progressBox.addView(progressLabelsRow)

        val trackBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(6).toFloat()
            setColor(Color.parseColor("#1E293B"))
        }
        val fillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(6).toFloat()
            setColor(Color.parseColor("#F59E0B"))
        }
        val progressClip = ClipDrawable(fillBg, Gravity.START, ClipDrawable.HORIZONTAL)
        val layerDrawable = LayerDrawable(arrayOf(trackBg, progressClip)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }

        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressDrawable = layerDrawable
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(10)
            )
        }
        progressBox.addView(progressBar)
        card.addView(progressBox)

        val btnRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

        val btnLater = TextView(activity).apply {
            text = "Пізніше"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = sp(14f)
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
            textSize = sp(14f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = bg("#F59E0B", "#F59E0B", 14)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f)
        }

        btnRow.addView(btnLater)
        btnRow.addView(btnUpdate)
        card.addView(btnRow)

        val scroll = ScrollView(activity).apply { addView(card) }
        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(scroll)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }

        val cancelled = AtomicBoolean(false)
        var isDownloading = false
        var downloadedApkFile: File? = null

        btnLater.setOnClickListener {
            if (isDownloading) {
                cancelled.set(true)
            }
            dialog.dismiss()
        }

        btnUpdate.setOnClickListener {
            if (!ensureInstallPermission(activity)) return@setOnClickListener

            val readyFile = downloadedApkFile
            if (readyFile != null && readyFile.exists()) {
                launchPackageInstaller(activity, readyFile, pctLabel)
                return@setOnClickListener
            }

            isDownloading = true
            cancelled.set(false)
            dialog.setCancelable(false)

            progressBox.visibility = View.VISIBLE
            progressBar.progress = 0
            pctLabel.text = "Завантаження: 0%"
            pctLabel.setTextColor(Color.parseColor("#F8FAFC"))
            sizeLabel.text = ""

            btnUpdate.isEnabled = false
            btnUpdate.alpha = 0.55f
            btnUpdate.text = "Завантаження..."
            btnLater.text = "Скасувати"

            downloadApkWithProgress(
                activity = activity,
                apkUrl = info.apkUrl,
                cancelled = cancelled,
                onProgress = { pct, downloadedBytes, totalBytes ->
                    if (totalBytes > 0) {
                        progressBar.isIndeterminate = false
                        progressBar.progress = pct
                        pctLabel.text = "Завантаження: $pct%"
                        sizeLabel.text = String.format(
                            Locale.US,
                            "%.1f / %.1f МБ",
                            downloadedBytes / 1048576.0,
                            totalBytes / 1048576.0
                        )
                    } else {
                        progressBar.isIndeterminate = true
                        pctLabel.text = "Завантаження..."
                        sizeLabel.text = String.format(Locale.US, "%.1f МБ", downloadedBytes / 1048576.0)
                    }
                },
                onComplete = { file ->
                    isDownloading = false
                    downloadedApkFile = file
                    dialog.setCancelable(true)

                    progressBar.isIndeterminate = false
                    progressBar.progress = 100
                    pctLabel.text = "✓ Завантажено: 100%"
                    pctLabel.setTextColor(Color.parseColor("#34D399"))
                    sizeLabel.text = String.format(Locale.US, "%.1f МБ", file.length() / 1048576.0)

                    btnUpdate.isEnabled = true
                    btnUpdate.alpha = 1f
                    btnUpdate.text = "Встановити"
                    btnLater.text = "Закрити"

                    launchPackageInstaller(activity, file, pctLabel)
                },
                onError = { errMsg ->
                    isDownloading = false
                    dialog.setCancelable(true)

                    pctLabel.text = errMsg
                    pctLabel.setTextColor(Color.parseColor("#F87171"))

                    btnUpdate.isEnabled = true
                    btnUpdate.alpha = 1f
                    btnUpdate.text = "Повторити"
                    btnLater.text = "Закрити"
                }
            )
        }

        dialog.show()
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.90).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun ensureInstallPermission(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            Toast.makeText(
                activity,
                "Увімкніть «Дозволити з цього джерела» для «Світло Одеса» і поверніться назад",
                Toast.LENGTH_LONG
            ).show()
            try {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")
                    )
                )
            } catch (_: Exception) {
                try {
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
                } catch (_: Exception) {
                    Toast.makeText(
                        activity,
                        "Налаштування → Додатки → Світло Одеса → Встановлення невідомих додатків",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            return false
        }
        return true
    }

    private fun downloadApkWithProgress(
        activity: Activity,
        apkUrl: String,
        cancelled: AtomicBoolean,
        onProgress: (pct: Int, downloadedBytes: Long, totalBytes: Long) -> Unit,
        onComplete: (File) -> Unit,
        onError: (String) -> Unit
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
                    setRequestProperty("Accept-Encoding", "identity")
                }

                val total = conn.contentLength.toLong()
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(8192)
                        var downloaded = 0L
                        var read: Int
                        var lastUiTime = 0L

                        while (input.read(buf).also { read = it } != -1) {
                            if (cancelled.get()) {
                                conn.disconnect()
                                return@Thread
                            }
                            output.write(buf, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastUiTime >= 80L || (total > 0 && downloaded == total)) {
                                lastUiTime = now
                                val pct = if (total > 0) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else -1
                                activity.runOnUiThread {
                                    if (!activity.isFinishing && !activity.isDestroyed) {
                                        onProgress(pct, downloaded, total)
                                    }
                                }
                            }
                        }
                    }
                }
                conn.disconnect()

                if (!cancelled.get()) {
                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            onComplete(outFile)
                        }
                    }
                }
            } catch (e: Throwable) {
                if (!cancelled.get()) {
                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            onError("Помилка завантаження: ${e.javaClass.simpleName}")
                        }
                    }
                }
            }
        }.start()
    }

    private fun launchPackageInstaller(activity: Activity, apkFile: File, statusLabel: TextView) {
        Thread {
            try {
                val installer = activity.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val sessionId = installer.createSession(params)
                val session = installer.openSession(sessionId)

                apkFile.inputStream().use { input ->
                    session.openWrite("odesa_svitlo_update", 0, apkFile.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }

                val callbackIntent = Intent(activity, UpdateInstallReceiver::class.java).apply {
                    action = UpdateInstallReceiver.ACTION_INSTALL_STATUS
                }
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(activity, sessionId, callbackIntent, flags)

                session.commit(pendingIntent.intentSender)
                session.close()
            } catch (e: Throwable) {
                activity.runOnUiThread {
                    statusLabel.text = "Помилка встановлення: ${e.javaClass.simpleName}"
                    statusLabel.setTextColor(Color.parseColor("#F87171"))
                }
            }
        }.start()
    }
} 
