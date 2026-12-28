package com.iltonnet.botskins.data

enum class SiteId(
    val key: String,
    val displayName: String,
    val url: String,
    val requiresSteamNick: String? = null
) {
    CSGOSKINS_DAILY(
        key = "csgoskins_daily",
        displayName = "CSGO-SKINS (Daily Case)",
        url = "https://csgo-skins.com/case/daily-case"
    ),
    CSGOSKINS_CS2(
        key = "csgoskins_cs2",
        displayName = "CSGO-SKINS (CS2 Case)",
        url = "https://csgo-skins.com/case/cs2-case",
        requiresSteamNick = "SKINS"
    ),
    SKINCLUB_LVL3(
        key = "skinclub_lvl3",
        displayName = "Skin.Club (Lvl 3)",
        url = "https://skin.club/pt/cases/open/lvl-3"
    ),
    KEYDROP_LVL0(
        key = "keydrop_lvl0",
        displayName = "Key-Drop (Level 0)",
        url = "https://key-drop.com/pt/daily-case/level/0"
    )
}

data class SkinReward(
    val id: Long = System.currentTimeMillis(),
    val siteKey: String,
    val siteName: String,
    val gunName: String,
    val skinName: String,
    val rarity: String,
    val rarityTier: String = "Consumidor",
    val floatValue: Double? = null,
    val valueDisplay: String,
    val valueFloat: Double?,
    val imageUrl: String?,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val fullName: String
        get() = if (skinName.isNotBlank()) "$gunName | $skinName" else gunName
}

data class AppSettings(
    val userLabel: String = "Jogador",
    val enableDailyCase: Boolean = true,
    val enableCs2Case: Boolean = true,
    val enableSkinClub: Boolean = false,
    val enableKeyDrop: Boolean = false,
    val autoSwapCs2Nick: Boolean = true,
    val enableReminder24h: Boolean = true,
    val telegramToken: String = "",
    val telegramChatId: String = "",
    val telegramMainThreadId: String = "",
    val telegramErrorThreadId: String = ""
) {
    fun isSiteEnabled(site: SiteId): Boolean = when (site) {
        SiteId.CSGOSKINS_DAILY -> enableDailyCase
        SiteId.CSGOSKINS_CS2 -> enableCs2Case
        SiteId.SKINCLUB_LVL3 -> enableSkinClub
        SiteId.KEYDROP_LVL0 -> enableKeyDrop
    }
}
