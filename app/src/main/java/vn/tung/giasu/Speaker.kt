package vn.tung.giasu

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Đọc to câu trả lời bằng giọng tiếng Việt có sẵn trong máy. */
class Speaker(ctx: Context) : TextToSpeech.OnInitListener {

    private val tts = TextToSpeech(ctx.applicationContext, this)
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    var ready = false
        private set
    var hasVietnamese = false
        private set

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val r = tts.setLanguage(Locale("vi", "VN"))
        hasVietnamese = r >= TextToSpeech.LANG_AVAILABLE
        tts.setSpeechRate(0.95f)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = fire(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = fire(utteranceId)
            override fun onError(utteranceId: String?, errorCode: Int) = fire(utteranceId)
        })
        ready = true
    }

    /**
     * alarm = true: phát qua luồng âm thanh Báo thức, để app có thể tắt tiếng
     * luồng Nhạc (nơi nhiều máy phát tiếng "bíp" khi bắt đầu nghe).
     */
    fun useAlarmStream(alarm: Boolean) {
        if (!ready) return
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(if (alarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
    }

    fun speak(text: String, onDone: () -> Unit) {
        if (!ready) {
            main.post(onDone); return
        }
        val id = UUID.randomUUID().toString()
        callbacks[id] = onDone
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR) fire(id)
    }

    private fun fire(id: String?) {
        if (id == null) return
        callbacks.remove(id)?.let { cb -> main.post { cb() } }
    }

    fun stop() {
        callbacks.clear()
        tts.stop()
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }
}
