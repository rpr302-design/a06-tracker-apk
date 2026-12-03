package com.rehli.a06tracker

import android.annotation.SuppressLint
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val handler = Handler(Looper.getMainLooper())
    private var emailSent = false

    private val gasUrl = "https://script.google.com/macros/s/AKfycbz8brOQBsi2VmibosiadE4-y9xo_yaKoxrnrkI4J58hMVTUO8J9OYxzUyMsWkL2bzGtJg/exec"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // स्क्रीन हमेशा चालू रखें
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        webView = WebView(this)
        setContentView(webView)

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

    // हर 4 सेकंड में बैटरी % या Last seen just now की जाँच
    private fun checkDeviceStatus() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                webView.evaluateJavascript("document.body.innerText") { rawText ->
                    val text = rawText ?: ""
                    val hasBattery = Regex("""\b(100|[1-9]?[0-9])\s*%""").containsMatchIn(text)
                    val isJustNow = Regex("""last seen just now|अभी देखा गया|SIM\s*[12]""", RegexOption.IGNORE_CASE).containsMatchIn(text)

                    if (text.contains("Galaxy A06") && (hasBattery || isJustNow)) {
                        playLoudAlarm()
                        if (!emailSent) {
                            emailSent = true
                            sendGmailAlert(text.take(300))
                        }
                    }
                }
                handler.postDelayed(this, 4000)
            }
        }, 5000)
    }

    private fun playLoudAlarm() {
        val toneGen = ToneGenerator(AudioManager.STREAM_ALARM, 100)
        toneGen.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 2500)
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
