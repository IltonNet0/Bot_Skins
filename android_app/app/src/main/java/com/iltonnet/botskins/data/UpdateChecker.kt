package com.iltonnet.botskins.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val latestVersion: String,
    val releaseNotes: String,
    val downloadUrl: String
)

class UpdateChecker(
    private val repoSlug: String = "IltonNet0/Bot_Skins"
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun checkForUpdate(currentVersion: String): AppUpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$repoSlug/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "BotSkins-Android/$currentVersion")
                .build()

            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val body = res.body?.string() ?: return@withContext null
                val json = JSONObject(body)

                val tag = json.optString("tag_name", "").trim()
                if (tag.isBlank()) return@withContext null

                val latestClean = tag.removePrefix("v").removePrefix("V")
                val currentClean = currentVersion.removePrefix("v").removePrefix("V")
                if (!isNewerVersion(latestClean, currentClean)) {
                    return@withContext null
                }

                // Procura o asset BotSkins.apk direto no Release (fallback para pagina do Release)
                var downloadUrl = json.optString("html_url", "")
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        val url = asset.optString("browser_download_url", "")
                        if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                            downloadUrl = url
                            break
                        }
                    }
                }
                if (downloadUrl.isBlank()) return@withContext null

                val notes = json.optString("body", "").trim()
                    .ifBlank { "Melhorias e correções no aplicativo Bot Skins." }

                AppUpdateInfo(
                    latestVersion = "v$latestClean",
                    releaseNotes = notes,
                    downloadUrl = downloadUrl
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun isNewerVersion(latest: String, current: String): Boolean {
        val lParts = latest.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val cParts = current.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(lParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val l = lParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }
}
