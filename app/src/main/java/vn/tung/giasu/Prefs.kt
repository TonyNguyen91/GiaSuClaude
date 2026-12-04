package vn.tung.giasu

import android.content.Context

/** Lưu cài đặt trên máy (API key, tên con, mô hình, ghi chú). */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("giasu", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString("apiKey", "") ?: ""
        set(v) = sp.edit().putString("apiKey", v.trim()).apply()

    var model: String
        get() = sp.getString("model", MODEL_FAST) ?: MODEL_FAST
        set(v) = sp.edit().putString("model", v).apply()

    var childName: String
        get() = sp.getString("childName", "") ?: ""
        set(v) = sp.edit().putString("childName", v.trim()).apply()

    var note: String
        get() = sp.getString("note", "") ?: ""
        set(v) = sp.edit().putString("note", v.trim()).apply()

    var muteBeep: Boolean
        get() = sp.getBoolean("muteBeep", true)
        set(v) = sp.edit().putBoolean("muteBeep", v).apply()

    companion object {
        const val MODEL_FAST = "claude-haiku-5-5"
        const val MODEL_SMART = "claude-sonnet-5-5"
    }
}
