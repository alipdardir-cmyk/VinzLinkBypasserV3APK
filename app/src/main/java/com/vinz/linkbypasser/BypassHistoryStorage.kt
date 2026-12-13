package com.vinz.linkbypasser

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BypassRecord(
    val sourceUrl: String,
    val destinationUrl: String,
    val engineType: String,
    val timestamp: String
)

data class BubbleConfig(
    val bubbleSizeDp: Int = 54,
    val autoCopyResult: Boolean = true,
    val autoPasteOnExpand: Boolean = true
)

object BypassHistoryStorage {
    private const val PREFS_NAME = "vinz_link_bypasser_history"
    private const val KEY_ITEMS = "bypass_items_json"
    private const val KEY_BUBBLE_DP = "bubble_size_dp"
    private const val KEY_AUTO_COPY = "auto_copy_result"
    private const val KEY_AUTO_PASTE = "auto_paste_expand"
    private const val MAX_ITEMS = 30

    const val ACTION_STATE_UPDATED = "com.vinz.linkbypasser.ACTION_STATE_UPDATED"

    fun loadConfig(context: Context): BubbleConfig {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return BubbleConfig(
            bubbleSizeDp = p.getInt(KEY_BUBBLE_DP, 54).coerceIn(38, 92),
            autoCopyResult = p.getBoolean(KEY_AUTO_COPY, true),
            autoPasteOnExpand = p.getBoolean(KEY_AUTO_PASTE, true)
        )
    }

    fun saveConfig(context: Context, config: BubbleConfig) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_BUBBLE_DP, config.bubbleSizeDp.coerceIn(38, 92))
            .putBoolean(KEY_AUTO_COPY, config.autoCopyResult)
            .putBoolean(KEY_AUTO_PASTE, config.autoPasteOnExpand)
            .apply()
        notifyUpdated(context)
    }

    fun loadAll(context: Context): List<BypassRecord> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, "[]") ?: "[]"
        val list = mutableListOf<BypassRecord>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    BypassRecord(
                        sourceUrl = obj.optString("src"),
                        destinationUrl = obj.optString("dst"),
                        engineType = obj.optString("eng"),
                        timestamp = obj.optString("ts")
                    )
                )
            }
        } catch (_: Throwable) {
        }
        return list
    }

    fun add(context: Context, sourceUrl: String, destinationUrl: String, engineType: String) {
        val current = loadAll(context).toMutableList()
        current.removeAll { it.sourceUrl.equals(sourceUrl, ignoreCase = true) }
        val ts = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())
        current.add(0, BypassRecord(sourceUrl, destinationUrl, engineType, ts))
        val trimmed = current.take(MAX_ITEMS)

        val arr = JSONArray()
        for (item in trimmed) {
            val obj = JSONObject()
            obj.put("src", item.sourceUrl)
            obj.put("dst", item.destinationUrl)
            obj.put("eng", item.engineType)
            obj.put("ts", item.timestamp)
            arr.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, arr.toString())
            .apply()
        notifyUpdated(context)
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, "[]")
            .apply()
        notifyUpdated(context)
    }

    private fun notifyUpdated(context: Context) {
        val intent = Intent(ACTION_STATE_UPDATED).setPackage(context.packageName)
        context.sendBroadcast(intent)
    }
}
