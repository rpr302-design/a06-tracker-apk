package com.rehli.a06tracker

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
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
    private var activeRingtone: Ringtone? = null

    private val gasUrl = "https://script.google.com/macros/s/AKfycbz8brOQBsi2VmibosiadE4-y9xo_yaKoxrnrkI4J58hMVTUO8J9OYxzUyMsWkL2bzGtJg/exec"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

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
                emailSent = false
                statusText.text = "✅ तेज़ अलार्म टेस्ट + अलर्ट रीसेट"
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

    private fun checkDeviceStatus() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                val extractScript = """
                    (function() {
                        var text = document.body ? document.body.innerText : "";
                        var html = document.documentElement ? document.documentElement.innerHTML : "";
                        var href = window.location.href || "";
                        var coordMatch = (href + " " + html).match(/(-?\d{1,2}\.\d{5,}),\s*(-?\d{1,3}\.\d{5,})/);
                        var mapLink = coordMatch
                            ? ("https://www.google.com/maps?q=" + coordMatch[1] + "," + coordMatch[2])
                            : href;
                        return JSON.stringify({
                            text: text,
                            map: mapLink,
                            lat: coordMatch ? coordMatch[1] : "",
                            lng: coordMatch ? coordMatch[2] : ""
                        });
                    })();
                """.trimIndent()

                webView.evaluateJavascript(extractScript) { rawJson ->
                    if (rawJson.isNullOrEmpty() || rawJson == "null") {
                        handler.postDelayed(this, 4000)
                        return@evaluateJavascript
                    }

                    try {
                        val unescaped = if (rawJson.startsWith("\"") && rawJson.endsWith("\"")) {
                            org.json.JSONTokener(rawJson).nextValue().toString()
                        } else {
                            rawJson
                        }
                        val obj = org.json.JSONObject(unescaped)
                        val text = obj.optString("text", "")
                        val mapLink = obj.optString("map", "https://www.google.com/android/find/")
                        val lat = obj.optString("lat", "")
                        val lng = obj.optString("lng", "")

                        val hasBattery = Regex("""\b(100|[1-9]?[0-9])\s*%""").containsMatchIn(text)
                        val isJustNow = Regex("""last seen just now|अभी देखा गया|SIM\s*[12]""", RegexOption.IGNORE_CASE).containsMatchIn(text)

                        if (hasBattery || isJustNow) {
                            statusText.text = "🚨 लोकेशन/ऑनलाइन मिला! अलर्ट भेजा जा रहा है"
                            playLoudAlarm()
                            if (!emailSent) {
                                emailSent = true
                                val timeNow = SimpleDateFormat("dd-MM-yyyy hh:mm:ss a", Locale.getDefault()).format(Date())
                                val cleanSnippet = text.replace(Regex("""\s+"""), " ").trim().take(280)
                                val coordPart = if (lat.isNotEmpty() && lng.isNotEmpty()) "GPS: $lat, $lng | " else ""
                                val messageSummary = "समय: $timeNow | ${coordPart}विवरण: $cleanSnippet"
                                sendGmailAlert(messageSummary, mapLink)
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                handler.postDelayed(this, 4000)
            }
        }, 5000)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onStop() {
        super.onStop()
        CookieManager.getInstance().flush()
    }

    private fun playLoudAlarm() {
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val maxAlarmVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxAlarmVol, 0)

            activeRingtone?.stop()
            var alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            if (alarmUri == null) {
                alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            }

            val rt = RingtoneManager.getRingtone(applicationContext, alarmUri)
            if (rt != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    rt.audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    rt.isLooping = false
                }
                rt.play()
                activeRingtone = rt

                handler.postDelayed({
                    try {
                        rt.stop()
                    } catch (_: Exception) {
                    }
                }, 8000)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun sendGmailAlert(messageText: String, mapLink: String) {
        thread {
            try {
                val encStatus = URLEncoder.encode("ONLINE_DETECTED", "UTF-8")
                val encLoc = URLEncoder.encode(messageText, "UTF-8")
                val encMap = URLEncoder.encode(mapLink, "UTF-8")
                val fullUrl = "$gasUrl?status=$encStatus&location=$encLoc&map=$encMap"

                val url = URL(fullUrl)
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                conn.inputStream.bufferedReader().readText()
                conn.disconnect()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
