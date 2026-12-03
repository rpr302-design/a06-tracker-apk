package com.rehli.a06tracker

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var statusText: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var emailSent = false

    private val gasUrl = "https://script.google.com/macros/s/AKfycbz8brOQBsi2VmibosiadE4-y9xo_yaKoxrnrkI4J58hMVTUO8J9OYxzUyMsWkL2bzGtJg/exec"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Android 13+ के लिए नोटिफ़िकेशन अनुमति मांगें और बैकग्राउंड सर्विस शुरू करें
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }
        val serviceIntent = Intent(this, TrackerService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }

        // मुख्य लेआउट (ऊपर कंट्रोल बार + नीचे Find Hub)
        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#1E293B"))
            setPadding(24, 18, 24, 18)
            gravity = Gravity.CENTER_VERTICAL
        }

        statusText = TextView(this).apply {
            text = "⏳ ट्रैकर सक्रिय — लॉगिन करें"
            setTextColor(Color.WHITE)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val testBtn = Button(this).apply {
            text = "🔊 Test"
            setBackgroundColor(Color.parseColor("#22C55E"))
            setTextColor(Color.BLACK)
            textSize = 12f
            setOnClickListener {
                playLoudAlarm()
                emailSent = false // रीसेट ताकि नया अलर्ट भी जा सके
                statusText.text = "✅ अलार्म टेस्ट पूरा (रीसेट)"
            }
        }

        topBar.addView(statusText)
        topBar.addView(testBtn)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        rootLayout.addView(topBar)
        rootLayout.addView(webView)
        setContentView(rootLayout)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                checkDeviceStatus()
            }
        }

        webView.loadUrl("https://www.google.com/android/find/")
        startAutoRefreshLoop()
    }

    // हर 30 सेकंड में रिफ्रेश
    private fun startAutoRefreshLoop() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                val timeNow = SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date())
                statusText.text = "🔄 चेक: $timeNow"

                webView.evaluateJavascript(
                    """
                    (function() {
                        var btn = document.querySelector('button[aria-label*="Refresh"], button[aria-label*="रीफ़्रेश"]');
                        if (btn) { btn.click(); } else { location.reload(); }
                    })();
                    """.trimIndent(),
                    null
                )
                handler.postDelayed(this, 30000)
            }
        }, 30000)
    }

    // हर 4 सेकंड में किसी भी डिवाइस की बैटरी % या Last seen just now की जाँच
    private fun checkDeviceStatus() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                webView.evaluateJavascript("document.body.innerText") { rawText ->
                    val text = rawText ?: ""
                    val hasBattery = Regex("""\b(100|[1-9]?[0-9])\s*%""").containsMatchIn(text)
                    val isJustNow = Regex("""last seen just now|अभी देखा गया|SIM\s*[12]""", RegexOption.IGNORE_CASE).containsMatchIn(text)

                    if (hasBattery || isJustNow) {
                        statusText.text = "🚨 डिवाइस ऑनलाइन मिल गया!"
                        playLoudAlarm()
                        if (!emailSent) {
                            emailSent = true
                            sendGmailAlert(text.take(350))
                        }
                    }
                }
                handler.postDelayed(this, 4000)
            }
        }, 5000)
    }

    private fun playLoudAlarm() {
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            toneGen.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 2500)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun sendGmailAlert(details: String) {
        thread {
            try {
                val encoded = URLEncoder.encode(details, "UTF-8")
                val url = URL("$gasUrl?status=ONLINE_DETECTED&location=$encoded")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.inputStream.bufferedReader().readText()
                conn.disconnect()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
