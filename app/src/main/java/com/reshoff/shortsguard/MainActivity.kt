package com.reshoff.shortsguard

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
        }
        layout.addView(TextView(this).apply { setText(R.string.intro); textSize = 16f })
        layout.addView(Button(this).apply {
            setText(R.string.open_settings)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        })
        setContentView(layout)

        checkForUpdate()
    }

    /**
     * Asks GitHub for the latest release ("apk-<n>" tag). If n is newer than this
     * build's versionCode, shows a popup that opens the APK download in the browser.
     * Only the public release info is read; nothing about the user is sent.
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
