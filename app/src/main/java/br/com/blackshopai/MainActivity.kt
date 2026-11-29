package br.com.blackshopai

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JavascriptInterface
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import java.io.File
import java.util.Locale

class MainActivity : Activity() {
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserRequestCode = 1001
    private var textToSpeech: TextToSpeech? = null
    private var webViewRef: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        textToSpeech = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech?.language = Locale("pt", "BR")
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == "black-shop-audio") {
                            val audioFile = File(cacheDir, "black-shop-voice.wav")
                            if (audioFile.exists()) {
                                val encoded = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
                                runOnUiThread { webViewRef?.evaluateJavascript("window.onBlackAudioReady && window.onBlackAudioReady('" + encoded + "')", null) }
                            } else {
                                runOnUiThread { webViewRef?.evaluateJavascript("window.onBlackAudioError && window.onBlackAudioError('Arquivo de áudio não foi criado')", null) }
                            }
                        }
                    }
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == "black-shop-audio") runOnUiThread {
                            webViewRef?.evaluateJavascript("window.onBlackAudioError && window.onBlackAudioError('Falha na síntese de voz')", null)
                        }
                    }
                })
            }
        }
        webViewRef = web
                web.addJavascriptInterface(object {
            @JavascriptInterface
            fun speak(text: String) {
                runOnUiThread {
                    val safeText = text.take(1800)
                    textToSpeech?.speak(safeText, TextToSpeech.QUEUE_FLUSH, null, "black-shop-voice")
                }
            }
            @JavascriptInterface
            fun synthesize(text: String) {
                runOnUiThread {
                    val safeText = text.take(1800)
                    val target = File(cacheDir, "black-shop-voice.wav")
                    if (target.exists()) target.delete()
                    val result = textToSpeech?.synthesizeToFile(safeText, android.os.Bundle(), target, "black-shop-audio")
                    if (result != TextToSpeech.SUCCESS) {
                        webViewRef?.evaluateJavascript("window.onBlackAudioError && window.onBlackAudioError('Não foi possível gerar a narração neste aparelho')", null)
                    }
                }
            }
            @JavascriptInterface
            fun saveVideo(base64: String, requestedName: String, requestedMime: String) {
                Thread {
                    var savedUri: Uri? = null
                    try {
                        if (base64.length > 42_000_000) throw IllegalArgumentException("Vídeo muito grande para salvar")
                        val mime = if (requestedMime == "video/mp4") "video/mp4" else "video/webm"
                        val extension = if (mime == "video/mp4") ".mp4" else ".webm"
                        val cleanName = requestedName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                            .removeSuffix(".mp4").removeSuffix(".webm").take(80) + extension
                        val bytes = Base64.decode(base64, Base64.DEFAULT)
                        val values = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
                            put(MediaStore.MediaColumns.MIME_TYPE, mime)
                            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BLACK SHOP AI")
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                        savedUri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                            ?: throw IllegalStateException("Não foi possível criar o arquivo")
                        contentResolver.openOutputStream(savedUri!!)?.use { it.write(bytes) }
                            ?: throw IllegalStateException("Não foi possível gravar o vídeo")
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        contentResolver.update(savedUri!!, values, null, null)
                        runOnUiThread { webViewRef?.evaluateJavascript("window.onBlackVideoSaved && window.onBlackVideoSaved(true, 'Vídeo salvo em Downloads/BLACK SHOP AI')", null); Toast.makeText(this@MainActivity, "Vídeo salvo em Downloads/BLACK SHOP AI", Toast.LENGTH_LONG).show() }
                    } catch (e: Exception) {
                        savedUri?.let { try { contentResolver.delete(it, null, null) } catch (_: Exception) {} }
                        runOnUiThread { val message = e.message ?: "desconhecido"; val safeMessage = org.json.JSONObject.quote(message); webViewRef?.evaluateJavascript("window.onBlackVideoSaved && window.onBlackVideoSaved(false, " + safeMessage + ")", null); Toast.makeText(this@MainActivity, "Erro ao salvar vídeo: " + message, Toast.LENGTH_LONG).show() }
                    }
                }.start()
            }
            @JavascriptInterface
            fun stop() {
                runOnUiThread { textToSpeech?.stop() }
            }
         }, "BLACKNative")
        web.webViewClient = WebViewClient()
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                return try {
                    val intent = fileChooserParams?.createIntent()
                        ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            type = "image/*"
                            addCategory(Intent.CATEGORY_OPENABLE)
                        }
                    startActivityForResult(intent, fileChooserRequestCode)
                    true
                } catch (e: Exception) {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = null
                    false
                }
            }
        }
        setContentView(web)
        web.loadUrl("file:///android_asset/index.html")
    }

    @Deprecated("Deprecated in Android API; retained for WebView file chooser compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == fileChooserRequestCode) {
            val result = if (resultCode == Activity.RESULT_OK) {
                WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            } else null
            filePathCallback?.onReceiveValue(result)
            filePathCallback = null
        }
    }

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        webViewRef?.destroy()
        webViewRef = null
        super.onDestroy()
    }
}
