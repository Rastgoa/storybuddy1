package com.storybuddy.kurdish

import android.annotation.SuppressLint
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var webView: WebView
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady: Boolean = false
    @Volatile private var activeVoiceLabel: String = "Android TTS"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this, this)

        webView = WebView(this)
        setContentView(webView)

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = false
        settings.mediaPlaybackRequiresUserGesture = false
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.textZoom = 100

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: android.webkit.WebResourceRequest?
            ): Boolean = true
        }

        webView.addJavascriptInterface(AndroidTTSBridge(), "AndroidTTS")
        webView.loadUrl("file:///android_asset/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript(
                    "(function(){return window.__handleAndroidBack ? window.__handleAndroidBack() : false;})()"
                ) { result ->
                    if (result != "true") {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            ttsReady = false
            return
        }
        val engine = tts ?: return
        val langResult = engine.setLanguage(Locale.US)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.ENGLISH)
        }
        val preferred = engine.voices?.firstOrNull { v ->
            v.locale.language == "en" && !v.isNetworkConnectionRequired && v.quality >= 400
        } ?: engine.voices?.firstOrNull { v ->
            v.locale.language == "en" && !v.isNetworkConnectionRequired
        }
        if (preferred != null) {
            engine.voice = preferred
            activeVoiceLabel = "${preferred.name} (${preferred.locale.toLanguageTag()})"
        } else {
            activeVoiceLabel = "English (${engine.defaultVoice?.locale?.toLanguageTag() ?: "en-US"})"
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                emitJsEvent("start", utteranceId ?: "", 0)
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                emitJsEvent("range", utteranceId ?: "", start)
            }

            override fun onDone(utteranceId: String?) {
                emitJsEvent("done", utteranceId ?: "", 0)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                emitJsEvent("error", utteranceId ?: "", 0)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                emitJsEvent("error", utteranceId ?: "", errorCode)
            }
        })
        ttsReady = true
    }

    private fun emitJsEvent(type: String, id: String, value: Int) {
        val safeType = JSONObject.quote(type)
        val safeId = JSONObject.quote(id)
        webView.post {
            webView.evaluateJavascript(
                "if(window.__onNativeTTS){window.__onNativeTTS($safeType,$safeId,$value);}",
                null
            )
        }
    }

    inner class AndroidTTSBridge {
        @JavascriptInterface
        fun isReady(): Boolean = ttsReady

        @JavascriptInterface
        fun getVoiceLabel(): String = activeVoiceLabel

        @JavascriptInterface
        fun speakWord(word: String, rate: Float) {
            if (!ttsReady) return
            runOnUiThread {
                val engine = tts ?: return@runOnUiThread
                engine.stop()
                engine.setSpeechRate(rate.coerceIn(0.6f, 1.3f))
                engine.setPitch(1.0f)
                engine.speak(word, TextToSpeech.QUEUE_FLUSH, null, "word_${System.currentTimeMillis()}")
            }
        }

        @JavascriptInterface
        fun speakChunk(text: String, rate: Float, utteranceId: String) {
            if (!ttsReady) {
                emitJsEvent("error", utteranceId, -1)
                return
            }
            runOnUiThread {
                val engine = tts ?: return@runOnUiThread
                engine.stop()
                engine.setSpeechRate(rate.coerceIn(0.6f, 1.3f))
                engine.setPitch(1.0f)
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            }
        }

        @JavascriptInterface
        fun stop() {
            runOnUiThread {
                tts?.stop()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        tts?.stop()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        webView.destroy()
        super.onDestroy()
    }
}
