package com.sadra.memo.sms

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** گزارش ساده‌ی رویدادهای پیامک برای عیب‌یابی. متن پیامک ذخیره نمی‌شه، فقط نتیجه‌ی بررسی. */
object SmsLog {
    private const val PREFS = "memo_sms_log"
    private const val KEY = "entries"
    private const val MAX = 80

    @Synchronized
    fun add(context: Context, message: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = try {
            JSONArray(prefs.getString(KEY, "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
        arr.put(JSONObject().put("t", System.currentTimeMillis()).put("m", message))
        while (arr.length() > MAX) arr.remove(0)
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    @Synchronized
    fun read(context: Context): List<Pair<Long, String>> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return try {
            val arr = JSONArray(prefs.getString(KEY, "[]"))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                o.getLong("t") to o.getString("m")
            }.reversed()
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
