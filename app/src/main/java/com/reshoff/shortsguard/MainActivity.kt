package com.reshoff.shortsguard

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {

    private lateinit var statusView: TextView
    private lateinit var fallbackLabel: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            renderStatus()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad * 2, pad, pad)
        }
        layout.addView(TextView(this).apply { setText(R.string.intro); textSize = 16f })
        layout.addView(Button(this).apply {
            setText(R.string.open_settings)
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })

        // Time fallback: lock after the same video has been on screen this long.
        val prefs = getSharedPreferences(ShortsAccessibilityService.PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getInt(
            ShortsAccessibilityService.KEY_FALLBACK_SEC,
            ShortsAccessibilityService.DEFAULT_FALLBACK_SEC
        )
        fallbackLabel = TextView(this).apply { textSize = 15f; setPadding(0, pad, 0, 0) }
        layout.addView(fallbackLabel)
        layout.addView(SeekBar(this).apply {
            max = 29 // 30..320 seconds in steps of 10
            progress = ((saved - 30) / 10).coerceIn(0, 29)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val sec = 30 + p * 10
                    updateFallbackLabel(sec)
                    if (fromUser) prefs.edit()
                        .putInt(ShortsAccessibilityService.KEY_FALLBACK_SEC, sec).apply()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
        updateFallbackLabel(30 + ((saved - 30) / 10).coerceIn(0, 29) * 10)

        statusView = TextView(this).apply { textSize = 14f; setPadding(0, pad, 0, 0) }
        layout.addView(statusView)
        setContentView(layout)

        checkForUpdate()
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresh)
    }

    private fun updateFallbackLabel(sec: Int) {
        fallbackLabel.text = getString(R.string.fallback_label, sec)
    }

    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains("$packageName/")
    }

    /** Shows what the service currently sees, so detection problems can be diagnosed. */
    private fun renderStatus() {
        val p = getSharedPreferences(ShortsAccessibilityService.PREFS, Context.MODE_PRIVATE)
        val age = (System.currentTimeMillis() - p.getLong(ShortsAccessibilityService.KEY_UPDATED, 0)) / 1000
        val alive = isServiceEnabled() && age < 5
        statusView.text = buildString {
            appendLine("Service enabled: ${if (isServiceEnabled()) "YES" else "NO"}")
            appendLine("Service running: ${if (alive) "YES" else "NO / idle"}")
            appendLine("Last app seen: ${p.getString(ShortsAccessibilityService.KEY_PKG, "") ?: ""}")
            appendLine("Short screen detected: ${if (p.getBoolean(ShortsAccessibilityService.KEY_SHORT, false)) "YES" else "NO"}")
            appendLine("Progress bar readable: ${if (p.getBoolean(ShortsAccessibilityService.KEY_PROGRESS, false)) "YES" else "NO"}")
            appendLine("Loops counted: ${p.getInt(ShortsAccessibilityService.KEY_WRAPS, 0)} / 4")
            append("Seconds on same video: ${p.getLong(ShortsAccessibilityService.KEY_SECONDS, 0)}")
        }
    }

    /**
     * Asks GitHub for the latest release ("apk-<n>" tag). If n is newer than this
     * build's versionCode, shows a popup that opens the APK download in the browser.
     */
    private fun checkForUpdate() {
        Thread {
            try {
                val conn = URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                if (conn.responseCode != 200) return@Thread
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })

                val latest = json.getString("tag_name").removePrefix("apk-").toIntOrNull()
                    ?: return@Thread
                val current = packageManager.getPackageInfo(packageName, 0).longVersionCode
                if (latest <= current) return@Thread

                val assets = json.getJSONArray("assets")
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.getString("name").endsWith(".apk")) {
                        apkUrl = a.getString("browser_download_url")
                        break
                    }
                }
                val url = apkUrl ?: json.getString("html_url")
                runOnUiThread { if (!isFinishing) showUpdateDialog(url) }
            } catch (_: Exception) {
                // Offline or rate-limited: silently skip, try again next launch.
            }
        }.start()
    }

    private fun showUpdateDialog(url: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.update_title)
            .setMessage(R.string.update_message)
            .setPositiveButton(R.string.update_now) { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private companion object {
        const val LATEST_RELEASE_API =
            "https://api.github.com/repos/mdamirhamza-0000/5xreshoff/releases/latest"
    }
}
