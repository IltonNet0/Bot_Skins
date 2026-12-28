package com.iltonnet.botskins.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ErrorLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val source: String,
    val message: String,
    val details: String? = null
)

class ErrorLogStore(context: Context) {

    private val prefs = context.getSharedPreferences("bot_skins_error_logs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_LOGS = "error_logs_json"
        private const val MAX_LOGS = 80
    }

    fun addLog(source: String, message: String, details: String? = null) {
        val current = getLogs().toMutableList()
        current.add(0, ErrorLogEntry(System.currentTimeMillis(), source, message, details))
        val arr = JSONArray()
        current.take(MAX_LOGS).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("ts", e.timestampMs)
                    put("source", e.source)
                    put("message", e.message)
                    put("details", e.details ?: "")
                }
            )
        }
        prefs.edit().putString(KEY_LOGS, arr.toString()).apply()
    }

    fun getLogs(): List<ErrorLogEntry> {
        val raw = prefs.getString(KEY_LOGS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<ErrorLogEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    ErrorLogEntry(
                        timestampMs = o.optLong("ts", 0L),
                        source = o.optString("source", "APP"),
                        message = o.optString("message", ""),
                        details = o.optString("details", "").ifBlank { null }
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clearLogs() {
        prefs.edit().remove(KEY_LOGS).apply()
    }

    fun formatForReport(limit: Int = 25): String {
        val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())
        val items = getLogs().take(limit)
        if (items.isEmpty()) return "Nenhum erro registrado localmente."
        return items.joinToString("\n") { e ->
            val det = if (!e.details.isNullOrBlank()) " | ${e.details.take(200)}" else ""
            "[${fmt.format(Date(e.timestampMs))}] [${e.source}] ${e.message}$det"
        }
    }
}
