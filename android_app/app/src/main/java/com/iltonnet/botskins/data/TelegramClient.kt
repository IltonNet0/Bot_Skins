package com.iltonnet.botskins.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class TelegramClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun downloadImageBytes(url: String?): ByteArray? {
        if (url.isNullOrBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            return null
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            client.newCall(req).execute().use { res ->
                if (res.isSuccessful) res.body?.bytes() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun sendMessage(
        token: String,
        chatId: String,
        threadId: String?,
        htmlText: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (token.isBlank() || chatId.isBlank()) return@withContext false
        val url = "https://api.telegram.org/bot$token/sendMessage"
        val payload = JSONObject().apply {
            put("chat_id", chatId)
            put("text", htmlText)
            put("parse_mode", "HTML")
            put("disable_web_page_preview", true)
            threadId?.toIntOrNull()?.let { put("message_thread_id", it) }
        }
        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        for (attempt in 1..2) {
            try {
                val req = Request.Builder().url(url).post(body).build()
                client.newCall(req).execute().use { res ->
                    if (res.isSuccessful) return@withContext true
                }
            } catch (_: Exception) {
            }
        }
        false
    }

    suspend fun sendError(settings: AppSettings, source: String, message: String, details: String? = null) {
        if (settings.telegramToken.isBlank() || settings.telegramChatId.isBlank()) return
        val now = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date())
        val sb = StringBuilder()
        sb.append("🚨 <b>Erro no Bot_Skins (Android)</b>\n")
        sb.append("• Origem: <code>${escapeHtml(source)}</code>\n")
        sb.append("• Horário: $now\n")
        sb.append("• Motivo: ${escapeHtml(message)}")
        if (!details.isNullOrBlank()) {
            sb.append("\n\n<pre>${escapeHtml(details.takeLast(1200))}</pre>")
        }
        val targetThread = settings.telegramErrorThreadId.ifBlank { settings.telegramMainThreadId }
        sendMessage(settings.telegramToken, settings.telegramChatId, targetThread, sb.toString())
    }

    suspend fun sendCollectionReport(
        settings: AppSettings,
        rewards: List<SkinReward>,
        statuses: List<String>
    ): Boolean = withContext(Dispatchers.IO) {
        if (settings.telegramToken.isBlank() || settings.telegramChatId.isBlank()) return@withContext false

        val sb = StringBuilder()
        sb.append("🎁 <b>Relatório de Coleta — ${escapeHtml(settings.userLabel)}</b>\n\n")
        var total = 0.0
        if (rewards.isNotEmpty()) {
            sb.append("✅ <b>Skins coletadas (${rewards.size}):</b>\n")
            rewards.forEachIndexed { i, r ->
                r.valueFloat?.let { total += it }
                sb.append("\n<b>${i + 1}. ${escapeHtml(r.fullName)}</b>\n")
                sb.append("   • Site: <code>${escapeHtml(r.siteName)}</code>\n")
                sb.append("   • Desgaste/Raridade: ${escapeHtml(r.rarity)}\n")
                sb.append("   • Valor: <b>${escapeHtml(r.valueDisplay)}</b>\n")
            }
            sb.append("\n💰 <b>Total estimado:</b> ${String.format(Locale.US, "%.2f", total)}")
        } else {
            sb.append("ℹ️ Nenhuma nova skin coletada nesta rodada.")
        }

        if (statuses.isNotEmpty()) {
            sb.append("\n\n📋 <b>Status dos sites:</b>\n")
            statuses.forEach { sb.append("• ${escapeHtml(it)}\n") }
        }

        val caption = sb.toString().trim()
        val photos = rewards.mapNotNull { r ->
            downloadImageBytes(r.imageUrl)?.let { bytes -> r to bytes }
        }

        val token = settings.telegramToken
        val chatId = settings.telegramChatId
        val threadId = settings.telegramMainThreadId

        if (photos.size == 1 && caption.length <= 1024) {
            val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", chatId)
                .addFormDataPart("caption", caption)
                .addFormDataPart("parse_mode", "HTML")
                .addFormDataPart(
                    "photo",
                    "skin.png",
                    photos[0].second.toRequestBody("image/png".toMediaType())
                )
            threadId.toIntOrNull()?.let { multipart.addFormDataPart("message_thread_id", it.toString()) }
            try {
                val req = Request.Builder()
                    .url("https://api.telegram.org/bot$token/sendPhoto")
                    .post(multipart.build())
                    .build()
                client.newCall(req).execute().use { res ->
                    if (res.isSuccessful) return@withContext true
                }
            } catch (_: Exception) {
            }
        } else if (photos.size >= 2) {
            val mediaArr = JSONArray()
            val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", chatId)
            threadId.toIntOrNull()?.let { multipart.addFormDataPart("message_thread_id", it.toString()) }

            photos.take(10).forEachIndexed { idx, (_, bytes) ->
                val attach = "photo_$idx"
                multipart.addFormDataPart(
                    attach,
                    "skin_$idx.png",
                    bytes.toRequestBody("image/png".toMediaType())
                )
                mediaArr.put(
                    JSONObject().apply {
                        put("type", "photo")
                        put("media", "attach://$attach")
                        if (idx == 0 && caption.length <= 1024) {
                            put("caption", caption)
                            put("parse_mode", "HTML")
                        }
                    }
                )
            }
            multipart.addFormDataPart("media", mediaArr.toString())
            try {
                val req = Request.Builder()
                    .url("https://api.telegram.org/bot$token/sendMediaGroup")
                    .post(multipart.build())
                    .build()
                client.newCall(req).execute().use { res ->
                    if (res.isSuccessful) {
                        if (caption.length > 1024) {
                            sendMessage(token, chatId, threadId, caption)
                        }
                        return@withContext true
                    }
                }
            } catch (_: Exception) {
            }
        }

        sendMessage(token, chatId, threadId, caption)
    }
}
