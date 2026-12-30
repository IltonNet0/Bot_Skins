package com.iltonnet.botskins.data

import android.content.Context
import android.os.Build
import com.iltonnet.botskins.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class UserSession(
    val userId: String,
    val email: String,
    val displayName: String,
    val accessToken: String,
    val refreshToken: String,
    val isActive: Boolean,
    val role: String = "user",
    val plan: String
) {
    val isAdmin: Boolean get() = role.equals("admin", ignoreCase = true)
}

data class AdminProfileItem(
    val id: String,
    val email: String,
    val displayName: String,
    val isActive: Boolean,
    val role: String,
    val plan: String,
    val appVersion: String,
    val deviceModel: String,
    val lastSeenAt: String
)

data class AdminBugReportItem(
    val id: Long,
    val userEmail: String,
    val site: String,
    val description: String,
    val logs: String,
    val deviceInfo: String,
    val appVersion: String,
    val status: String,
    val createdAt: String
)

sealed class AuthResult {
    data class Success(val session: UserSession) : AuthResult()
    data class SignUpPendingEmail(val email: String) : AuthResult()
    data class Error(val message: String) : AuthResult()
}

class SupabaseClient(context: Context) {

    private val prefs = context.getSharedPreferences("bot_skins_auth", Context.MODE_PRIVATE)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    val baseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/')
    val anonKey: String = BuildConfig.SUPABASE_ANON_KEY.trim()

    fun isConfigured(): Boolean = baseUrl.startsWith("https://") && anonKey.isNotBlank()

