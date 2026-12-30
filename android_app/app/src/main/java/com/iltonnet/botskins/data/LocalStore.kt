package com.iltonnet.botskins.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class LocalStore(context: Context) {

    private val prefs = context.getSharedPreferences("bot_skins_store", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_REWARDS = "rewards_json"
        private const val KEY_SETTINGS = "settings_json"
        private const val PREFIX_COOLDOWN = "last_collect_"
        private const val PREFIX_NEXT_AVAILABLE = "next_available_"
        const val COOLDOWN_MS = 24L * 60L * 60L * 1000L
    }

    fun getSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return try {
            val o = JSONObject(raw)
            AppSettings(
                userLabel = o.optString("userLabel", "Jogador"),
                enableDailyCase = o.optBoolean("enableDailyCase", true),
                enableCs2Case = o.optBoolean("enableCs2Case", true),
                enableSkinClub = o.optBoolean("enableSkinClub", false),
                enableKeyDrop = o.optBoolean("enableKeyDrop", false),
                autoSwapCs2Nick = o.optBoolean("autoSwapCs2Nick", true),
                enableReminder24h = o.optBoolean("enableReminder24h", true),
                enableBiometricLock = o.optBoolean("enableBiometricLock", false)
            )
        } catch (_: Exception) {
            AppSettings()
        }
    }

    fun saveSettings(settings: AppSettings) {
        val o = JSONObject().apply {
            put("userLabel", settings.userLabel)
            put("enableDailyCase", settings.enableDailyCase)
            put("enableCs2Case", settings.enableCs2Case)
            put("enableSkinClub", settings.enableSkinClub)
            put("enableKeyDrop", settings.enableKeyDrop)
            put("autoSwapCs2Nick", settings.autoSwapCs2Nick)
            put("enableReminder24h", settings.enableReminder24h)
            put("enableBiometricLock", settings.enableBiometricLock)
        }
        prefs.edit().putString(KEY_SETTINGS, o.toString()).apply()
    }

    fun getLastCollectionMs(site: SiteId): Long =
        prefs.getLong(PREFIX_COOLDOWN + site.key, 0L)

    fun setLastCollectionMs(site: SiteId, timestampMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putLong(PREFIX_COOLDOWN + site.key, timestampMs)
            .putLong(PREFIX_NEXT_AVAILABLE + site.key, timestampMs + COOLDOWN_MS)
            .apply()
    }

    fun setNextAvailableAt(site: SiteId, nextAvailableMs: Long) {
        prefs.edit().putLong(PREFIX_NEXT_AVAILABLE + site.key, nextAvailableMs).apply()
    }

    fun setRemainingCooldownMs(site: SiteId, remainingMs: Long, nowMs: Long = System.currentTimeMillis()) {
        if (remainingMs <= 0L) {
            resetCooldown(site)
        } else {
            setNextAvailableAt(site, nowMs + remainingMs)
        }
    }

    fun resetCooldown(site: SiteId) {
        prefs.edit()
            .remove(PREFIX_COOLDOWN + site.key)
            .remove(PREFIX_NEXT_AVAILABLE + site.key)
            .apply()
    }

    fun getRemainingCooldownMs(site: SiteId, nowMs: Long = System.currentTimeMillis()): Long {
        val nextExact = prefs.getLong(PREFIX_NEXT_AVAILABLE + site.key, 0L)
        if (nextExact > 0L) {
            return (nextExact - nowMs).coerceAtLeast(0L)
        }
        val last = getLastCollectionMs(site)
        if (last <= 0L) return 0L
        return ((last + COOLDOWN_MS) - nowMs).coerceAtLeast(0L)
    }

    fun canCollectNow(site: SiteId): Boolean = getRemainingCooldownMs(site) == 0L

    fun getNextAvailableDelayMs(settings: AppSettings): Long {
        val enabled = SiteId.entries.filter { settings.isSiteEnabled(it) }
        if (enabled.isEmpty()) return COOLDOWN_MS
        val minRem = enabled.minOf { getRemainingCooldownMs(it) }
        return if (minRem <= 0L) COOLDOWN_MS else minRem
    }

    fun getRewards(): List<SkinReward> {
        val raw = prefs.getString(KEY_REWARDS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<SkinReward>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    SkinReward(
                        id = o.optLong("id", i.toLong()),
                        siteKey = o.optString("siteKey", ""),
                        siteName = o.optString("siteName", ""),
                        gunName = o.optString("gunName", ""),
                        skinName = o.optString("skinName", ""),
                        rarity = o.optString("rarity", ""),
                        rarityTier = o.optString("rarityTier", "Consumidor"),
                        floatValue = if (o.has("floatValue") && !o.isNull("floatValue")) o.optDouble("floatValue") else null,
                        valueDisplay = o.optString("valueDisplay", "N/A"),
                        valueFloat = if (o.has("valueFloat") && !o.isNull("valueFloat")) o.optDouble("valueFloat") else null,
                        imageUrl = o.optString("imageUrl", "").ifBlank { null },
                        timestampMs = o.optLong("timestampMs", 0L)
                    )
                )
            }
            list.sortedByDescending { it.timestampMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addReward(reward: SkinReward) {
        val current = getRewards().toMutableList()
        current.add(0, reward)
        val arr = JSONArray()
        current.take(500).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("siteKey", r.siteKey)
                    put("siteName", r.siteName)
                    put("gunName", r.gunName)
                    put("skinName", r.skinName)
                    put("rarity", r.rarity)
                    put("rarityTier", r.rarityTier)
                    if (r.floatValue != null) put("floatValue", r.floatValue) else put("floatValue", JSONObject.NULL)
                    put("valueDisplay", r.valueDisplay)
                    if (r.valueFloat != null) put("valueFloat", r.valueFloat) else put("valueFloat", JSONObject.NULL)
                    put("imageUrl", r.imageUrl ?: "")
                    put("timestampMs", r.timestampMs)
                }
            )
        }
        prefs.edit().putString(KEY_REWARDS, arr.toString()).apply()
    }
}
