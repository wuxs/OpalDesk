package io.github.lengsukq.opalcast.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.provider.Settings
import io.github.lengsukq.opalcast.BuildConfig
import java.lang.ref.WeakReference
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.io.ByteArrayOutputStream
import org.json.JSONArray

internal object CastUpdate {
    private const val ROOT = "https://github.com/lengsukq/OpalDesk/releases/download/"
    private const val API = "https://api.github.com/repos/lengsukq/OpalDesk/releases?per_page=100"
    private const val MAX_APK = 256L * 1024 * 1024
    private val jobs = CastUpdateJobs<NetworkOperation>()
    private class NetworkOperation(activity: Activity) {
        val owner = WeakReference(activity)
        val cancelled = AtomicBoolean(false)
        private val connection = AtomicReference<HttpURLConnection?>()
        fun attach(conn: HttpURLConnection) {
            connection.set(conn)
            if (cancelled.get()) { close(conn); error("Cancelled") }
        }
        fun close(conn: HttpURLConnection) {
            connection.compareAndSet(conn, null)
            conn.disconnect()
        }
        fun cancel() {
            if (!cancelled.compareAndSet(false, true)) return
            // Disconnect may block on some Android HTTP implementations; do
            // not run it on the UI thread.
            connection.get()?.let { conn -> Thread { runCatching { conn.disconnect() } }.start() }
        }
    }
    fun cancel(activity: Activity) {
        jobs.current?.takeIf { it.owner.get() === activity }?.cancel()
    }
    private val stable = Regex("^v?(\\d{1,6})\\.(\\d{1,6})\\.(\\d{1,6})$")
    internal data class Release(val version: String, val name: String, val url: String, val size: Long, val digest: String, val notes: String)

    private fun parts(value: String): List<Int>? = stable.matchEntire(value)?.groupValues?.drop(1)?.map { it.toInt() }
    internal fun compare(a: String, b: String): Int {
        val left = parts(a) ?: return -1
        val right = parts(b) ?: return -1
        for (i in 0..2) if (left[i] != right[i]) return left[i].compareTo(right[i])
        return 0
    }

    private fun connection(raw: String, operation: NetworkOperation): HttpURLConnection {
        var url = URL(raw)
        repeat(6) {
            check(!operation.cancelled.get())
            require(url.protocol == "https" && url.port in listOf(-1, 443) && url.userInfo == null &&
                url.host.lowercase(Locale.US) in setOf("api.github.com", "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com", "github-releases.githubusercontent.com"))
            val conn = url.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.setRequestProperty("User-Agent", "OpalCast/${BuildConfig.VERSION_NAME}")
            operation.attach(conn)
            val status = try { conn.responseCode } catch (e: Throwable) { operation.close(conn); throw e }
            if (status in 300..399) {
                val next = conn.getHeaderField("Location")
                operation.close(conn)
                url = URL(url, requireNotNull(next))
            } else if (status == 200) return conn
            else { operation.close(conn); error("HTTP $status") }
        }
        error("Too many redirects")
    }

