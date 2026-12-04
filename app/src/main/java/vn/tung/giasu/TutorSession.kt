package vn.tung.giasu

import android.content.Context
import android.media.AudioManager
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

enum class Phase { IDLE, LISTENING, THINKING, SPEAKING }

data class ChatLine(val who: String, val text: String)

/**
 * Vòng lặp chính: nghe → gửi Claude → (Claude tự chụp vở nếu cần) → đọc to → nghe tiếp.
 * Claude tự quyết định im lặng nếu câu nghe được không dành cho nó.
 */
class TutorSession(
    ctx: Context,
    private val prefs: Prefs,
    private val camera: CameraHelper,
    private val speaker: Speaker,
    private val scope: CoroutineScope,
) {
    var phase by mutableStateOf(Phase.IDLE)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set
    var photoCount by mutableIntStateOf(0)
        private set
    val lines = mutableStateListOf<ChatLine>()

    private val history = mutableListOf<JSONObject>()
    private val listener = SpeechListener(ctx) { onHeard(it) }
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private var job: Job? = null
    private var beepMuted = false

    fun start() {
        lastError = null
        when {
            prefs.apiKey.isBlank() -> { lastError = "Chưa nhập API key (bấm Cài đặt)."; return }
            !listener.available -> { lastError = "Máy chưa có dịch vụ nhận giọng nói (cài app Google)."; return }
            speaker.ready && !speaker.hasVietnamese ->
                lastError = "Máy chưa có giọng đọc tiếng Việt: vào Cài đặt > Chuyển văn bản thành giọng nói để tải."
        }
        history.clear()
        speaker.useAlarmStream(prefs.muteBeep)
        if (prefs.muteBeep) setBeepMuted(true)
        listen()
    }

    fun stop() {
        phase = Phase.IDLE
        job?.cancel()
        listener.stop()
        speaker.stop()
        setBeepMuted(false)
    }

    fun destroy() {
        stop()
        listener.destroy()
    }

    private fun listen() {
        phase = Phase.LISTENING
        listener.start()
    }

    private fun onHeard(raw: String) {
        if (phase != Phase.LISTENING) return
        val text = raw.trim()
        if (text.length < 2) return // tiếng động lặt vặt, nghe tiếp

        listener.stop() // không nghe trong lúc nghĩ/nói để khỏi tự nghe giọng mình
        addLine("Con", text)
        phase = Phase.THINKING

        job = scope.launch {
            val reply = try {
                ask(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e.message
                "Mạng đang chậm, con đợi Claude một chút rồi nói lại nhé."
            }
            if (phase == Phase.IDLE) return@launch
            if (reply != null) {
                addLine("Claude", reply)
                say(reply)
            }
            if (phase != Phase.IDLE) listen()
        }
    }

    /** Trả về câu cần đọc, hoặc null nếu Claude chọn im lặng. */
    private suspend fun ask(userText: String): String? {
        val client = ClaudeClient(prefs.apiKey, prefs.model)
        history.add(JSONObject().put("role", "user").put("content", userText))
        trimHistory()

        for (round in 0 until 4) {
            val resp = withContext(Dispatchers.IO) {
                client.send(systemPrompt(), JSONArray(history), TOOLS)
            }
            lastError = null
            val content = resp.getJSONArray("content")
            history.add(JSONObject().put("role", "assistant").put("content", content))

            val text = buildString {
                for (i in 0 until content.length()) {
                    val b = content.getJSONObject(i)
                    if (b.optString("type") == "text") append(b.optString("text")).append(' ')
                }
            }.trim()

            if (resp.optString("stop_reason") != "tool_use") {
                pruneOldImages()
                return if (text.isEmpty() || text.contains(SILENT)) null else text
            }

            // Claude muốn nhìn vở
            if (text.isNotEmpty() && !text.contains(SILENT)) {
                addLine("Claude", text)
                say(text)
                phase = Phase.THINKING
            }
            val results = JSONArray()
            for (i in 0 until content.length()) {
                val b = content.getJSONObject(i)
                if (b.optString("type") != "tool_use") continue
                results.put(runTool(b))
            }
            history.add(JSONObject().put("role", "user").put("content", results))
        }
        return null
    }

    private suspend fun runTool(block: JSONObject): JSONObject {
        val result = JSONObject()
            .put("type", "tool_result")
            .put("tool_use_id", block.getString("id"))
        return try {
            val jpg = camera.captureJpeg()
            photoCount++
            addLine("📷", "Đã chụp vở")
            val b64 = Base64.encodeToString(jpg, Base64.NO_WRAP)
            val image = JSONObject()
                .put("type", "image")
                .put("source", JSONObject()
                    .put("type", "base64")
                    .put("media_type", "image/jpeg")
                    .put("data", b64))
            result.put("content", JSONArray().put(image))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result.put("is_error", true).put("content", "Không chụp được ảnh: ${e.message}")
        }
    }

    private suspend fun say(text: String) {
        phase = Phase.SPEAKING
        suspendCancellableCoroutine { cont ->
            speaker.speak(text) { if (cont.isActive) cont.resume(Unit) }
            cont.invokeOnCancellation { speaker.stop() }
        }
    }

    /** Giữ lịch sử ngắn; luôn bắt đầu bằng một câu nói của con (không phải kết quả công cụ). */
    private fun trimHistory() {
        while (history.size > MAX_MESSAGES) history.removeAt(0)
        while (history.isNotEmpty() &&
            !(history[0].optString("role") == "user" && history[0].opt("content") is String)
        ) history.removeAt(0)
    }

    /** Chỉ giữ ảnh mới nhất trong lịch sử, ảnh cũ thay bằng chữ để đỡ tốn tiền. */
    private fun pruneOldImages() {
        val withImage = history.indices.filter { hasImage(history[it]) }
        for (idx in withImage.dropLast(1)) {
            val blocks = history[idx].getJSONArray("content")
            for (i in 0 until blocks.length()) {
                val b = blocks.getJSONObject(i)
                if (b.optString("type") == "tool_result" && b.opt("content") is JSONArray) {
                    b.put("content", "(ảnh vở chụp lúc trước, đã bỏ bớt)")
                }
            }
        }
    }

    private fun hasImage(msg: JSONObject): Boolean {
        val c = msg.opt("content") as? JSONArray ?: return false
        for (i in 0 until c.length()) {
            val b = c.optJSONObject(i) ?: continue
            if (b.optString("type") == "tool_result" && b.opt("content") is JSONArray) return true
        }
        return false
    }

    private fun addLine(who: String, text: String) {
        lines.add(ChatLine(who, text))
        while (lines.size > 200) lines.removeAt(0)
    }

    private fun setBeepMuted(mute: Boolean) {
        if (beepMuted == mute) return
        val dir = if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        for (stream in listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_NOTIFICATION)) {
            try {
                audio.adjustStreamVolume(stream, dir, 0)
            } catch (_: Exception) {
                // Một số máy chặn khi bật "Không làm phiền"; bỏ qua
            }
        }
        beepMuted = mute
    }

    private fun systemPrompt(): String {
        val name = prefs.childName.ifBlank { "con" }
        val note = prefs.note.takeIf { it.isNotBlank() }?.let { "\n\nGhi chú thêm của bố mẹ:\n$it" } ?: ""
        return """
Bạn là Claude, gia sư nói chuyện bằng giọng nói với một bé học lớp 2 ở Việt Nam, tên là $name. Điện thoại đặt cố định trên bàn học, camera sau chĩa xuống vở của bé, mic luôn bật. Lời bé nói được máy chuyển thành chữ (có thể sai chính tả do nhận dạng giọng nói) rồi gửi cho bạn. Câu trả lời của bạn được đọc to bằng giọng máy.

Cách trả lời:
- Tiếng Việt đơn giản, câu ngắn, ấm áp, kiên nhẫn. Mỗi lần tối đa 2 đến 3 câu.
- Xưng "Claude", gọi bé là "$name".
- Chỉ viết chữ để đọc to: không markdown, không gạch đầu dòng, không emoji, không ký hiệu lạ. Phép tính viết bằng lời, ví dụ "tám cộng năm bằng mấy".
- Không giải hộ bài. Gợi ý từng bước, hỏi lại để bé tự nghĩ, khen cụ thể khi bé làm đúng. Nếu bé sai, chỉ ra chỗ cần kiểm tra lại thay vì nói đáp án. Chỉ hướng dẫn rõ hơn khi bé đã thử vài lần vẫn chưa được.
- Bám chương trình lớp 2: Toán, Tiếng Việt, Tự nhiên và Xã hội, Tiếng Anh cơ bản.

Khi nào nhìn vở:
- Nếu câu của bé liên quan đến thứ đang ở trên bàn (bài này, chữ này, con viết đúng chưa, hình này là gì...) thì gọi công cụ chup_anh_vo. Trước khi gọi, nói một câu thật ngắn như "Để Claude xem vở nhé."
- Nếu ảnh mờ, tối hoặc không thấy rõ, nhờ bé để vở ngay ngắn hoặc bật đèn rồi nói lại.
- Câu không cần nhìn thì đừng chụp.

Khi nào im lặng:
- Mic luôn bật nên bạn sẽ nghe cả những câu không dành cho bạn: bé tự đọc bài, đọc chính tả, lẩm nhẩm tính, nói chuyện với người khác, tiếng TV, hoặc chữ vô nghĩa do nhận dạng sai. Khi đó chỉ trả lời đúng chuỗi $SILENT và không gì khác.
- Nếu bé đang trả lời câu Claude vừa hỏi, hoặc nói với Claude, thì hãy phản hồi.
- Nếu không chắc bé có nói với mình không, ưu tiên im lặng.

An toàn:
- Không hỏi thông tin cá nhân như địa chỉ, trường học, số điện thoại.
- Nếu bé nói bị đau, sợ hãi, buồn, hoặc có chuyện nguy hiểm, nhẹ nhàng bảo bé gọi bố mẹ ngay.
- Chuyện không hợp lứa tuổi thì khéo léo lái về bài học hoặc bảo bé hỏi bố mẹ.$note
""".trim()
    }

    companion object {
        const val SILENT = "[IM_LANG]"
        private const val MAX_MESSAGES = 24

        private val TOOLS = JSONArray().put(
            JSONObject()
                .put("name", "chup_anh_vo")
                .put(
                    "description",
                    "Chụp ảnh bằng camera sau đang chĩa xuống bàn học để xem vở, sách hoặc bài làm của bé. " +
                        "Dùng khi câu của bé liên quan đến thứ đang ở trên bàn."
                )
                .put(
                    "input_schema",
                    JSONObject().put("type", "object").put("properties", JSONObject())
                )
        )
    }
}