    fun getSavedSession(): UserSession? {
        val raw = prefs.getString("session_json", null) ?: return null
        return try {
            val o = JSONObject(raw)
            UserSession(
                userId = o.getString("userId"),
                email = o.getString("email"),
                displayName = o.optString("displayName", "Jogador"),
                accessToken = o.getString("accessToken"),
                refreshToken = o.optString("refreshToken", ""),
                isActive = o.optBoolean("isActive", false),
                role = o.optString("role", "user"),
                plan = o.optString("plan", "padrao")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun saveSession(session: UserSession) {
        val o = JSONObject().apply {
            put("userId", session.userId)
            put("email", session.email)
            put("displayName", session.displayName)
            put("accessToken", session.accessToken)
            put("refreshToken", session.refreshToken)
            put("isActive", session.isActive)
            put("role", session.role)
            put("plan", session.plan)
        }
        prefs.edit().putString("session_json", o.toString()).apply()
    }

    fun clearSession() {
        prefs.edit().remove("session_json").apply()
    }

    fun getDeviceInfo(): String =
        "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})"

    private fun isoNowUtc(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    suspend fun signUp(email: String, password: String, displayName: String): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext AuthResult.Error("Backend Supabase ainda não configurado neste build.")
        try {
            val payload = JSONObject().apply {
                put("email", email.trim())
                put("password", password)
                put("data", JSONObject().apply {
                    put("display_name", displayName.trim().ifBlank { email.substringBefore("@") })
                })
            }
            val req = Request.Builder()
                .url("$baseUrl/auth/v1/signup")
                .header("apikey", anonKey)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            client.newCall(req).execute().use { res ->
                val text = res.body?.string() ?: "{}"
                val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                if (!res.isSuccessful) {
                    val rawMsg = json.optString("msg", json.optString("error_description", "Falha ao criar conta (${res.code})."))
                    val friendly = when {
                        rawMsg.contains("already registered", ignoreCase = true) ->
                            "Este e-mail já está cadastrado. Tente fazer login."
                        rawMsg.contains("rate limit", ignoreCase = true) ->
                            "Muitas tentativas seguidas. Aguarde alguns minutos e tente novamente."
                        rawMsg.contains("password", ignoreCase = true) ->
                            "A senha precisa ter pelo menos 6 caracteres."
                        else -> rawMsg
                    }
                    return@withContext AuthResult.Error(friendly)
                }
                val accessToken = json.optString("access_token", "")
                val refreshToken = json.optString("refresh_token", "")
                val userObj = json.optJSONObject("user") ?: json
                val userId = userObj.optString("id", "")
                if (accessToken.isBlank() || userId.isBlank()) {
                    return@withContext AuthResult.SignUpPendingEmail(email.trim())
                }
                // Mesmo se o servidor retornar sessao direta, se confirmacao estiver ativa exige login apos confirmar
                val confirmedAt = userObj.optString("email_confirmed_at", "")
                if (confirmedAt.isBlank() || confirmedAt == "null") {
                    return@withContext AuthResult.SignUpPendingEmail(email.trim())
                }
                val session = loadProfileAndSave(userId, email.trim(), displayName.trim(), accessToken, refreshToken)
                AuthResult.Success(session)
            }
        } catch (e: Exception) {
            AuthResult.Error("Erro de conexão: ${e.message}")
        }
    }

    suspend fun signIn(email: String, password: String): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext AuthResult.Error("Backend Supabase ainda não configurado neste build.")
        try {
            val payload = JSONObject().apply {
                put("email", email.trim())
                put("password", password)
            }
            val req = Request.Builder()
                .url("$baseUrl/auth/v1/token?grant_type=password")
                .header("apikey", anonKey)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            client.newCall(req).execute().use { res ->
                val text = res.body?.string() ?: "{}"
                val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                if (!res.isSuccessful) {
                    val rawMsg = json.optString("error_description", json.optString("msg", "E-mail ou senha inválidos."))
                    val friendly = when {
                        rawMsg.contains("email not confirmed", ignoreCase = true) ->
                            "📧 E-mail ainda não confirmado. Abra sua caixa de entrada (ou spam), clique no link de confirmação e tente entrar novamente."
                        rawMsg.contains("invalid login credentials", ignoreCase = true) ->
                            "E-mail ou senha incorretos. Confira seus dados e tente novamente."
                        else -> rawMsg
                    }
                    return@withContext AuthResult.Error(friendly)
                }
                val accessToken = json.optString("access_token", "")
                val refreshToken = json.optString("refresh_token", "")
                val userObj = json.optJSONObject("user")
                val userId = userObj?.optString("id", "") ?: ""
                val userEmail = userObj?.optString("email", email.trim()) ?: email.trim()
                val name = userObj?.optJSONObject("user_metadata")?.optString("display_name", "") ?: ""

                val session = loadProfileAndSave(userId, userEmail, name, accessToken, refreshToken)
                AuthResult.Success(session)
            }
        } catch (e: Exception) {
            AuthResult.Error("Erro de conexão: ${e.message}")
        }
    }

    suspend fun refreshAndCheckAccess(current: UserSession): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext AuthResult.Error("Backend Supabase não configurado.")
        var token = current.accessToken
        var refresh = current.refreshToken

        if (refresh.isNotBlank()) {
            try {
                val payload = JSONObject().apply { put("refresh_token", refresh) }
                val req = Request.Builder()
                    .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
                    .header("apikey", anonKey)
                    .header("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .build()
                client.newCall(req).execute().use { res ->
                    if (res.isSuccessful) {
                        val json = JSONObject(res.body?.string() ?: "{}")
                        token = json.optString("access_token", token)
                        refresh = json.optString("refresh_token", refresh)
                    }
                }
            } catch (_: Exception) {
            }
        }

        try {
            val updated = loadProfileAndSave(current.userId, current.email, current.displayName, token, refresh)
            AuthResult.Success(updated)
        } catch (e: Exception) {
            AuthResult.Error("Não foi possível validar sua sessão: ${e.message}")
        }
    }

    private fun loadProfileAndSave(
        userId: String,
        email: String,
        fallbackName: String,
        accessToken: String,
        refreshToken: String
    ): UserSession {
        var isActive = false
        var role = "user"
        var plan = "padrao"
        var displayName = fallbackName.ifBlank { email.substringBefore("@") }

        val getReq = Request.Builder()
            .url("$baseUrl/rest/v1/profiles?id=eq.$userId&select=display_name,is_active,role,plan")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(getReq).execute().use { res ->
            if (res.isSuccessful) {
                val arr = JSONArray(res.body?.string() ?: "[]")
                if (arr.length() > 0) {
                    val p = arr.getJSONObject(0)
                    isActive = p.optBoolean("is_active", false)
                    role = p.optString("role", "user")
                    plan = p.optString("plan", "padrao")
                    val dbName = p.optString("display_name", "")
                    if (dbName.isNotBlank()) displayName = dbName
                }
            }
        }

        // Atualiza telemetria (versao do app, modelo do celular, ultimo acesso)
        try {
            val patchPayload = JSONObject().apply {
                put("app_version", BuildConfig.VERSION_NAME)
                put("device_model", getDeviceInfo())
                put("last_seen_at", isoNowUtc())
            }
            val patchReq = Request.Builder()
                .url("$baseUrl/rest/v1/profiles?id=eq.$userId")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $accessToken")
                .header("Content-Type", "application/json")
                .patch(patchPayload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(patchReq).execute().close()
        } catch (_: Exception) {
        }

        val session = UserSession(
            userId = userId,
            email = email,
            displayName = displayName,
            accessToken = accessToken,
            refreshToken = refreshToken,
            isActive = isActive,
            role = role,
            plan = plan
        )
        saveSession(session)
        return session
    }

    suspend fun fetchAllProfiles(session: UserSession): List<AdminProfileItem> = withContext(Dispatchers.IO) {
        if (!isConfigured() || !session.isAdmin) return@withContext emptyList()
        try {
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/profiles?select=id,email,display_name,is_active,role,plan,app_version,device_model,last_seen_at&order=created_at.desc")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext emptyList()
                val arr = JSONArray(res.body?.string() ?: "[]")
                val out = mutableListOf<AdminProfileItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    out.add(
                        AdminProfileItem(
                            id = o.optString("id", ""),
                            email = o.optString("email", ""),
                            displayName = o.optString("display_name", "Jogador"),
                            isActive = o.optBoolean("is_active", false),
                            role = o.optString("role", "user"),
                            plan = o.optString("plan", "padrao"),
                            appVersion = o.optString("app_version", "-"),
                            deviceModel = o.optString("device_model", "-"),
                            lastSeenAt = o.optString("last_seen_at", "")
                        )
                    )
                }
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun setUserActive(session: UserSession, targetUserId: String, active: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured() || !session.isAdmin) return@withContext false
        try {
            val payload = JSONObject().apply { put("is_active", active) }
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/profiles?id=eq.$targetUserId")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .patch(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun fetchAllBugReports(session: UserSession): List<AdminBugReportItem> = withContext(Dispatchers.IO) {
        if (!isConfigured() || !session.isAdmin) return@withContext emptyList()
        try {
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/bug_reports?select=id,user_email,site,description,logs,device_info,app_version,status,created_at&order=created_at.desc&limit=100")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext emptyList()
                val arr = JSONArray(res.body?.string() ?: "[]")
                val out = mutableListOf<AdminBugReportItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    out.add(
                        AdminBugReportItem(
                            id = o.optLong("id", 0L),
                            userEmail = o.optString("user_email", "-"),
                            site = o.optString("site", "Geral"),
                            description = o.optString("description", ""),
                            logs = o.optString("logs", ""),
                            deviceInfo = o.optString("device_info", "-"),
                            appVersion = o.optString("app_version", "-"),
                            status = o.optString("status", "aberto"),
                            createdAt = o.optString("created_at", "")
                        )
                    )
                }
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun updateBugReportStatus(session: UserSession, reportId: Long, newStatus: String): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured() || !session.isAdmin) return@withContext false
        try {
            val payload = JSONObject().apply { put("status", newStatus) }
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/bug_reports?id=eq.$reportId")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .patch(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun sendBugReport(
        session: UserSession,
        site: String,
        description: String,
        logsText: String?
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext false to "Supabase não configurado."
        try {
            val payload = JSONObject().apply {
                put("user_id", session.userId)
                put("user_email", session.email)
                put("site", site)
                put("description", description.trim())
                put("logs", logsText ?: "")
                put("device_info", getDeviceInfo())
                put("app_version", BuildConfig.VERSION_NAME)
                put("status", "aberto")
            }
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/bug_reports")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            client.newCall(req).execute().use { res ->
                if (res.isSuccessful) {
                    true to "✅ Report enviado com sucesso! Obrigado pelo feedback."
                } else {
                    false to "❌ Erro ao enviar report (HTTP ${res.code})."
                }
            }
        } catch (e: Exception) {
            false to "❌ Falha de conexão ao enviar report: ${e.message}"
        }
    }
}