    private fun findRelease(operation: NetworkOperation): Release? {
        val conn = connection(API, operation)
        val json = try {
            conn.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    check(!operation.cancelled.get())
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(n <= 8 * 1024 * 1024 - output.size())
                    output.write(buffer, 0, n)
                }
                output.toString("UTF-8")
            }
        } finally { operation.close(conn) }
        val items = JSONArray(json)
        var best: Release? = null
        for (i in 0 until items.length()) {
            val release = items.getJSONObject(i)
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
            val tag = release.optString("tag_name")
            if (compare(tag, BuildConfig.VERSION_NAME) <= 0) continue
            val assets = release.optJSONArray("assets") ?: continue
            val name = "OpalCast_${tag}.apk"
            for (j in 0 until assets.length()) {
                val asset = assets.getJSONObject(j)
                val digest = asset.optString("digest").removePrefix("sha256:").lowercase(Locale.US)
                val size = asset.optLong("size")
                val url = ROOT + tag + "/" + name
                if (asset.optString("name") != name || asset.optString("browser_download_url") != url ||
                    !digest.matches(Regex("[0-9a-f]{64}")) || size !in 1..MAX_APK) continue
                if (best == null || compare(tag, best.version) > 0) {
                    best = Release(tag, name, url, size, digest, release.optString("body").take(2500))
                }
            }
        }
        return best
    }

    private fun Activity.zh() = resources.configuration.locale.language == "zh"
    private fun Activity.t(zh: String, en: String) = if (zh()) zh else en
    private fun Activity.alive() = !isFinishing && !isDestroyed

    private fun buildGlassDialog(activity: Activity, cancelable: Boolean): Pair<android.app.Dialog, android.widget.LinearLayout> {
        val pal = OpalCastTheme.resolve(activity)
        val dp = { v: Int -> OpalCastTheme.dp(activity, v) }
        val dlg = android.app.Dialog(activity).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            setCancelable(cancelable)
            setCanceledOnTouchOutside(cancelable)
        }
        val card = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = OpalCastTheme.homeSurface(activity, pal)
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        dlg.setContentView(card)
        dlg.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            val dlgW = (activity.resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(440))
            setLayout(dlgW, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        return dlg to card
    }

    private fun Activity.message(title: String, body: String, accentError: Boolean = false) {
        if (!alive()) return
        val pal = OpalCastTheme.resolve(this)
        val dp = { v: Int -> OpalCastTheme.dp(this, v) }
        val (dlg, card) = buildGlassDialog(this, cancelable = true)
        card.addView(android.widget.TextView(this).apply {
            text = title
            setTextColor(if (accentError) pal.danger else pal.inkPrimary)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        })
        card.addView(android.widget.TextView(this).apply {
            text = body
            setTextColor(pal.inkSecondary)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setLineSpacing(dp(3).toFloat(), 1f)
        }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        card.addView(
            OpalCastTheme.buildPillButton(this, getString(android.R.string.ok), pal.accent, android.graphics.Color.WHITE) {
                dlg.dismiss()
            },
            android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) },
        )
        dlg.show()
    }

    private fun start(activity: Activity, setup: (NetworkOperation) -> Unit) {
        if (!activity.alive()) return
        val operation = NetworkOperation(activity)
        jobs.start(operation) { setup(operation) }
    }

    private fun <T> worker(activity: Activity, operation: NetworkOperation, work: () -> T, done: (Result<T>) -> Unit) {
        Thread {
            jobs.run(operation, work, { callback -> activity.runOnUiThread { callback() } }) { result ->
                if (activity.alive() && !operation.cancelled.get()) done(result)
            }
        }.start()
    }

    fun check(activity: Activity): Unit = start(activity) { operation ->
        val pal = OpalCastTheme.resolve(activity)
        val dp = { v: Int -> OpalCastTheme.dp(activity, v) }
        val (progressDlg, card) = buildGlassDialog(activity, cancelable = true)
        progressDlg.setOnCancelListener { operation.cancel() }
        card.addView(android.widget.TextView(activity).apply {
            text = activity.t("检查更新", "Check for updates")
            setTextColor(pal.inkPrimary)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        })
        card.addView(android.widget.TextView(activity).apply {
            text = activity.t("正在连接发布服务器检查新版本…", "Checking for new releases…")
            setTextColor(pal.inkSecondary)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13.5f)
        }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        card.addView(
            OpalCastTheme.buildPillButton(activity, activity.getString(android.R.string.cancel), pal.chipBg, pal.inkSecondary, pal.border, bold = false) {
                operation.cancel()
                progressDlg.dismiss()
            },
            android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) },
        )
        progressDlg.show()
        worker(activity, operation, { findRelease(operation) }) { result ->
            progressDlg.dismiss()
            result.fold({ release ->
                if (release == null) {
                    activity.message(
                        activity.t("已是最新版本", "Up to date"),
                        activity.t("当前已是最新稳定版本（${BuildConfig.VERSION_NAME}）", "You are on the latest stable release (${BuildConfig.VERSION_NAME})"),
                    )
                } else {
                    showReleaseDialog(activity, release)
                }
            }, {
                activity.message(activity.t("检查失败", "Check failed"), it.localizedMessage ?: "Network error", accentError = true)
            })
        }
    }

    private fun showReleaseDialog(activity: Activity, release: Release) {
        val pal = OpalCastTheme.resolve(activity)
        val dp = { v: Int -> OpalCastTheme.dp(activity, v) }
        val (dlg, card) = buildGlassDialog(activity, cancelable = true)

        val header = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val titleCol = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL }
        titleCol.addView(android.widget.TextView(activity).apply {
            text = activity.t("发现新版本 ${release.version}", "Update ${release.version}")
            setTextColor(pal.inkPrimary)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18.5f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        })
        val sizeMb = String.format(Locale.US, "%.1f MB", release.size / (1024f * 1024f))
        titleCol.addView(android.widget.TextView(activity).apply {
            text = "${BuildConfig.VERSION_NAME} → ${release.version} · $sizeMb"
            setTextColor(pal.inkSecondary)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = android.graphics.Typeface.MONOSPACE
        }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        header.addView(titleCol, android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        header.addView(OpalCastTheme.buildBadge(activity, release.version, pal.accentSoft, pal.accent, pal.accentBorder))
        card.addView(header)

        if (release.notes.isNotBlank()) {
            val notesScroll = android.widget.ScrollView(activity)
            val notesBox = android.widget.LinearLayout(activity).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                background = OpalCastTheme.roundedDrawable(activity, pal.bgElevated, 16, pal.border, 0.8f)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            notesScroll.addView(android.widget.TextView(activity).apply {
                text = release.notes
                setTextColor(pal.inkPrimary)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setLineSpacing(dp(3).toFloat(), 1f)
            })
            notesBox.addView(notesScroll, android.widget.LinearLayout.LayoutParams(-1, -2))
            card.addView(
                notesBox,
                android.widget.LinearLayout.LayoutParams(-1, dp(190)).apply { topMargin = dp(12) },
            )
        }

        val btnRow = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        btnRow.addView(
            OpalCastTheme.buildPillButton(activity, activity.getString(android.R.string.cancel), pal.chipBg, pal.inkSecondary, pal.border, bold = false) {
                dlg.dismiss()
            },
            android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10) },
        )
        btnRow.addView(
            OpalCastTheme.buildPillButton(activity, activity.t("下载并安装", "Download & Install"), pal.accent, android.graphics.Color.WHITE) {
                dlg.dismiss()
                download(activity, release)
            },
            android.widget.LinearLayout.LayoutParams(0, -2, 1.35f),
        )
        card.addView(btnRow, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        dlg.show()
    }

    private fun download(activity: Activity, release: Release): Unit = start(activity) { operation ->
        val cancelled = operation.cancelled
        val pal = OpalCastTheme.resolve(activity)
        val dp = { v: Int -> OpalCastTheme.dp(activity, v) }
        val (progressDlg, card) = buildGlassDialog(activity, cancelable = false)
        progressDlg.setOnCancelListener { operation.cancel() }
        card.addView(android.widget.TextView(activity).apply {
            text = activity.t("正在下载更新 ${release.version}", "Downloading ${release.version}")
            setTextColor(pal.inkPrimary)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        })
        val pctLabel = android.widget.TextView(activity).apply {
            text = "0%"
            setTextColor(pal.accent)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = android.graphics.Typeface.MONOSPACE
        }
        card.addView(pctLabel, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val progressBar = android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        card.addView(progressBar, android.widget.LinearLayout.LayoutParams(-1, dp(10)).apply { topMargin = dp(8) })
        card.addView(
            OpalCastTheme.buildPillButton(activity, activity.t("取消下载", "Cancel download"), pal.dangerSoft, pal.danger, pal.danger, bold = true) {
                operation.cancel()
                progressDlg.dismiss()
            },
            android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) },
        )
        progressDlg.show()
        worker(activity, operation, {
            val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
            val partial = File(dir, "update.part.apk")
            val target = File(dir, "update.apk")
            try {
                partial.delete()
                val hash = MessageDigest.getInstance("SHA-256")
                val conn = connection(release.url, operation)
                var total = 0L
                var last = -1
                try {
                    conn.inputStream.use { input ->
                        partial.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                check(!cancelled.get())
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                check(total <= release.size)
                                hash.update(buffer, 0, n)
                                output.write(buffer, 0, n)
                                val percent = (total * 100 / release.size).toInt()
                                if (percent != last) {
                                    last = percent
                                    activity.runOnUiThread {
                                        if (activity.alive() && progressDlg.isShowing) {
                                            progressBar.progress = percent
                                            pctLabel.text = "$percent%"
                                        }
                                    }
                                }
                            }
                        }
                    }
                } finally { operation.close(conn) }
                check(!cancelled.get() && total == release.size)
                check(hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == release.digest)
                verifyPackage(activity, partial)
                check(!cancelled.get())
                // Both files live in the same private cache directory. Do not
                // delete a previously verified installer before publication.
                check(partial.renameTo(target))
            } finally {
                partial.delete()
            }
        }) { result ->
            progressDlg.dismiss()
            result.fold({ install(activity) }, {
                activity.message(activity.t("下载或校验失败", "Download or verification failed"), it.localizedMessage ?: "Verification failed", accentError = true)
            })
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(activity: Activity, file: File) {
        val pm = activity.packageManager
        val candidate = requireNotNull(pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES))
        val current = pm.getPackageInfo(activity.packageName, PackageManager.GET_SIGNATURES)
        check(candidate.packageName == activity.packageName && candidate.versionCode > current.versionCode)
        val expected = current.signatures?.toSet().orEmpty()
        check(expected.isNotEmpty() && candidate.signatures?.toSet() == expected)
    }

    private fun install(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            val pal = OpalCastTheme.resolve(activity)
            val dp = { v: Int -> OpalCastTheme.dp(activity, v) }
            val (dlg, card) = buildGlassDialog(activity, cancelable = true)
            card.addView(android.widget.TextView(activity).apply {
                text = activity.t("允许安装更新", "Allow update installation")
                setTextColor(pal.inkPrimary)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            })
            card.addView(android.widget.TextView(activity).apply {
                text = activity.t("请在系统设置允许此应用安装未知来源应用，返回后点击继续安装。", "Allow installs from this app in system settings, then return and select Install downloaded update.")
                setTextColor(pal.inkSecondary)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setLineSpacing(dp(3).toFloat(), 1f)
            }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            val btnRow = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
            btnRow.addView(
                OpalCastTheme.buildPillButton(activity, activity.getString(android.R.string.cancel), pal.chipBg, pal.inkSecondary, pal.border, bold = false) {
                    dlg.dismiss()
                },
                android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10) },
            )
            btnRow.addView(
                OpalCastTheme.buildPillButton(activity, activity.t("打开设置", "Open settings"), pal.accent, android.graphics.Color.WHITE) {
                    dlg.dismiss()
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
                },
                android.widget.LinearLayout.LayoutParams(0, -2, 1.3f),
            )
            card.addView(btnRow, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            dlg.show()
            return
        }
        val uri = Uri.parse("content://${activity.packageName}.updates/update.apk")
        runCatching {
            activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { activity.message(activity.t("无法启动安装器", "Cannot open installer"), it.localizedMessage ?: "", accentError = true) }
    }

    fun installCached(activity: Activity) = start(activity) { operation ->
        worker(activity, operation, { verifyPackage(activity, File(activity.cacheDir, "updates/update.apk")) }) { result ->
            if (result.isSuccess) install(activity)
            else activity.message(activity.t("软件更新", "Software update"), activity.t("没有可安装的已下载更新。", "No valid downloaded update."))
        }
    }
}

/** Grants read-only access to the one verified installer, never arbitrary cache paths. */
class CastUpdateProvider : ContentProvider() {
    override fun onCreate() = true
    private fun file(uri: Uri): File {
        require(uri.path == "/update.apk")
        return File(requireNotNull(context).cacheDir, "updates/update.apk")
    }
    override fun getType(uri: Uri) = "application/vnd.android.package-archive"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        require(mode == "r")
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = file(uri)
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {
            addRow(columns.map<String, Any?> { when (it) { OpenableColumns.DISPLAY_NAME -> f.name; OpenableColumns.SIZE -> f.length(); else -> null } }.toTypedArray())
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}
