package vn.tung.giasu

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Nghe liên tục: mỗi khi nhận xong một câu (hoặc hết giờ/lỗi) thì tự nghe lại.
 * Mọi hàm phải gọi trên luồng chính.
 */
class SpeechListener(
    private val ctx: Context,
    private val onText: (String) -> Unit,
) : RecognitionListener {

    private var rec: SpeechRecognizer? = null
    private var active = false
    private val main = Handler(Looper.getMainLooper())

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(ctx)

    private val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "vi-VN")
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
    }

    fun start() {
        active = true
        if (rec == null) create()
        begin()
    }

    fun stop() {
        active = false
        main.removeCallbacksAndMessages(null)
        rec?.cancel()
    }

    fun destroy() {
        stop()
        rec?.destroy()
        rec = null
    }

    private fun create() {
        rec = SpeechRecognizer.createSpeechRecognizer(ctx).also { it.setRecognitionListener(this) }
    }

    private fun begin() {
        if (!active) return
        try {
            rec?.startListening(intent)
        } catch (e: Exception) {
            restart(1000, recreate = true)
        }
    }

    private fun restart(delayMs: Long, recreate: Boolean = false) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed({
            if (!active) return@postDelayed
            if (recreate) {
                rec?.destroy()
                create()
            }
            begin()
        }, delayMs)
    }

    override fun onResults(results: Bundle?) {
        val text = results
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
        // Đặt lịch nghe lại trước; nếu onText() gọi stop() thì lịch này bị huỷ.
        if (active) restart(50)
        if (!text.isNullOrBlank()) onText(text)
    }

    override fun onError(error: Int) {
        if (!active) return
        when (error) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> active = false
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_CLIENT -> restart(500, recreate = true)
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER -> restart(2000)
            else -> restart(100) // hết giờ im lặng, không nghe rõ...
        }
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}
}
