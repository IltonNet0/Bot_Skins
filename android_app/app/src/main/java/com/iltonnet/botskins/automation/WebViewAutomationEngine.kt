package com.iltonnet.botskins.automation

import android.webkit.CookieManager
import android.webkit.WebView
import com.iltonnet.botskins.data.AppSettings
import com.iltonnet.botskins.data.ErrorLogStore
import com.iltonnet.botskins.data.LocalStore
import com.iltonnet.botskins.data.SiteId
import com.iltonnet.botskins.data.SkinReward
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume

data class RunSummary(
    val rewards: List<SkinReward>,
    val statuses: List<String>
)

class WebViewAutomationEngine(
    private val store: LocalStore,
    private val errorLogs: ErrorLogStore
) {

    private suspend fun loadUrl(webView: WebView, url: String, waitMs: Long = 5000L) {
        withContext(Dispatchers.Main) {
            webView.loadUrl(url)
        }
        delay(waitMs)
    }

    private suspend fun evalJs(webView: WebView, script: String): String {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                webView.evaluateJavascript(script) { value ->
                    if (cont.isActive) cont.resume(value ?: "null")
                }
            }
        }
    }

    private fun unquoteJs(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed == "null" || trimmed == "undefined") return ""
        return try {
            JSONObject("{\"v\":$trimmed}").optString("v", "")
        } catch (_: Exception) {
            trimmed.trim('"')
        }
    }

    private fun parseFloatCurrency(rawText: String): Double? {
        val match = Regex("""-?\d[\d.,]*""").find(rawText) ?: return null
        var num = match.value
        num = if (num.contains(",") && num.contains(".")) {
            if (num.lastIndexOf(',') > num.lastIndexOf('.')) {
                num.replace(".", "").replace(",", ".")
            } else {
                num.replace(",", "")
            }
        } else if (num.contains(",")) {
            num.replace(",", ".")
        } else {
            num
        }
        return num.toDoubleOrNull()
    }

    private fun cleanCurrencyDisplay(rawText: String, numeric: Double?): String {
        val match = Regex("""(R\$|US\$|\$)\s*\d[\d.,]*""").find(rawText)
        if (match != null) return match.value.replace(Regex("""\s+"""), " ").trim()
        return numeric?.let { String.format(Locale.US, "$%.2f", it) } ?: "N/A"
    }

    private fun parseCountdownMsFromText(rawText: String): Long? {
        val text = rawText.replace(Regex("""\s+"""), " ").trim()
        if (text.isBlank()) return null

        // Formato HH:MM:SS (ex: 08:14:22 ou 08 : 14 : 22)
        val hms = Regex("""\b(\d{1,2})\s*:\s*(\d{2})\s*:\s*(\d{2})\b""").find(text)
        if (hms != null) {
            val h = hms.groupValues[1].toLongOrNull() ?: 0L
            val m = hms.groupValues[2].toLongOrNull() ?: 0L
            val s = hms.groupValues[3].toLongOrNull() ?: 0L
            if (h in 0..48 && m in 0..59 && s in 0..59) {
                val totalMs = ((h * 3600L) + (m * 60L) + s) * 1000L
                if (totalMs > 0L) return totalMs
            }
        }

        // Formato "8h 14m 22s" ou "8h 14m"
        val hm = Regex("""\b(\d{1,2})\s*h(?:oras?)?\s*(\d{1,2})\s*m(?:in(?:utos?)?)?(?:\s*(\d{1,2})\s*s)?\b""", RegexOption.IGNORE_CASE).find(text)
        if (hm != null) {
            val h = hm.groupValues[1].toLongOrNull() ?: 0L
            val m = hm.groupValues[2].toLongOrNull() ?: 0L
            val s = hm.groupValues[3].toLongOrNull() ?: 0L
            val totalMs = ((h * 3600L) + (m * 60L) + s) * 1000L
            if (totalMs > 0L) return totalMs
        }

        return null
    }

    private fun formatRemainingShort(ms: Long): String {
        val totalMin = (ms / 60_000L).coerceAtLeast(1L)
        val h = totalMin / 60L
        val m = totalMin % 60L
        return String.format(Locale.US, "%02dh%02dm", h, m)
    }

    private suspend fun detectCooldownOnPage(webView: WebView): Long? {
        val rawText = unquoteJs(
            evalJs(
                webView,
                """
                (function() {
                    const main = document.querySelector('main') || document.body;
                    if (!main) return '';
                    // Prioriza blocos de controle/timer dentro do main
                    const candidates = Array.from(main.querySelectorAll('button, [class*="timer"], [class*="Timer"], [class*="countdown"], [class*="Countdown"], [class*="cooldown"], [class*="Cooldown"], section'));
                    for (const el of candidates) {
                        const t = (el.innerText || '').trim();
                        if (/\b\d{1,2}\s*:\s*\d{2}\s*:\s*\d{2}\b/.test(t) || /\b\d{1,2}\s*h\s*\d{1,2}\s*m\b/i.test(t)) {
                            return t.slice(0, 300);
                        }
                    }
                    return (main.innerText || '').slice(0, 1500);
                })();
                """.trimIndent()
            )
        )
        return parseCountdownMsFromText(rawText)
    }

    suspend fun syncCooldowns(
        webView: WebView,
        settings: AppSettings,
        onLog: (String) -> Unit
    ) {
        for (site in SiteId.entries) {
            if (!settings.isSiteEnabled(site)) continue
            onLog("🔄 Sincronizando tempo de ${site.displayName}...")
            when (site) {
                SiteId.CSGOSKINS_DAILY, SiteId.CSGOSKINS_CS2 -> {
                    loadUrl(webView, site.url, waitMs = 5000L)
                    val rem = detectCooldownOnPage(webView)
                    if (rem != null) {
                        store.setRemainingCooldownMs(site, rem)
                        onLog("⏳ [${site.displayName}] Faltam ${formatRemainingShort(rem)} (sincronizado do site).")
                    } else {
                        val hasOpenBtn = unquoteJs(
                            evalJs(
                                webView,
                                "(Array.from(document.querySelectorAll('main button')).some(b => /abrir caixa|open case/i.test((b.innerText || '').trim()) && !b.disabled)) ? 'READY' : 'UNKNOWN'"
                            )
                        )
                        if (hasOpenBtn == "READY") {
                            store.resetCooldown(site)
                            onLog("🟢 [${site.displayName}] Pronta para coletar agora!")
                        } else {
                            onLog("ℹ️ [${site.displayName}] Não foi possível ler o cronômetro (verifique o login).")
                        }
                    }
                }
                SiteId.SKINCLUB_LVL3 -> {
                    loadUrl(webView, site.url, waitMs = 5000L)
                    val rem = detectCooldownOnPage(webView)
                    if (rem != null) {
                        store.setRemainingCooldownMs(site, rem)
                        onLog("⏳ [${site.displayName}] Faltam ${formatRemainingShort(rem)} (sincronizado).")
                    } else {
                        onLog("ℹ️ [${site.displayName}] Sem cronômetro ativo na página.")
                    }
                }
                SiteId.KEYDROP_LVL0 -> {
                    loadUrl(webView, site.url, waitMs = 5000L)
                    val rem = detectCooldownOnPage(webView)
                    if (rem != null) {
                        store.setRemainingCooldownMs(site, rem)
                        onLog("⏳ [${site.displayName}] Faltam ${formatRemainingShort(rem)} (sincronizado).")
                    }
                }
            }
        }
        onLog("✅ Sincronização concluída!")
    }

    suspend fun runAll(
        webView: WebView,
        settings: AppSettings,
        onLog: (String) -> Unit
    ): RunSummary {
        val collected = mutableListOf<SkinReward>()
        val statuses = mutableListOf<String>()

        // 1A. CSGO-SKINS (daily-case)
        if (settings.isSiteEnabled(SiteId.CSGOSKINS_DAILY)) {
            if (store.canCollectNow(SiteId.CSGOSKINS_DAILY)) {
                onLog("Abrindo CSGO-SKINS (Daily Case)...")
                val reward = collectCsgoSkins(webView, SiteId.CSGOSKINS_DAILY, settings, onLog)
                if (reward != null) {
                    collected.add(reward)
                    statuses.add("✅ ${SiteId.CSGOSKINS_DAILY.displayName}: ${reward.fullName}")
                } else {
                    statuses.add("⚠️ ${SiteId.CSGOSKINS_DAILY.displayName}: não coletada")
                }
            } else {
                statuses.add("⏭️ ${SiteId.CSGOSKINS_DAILY.displayName}: já coletada (<24h)")
            }
        }

        // 1B. CSGO-SKINS (cs2-case) com troca/restauração automática do nick 'SKINS'
        if (settings.isSiteEnabled(SiteId.CSGOSKINS_CS2)) {
            if (store.canCollectNow(SiteId.CSGOSKINS_CS2)) {
                onLog("Preparando CSGO-SKINS (CS2 Case)...")
                val reward = if (settings.autoSwapCs2Nick) {
                    withSteamNicknameTag(webView, "SKINS", onLog) {
                        collectCsgoSkins(webView, SiteId.CSGOSKINS_CS2, settings, onLog)
                    }
                } else {
                    collectCsgoSkins(webView, SiteId.CSGOSKINS_CS2, settings, onLog)
                }
                if (reward != null) {
                    collected.add(reward)
                    statuses.add("✅ ${SiteId.CSGOSKINS_CS2.displayName}: ${reward.fullName}")
                } else {
                    statuses.add("⚠️ ${SiteId.CSGOSKINS_CS2.displayName}: não coletada")
                }
            } else {
                statuses.add("⏭️ ${SiteId.CSGOSKINS_CS2.displayName}: já coletada (<24h)")
            }
        }

        // 2. Skin.Club (lvl-3)
        if (settings.isSiteEnabled(SiteId.SKINCLUB_LVL3)) {
            if (store.canCollectNow(SiteId.SKINCLUB_LVL3)) {
                onLog("Verificando Skin.Club (Lvl 3)...")
                val reward = collectSkinClub(webView, settings, onLog)
                if (reward != null) {
                    collected.add(reward)
                    statuses.add("✅ ${SiteId.SKINCLUB_LVL3.displayName}: ${reward.fullName}")
                } else {
                    statuses.add("ℹ️ ${SiteId.SKINCLUB_LVL3.displayName}: indisponível/cota")
                }
            } else {
                statuses.add("⏭️ ${SiteId.SKINCLUB_LVL3.displayName}: já coletada (<24h)")
            }
        }

        // 3. Key-Drop (level 0)
        if (settings.isSiteEnabled(SiteId.KEYDROP_LVL0)) {
            if (store.canCollectNow(SiteId.KEYDROP_LVL0)) {
                onLog("Verificando Key-Drop (Level 0)...")
                val reward = collectKeyDrop(webView, settings, onLog)
                if (reward != null) {
                    collected.add(reward)
                    statuses.add("✅ ${SiteId.KEYDROP_LVL0.displayName}: ${reward.fullName}")
                } else {
                    statuses.add("ℹ️ ${SiteId.KEYDROP_LVL0.displayName}: indisponível/cota")
                }
            } else {
                statuses.add("⏭️ ${SiteId.KEYDROP_LVL0.displayName}: já coletada (<24h)")
            }
        }

        CookieManager.getInstance().flush()

        onLog("Rodada finalizada! (${collected.size} coletada(s))")
        return RunSummary(collected, statuses)
    }

    private suspend fun <T> withSteamNicknameTag(
        webView: WebView,
        tag: String,
        onLog: (String) -> Unit,
        block: suspend () -> T
    ): T {
        var originalNick: String? = null
        var changed = false

        try {
            onLog("[Steam] Verificando apelido atual...")
            loadUrl(webView, "https://steamcommunity.com/my/edit/info", waitMs = 4500L)
            val currentUrl = unquoteJs(evalJs(webView, "window.location.href"))
            if (currentUrl.lowercase().contains("/login")) {
                onLog("⚠️ [Steam] Não está logado na Steam — pulando troca de nick.")
            } else {
                val currentNick = unquoteJs(
                    evalJs(
                        webView,
                        "(document.querySelector('input[name=\"personaName\"]') || {}).value || ''"
                    )
                )
                if (currentNick.isNotBlank() && !currentNick.lowercase().contains(tag.lowercase())) {
                    originalNick = currentNick
                    val newNick = "$currentNick $tag"
                    if (setSteamNicknameJs(webView, newNick)) {
                        changed = true
                        onLog("✅ [Steam] Nick alterado: '$currentNick' -> '$newNick'. Aguardando sincronizar...")
                        delay(8000L)
                    }
                }
            }
            return block()
        } finally {
            val nickToRestore = originalNick
            if (changed && !nickToRestore.isNullOrBlank()) {
                onLog("[Steam] Restaurando nick original '$nickToRestore'...")
                loadUrl(webView, "https://steamcommunity.com/my/edit/info", waitMs = 4000L)
                setSteamNicknameJs(webView, nickToRestore)
                delay(2000L)
                onLog("✅ [Steam] Nick restaurado para '$nickToRestore'.")
            }
        }
    }

    private suspend fun setSteamNicknameJs(webView: WebView, newNick: String): Boolean {
        val escaped = JSONObject.quote(newNick)
        val js = """
            (function() {
                const input = document.querySelector('input[name="personaName"]');
                if (!input) return 'NO_INPUT';
                const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                setter.call(input, $escaped);
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.dispatchEvent(new Event('change', { bubbles: true }));
                const btns = Array.from(document.querySelectorAll('button'));
                const saveBtn = btns.find(b => /salvar|save/i.test((b.innerText || '').trim()));
                if (!saveBtn) return 'NO_SAVE';
                saveBtn.click();
                return 'OK';
            })();
        """.trimIndent()
        return unquoteJs(evalJs(webView, js)) == "OK"
    }

    private suspend fun collectCsgoSkins(
        webView: WebView,
        site: SiteId,
        settings: AppSettings,
        onLog: (String) -> Unit
    ): SkinReward? {
        loadUrl(webView, site.url, waitMs = 6000L)

        val title = unquoteJs(evalJs(webView, "document.title || ''"))
        if (listOf("just a moment", "attention required", "cloudflare", "um momento").any { title.lowercase().contains(it) }) {
            val msg = "Cloudflare visível ($title). Complete a verificação na tela se necessário."
            onLog("⛔ [${site.displayName}] $msg")
            errorLogs.addLog(site.displayName, msg)
            return null
        }

        val cookies = CookieManager.getInstance().getCookie("https://csgo-skins.com") ?: ""
        if (!cookies.contains("token=")) {
            val msg = "Usuário não autenticado no CSGO-SKINS (faça login na aba Login)."
            onLog("⚠️ [${site.displayName}] $msg")
            errorLogs.addLog(site.displayName, msg)
            return null
        }

        // 1. Primeiro verifica se o site já está exibindo contagem regressiva de cooldown
        val siteCooldownMs = detectCooldownOnPage(webView)

        // Procura e clica no botão Abrir caixa / Open case (case-insensitive)
        val clickResult = unquoteJs(
            evalJs(
                webView,
                """
                (function() {
                    const btns = Array.from(document.querySelectorAll('main button'));
                    const target = btns.find(b => /abrir caixa|open case/i.test((b.innerText || '').trim()));
                    if (!target) return 'NOT_FOUND';
                    if (target.disabled) return 'DISABLED';
                    target.scrollIntoView({ block: 'center' });
                    target.click();
                    return 'CLICKED';
                })();
                """.trimIndent()
            )
        )

        if (clickResult != "CLICKED") {
            if (siteCooldownMs != null) {
                store.setRemainingCooldownMs(site, siteCooldownMs)
                onLog("⏳ [${site.displayName}] Ainda em cooldown no site: faltam ${formatRemainingShort(siteCooldownMs)} (sincronizado!).")
            } else {
                val msg = "Botão 'Abrir caixa' indisponível ($clickResult) — pode estar em cooldown."
                onLog("ℹ️ [${site.displayName}] $msg")
            }
            return null
        }

        onLog("🎰 [${site.displayName}] Abrindo caixa... aguardando resultado...")

        // Aguarda até 35s a roleta terminar (.ContainerTape--list-ended) e o botão de venda/valor aparecer
        var rewardJson: JSONObject? = null
        for (i in 0 until 35) {
            delay(1000L)
            val raw = unquoteJs(
                evalJs(
                    webView,
                    """
                    (function() {
                        const ended = document.querySelector('.ContainerTape--list-ended');
                        if (!ended) return '';
                        const won = ended.querySelector('.ContainerTape_item.item--featured.item--won')
                            || ended.querySelector('.ContainerTape_item.item--won');
                        if (!won) return '';
                        const nameDiv = won.querySelector('.item_name');
                        if (!nameDiv) return '';

                        const valBtn = Array.from(document.querySelectorAll('main button'))
                            .find(b => /(R\$|US\$|\$)\s*\d/.test(b.innerText || ''));
                        // Aguarda o botão de valor renderizar após o fim da animação (até i >= 12)
                        if (!valBtn && $i < 12) return '';

                        const texts = [];
                        for (const node of nameDiv.childNodes) {
                            if (node.nodeType === 3 && node.textContent.trim()) {
                                texts.push(node.textContent.trim());
                            }
                        }
                        const skinSpan = nameDiv.querySelector('span');
                        const fullWonText = (won.innerText || '').replace(/\s+/g, ' ');
                        const wearMatch = fullWonText.match(/Factory New|Minimal Wear|Field-Tested|Well-Worn|Battle-Scarred/i);
                        const rarityVal = (texts[1] && texts[1].trim())
                            || (wearMatch ? wearMatch[0] : 'Rarity not defined');
                        const floatMatch = fullWonText.match(/\b0\.\d{3,8}\b/);
                        const rarityClass = (won.className || '') + ' ' + ((won.getAttribute('data-rarity') || ''));

                        let imageUrl = '';
                        const imgs = Array.from(won.querySelectorAll('img'));
                        for (const img of imgs) {
                            const cand = img.currentSrc || img.getAttribute('data-src') || img.getAttribute('src') || '';
                            if (cand && !cand.startsWith('data:')) {
                                try {
                                    imageUrl = new URL(cand, window.location.origin).href;
                                    break;
                                } catch (e) {}
                            }
                        }

                        return JSON.stringify({
                            gun: texts[0] || 'Not found',
                            rarity: rarityVal,
                            rarityTier: rarityClass,
                            floatVal: floatMatch ? parseFloat(floatMatch[0]) : null,
                            skin: skinSpan ? skinSpan.innerText.trim() : '',
                            image: imageUrl,
                            valueRaw: valBtn ? valBtn.innerText.trim() : ''
                        });
                    })();
                    """.trimIndent()
                )
            )
            if (raw.startsWith("{")) {
                rewardJson = JSONObject(raw)
                break
            }
        }

        if (rewardJson == null) {
            val msg = "Item sorteado não apareceu em 35s (verifique se apareceu Turnstile na tela)."
            onLog("⚠️ [${site.displayName}] $msg")
            errorLogs.addLog(site.displayName, msg)
            return null
        }

        val valueRaw = rewardJson.optString("valueRaw", "")
        val valueFloat = parseFloatCurrency(valueRaw)
        val floatVal = if (rewardJson.has("floatVal") && !rewardJson.isNull("floatVal")) {
            rewardJson.optDouble("floatVal")
        } else null
        val reward = SkinReward(
            siteKey = site.key,
            siteName = site.displayName,
            gunName = rewardJson.optString("gun", "Not found"),
            skinName = rewardJson.optString("skin", ""),
            rarity = rewardJson.optString("rarity", "Rarity not defined"),
            rarityTier = rewardJson.optString("rarityTier", "Consumidor"),
            floatValue = floatVal,
            valueDisplay = cleanCurrencyDisplay(valueRaw, valueFloat),
            valueFloat = valueFloat,
            imageUrl = rewardJson.optString("image", "").ifBlank { null }
        )

        store.addReward(reward)
        store.setLastCollectionMs(site)
        onLog("✅ [${site.displayName}] Coletada: ${reward.fullName} (${reward.valueDisplay})")
        return reward
    }

    private suspend fun collectSkinClub(
        webView: WebView,
        settings: AppSettings,
        onLog: (String) -> Unit
    ): SkinReward? {
        loadUrl(webView, SiteId.SKINCLUB_LVL3.url, waitMs = 6000L)

        val cookies = CookieManager.getInstance().getCookie("https://skin.club") ?: ""
        if (!cookies.contains("act=") && !cookies.contains("rft=")) {
            onLog("⚠️ [Skin.Club] Não está logado (faça login na aba Login).")
            return null
        }

        // Confirma no DOM que o preço é exatamente 0,00 (segurança para nunca gastar saldo real)
        val isFree = unquoteJs(
            evalJs(
                webView,
                "/(R\\$\\s*0[.,]00|\\$\\s*0[.,]00)/.test((document.body.innerText || '').replace(/\\s+/g, ' ')) ? 'FREE' : 'NOT_FREE'"
            )
        )
        if (isFree != "FREE") {
            onLog("⛔ [Skin.Club] Preço grátis (0,00) não confirmado — abortado por segurança.")
            return null
        }

        // Instala observador XHR/fetch específico para /apiv2/cases/lvl-3/open
        evalJs(
            webView,
            """
            (function() {
                window.__scOpenResp = null;
                if (!window.__scHooked) {
                    window.__scHooked = true;
                    const origOpen = XMLHttpRequest.prototype.open;
                    const origSend = XMLHttpRequest.prototype.send;
                    XMLHttpRequest.prototype.open = function(m, u, ...r) {
                        this.__u = String(u || '');
                        return origOpen.call(this, m, u, ...r);
                    };
                    XMLHttpRequest.prototype.send = function(...a) {
                        this.addEventListener('load', function() {
                            if (this.__u.includes('/apiv2/cases/lvl-3/open')) {
                                window.__scOpenResp = JSON.stringify({ status: this.status, text: this.responseText });
                            }
                        });
                        return origSend.apply(this, a);
                    };
                }
            })();
            """.trimIndent()
        )

        val clicked = unquoteJs(
            evalJs(
                webView,
                """
                (function() {
                    const btns = Array.from(document.querySelectorAll('button'));
                    const target = btns.find(b => {
                        const t = (b.innerText || '').trim().toLowerCase();
                        return (t === 'abrir' || t === 'open') && !t.includes('batalha') && !t.includes('battle');
                    });
                    if (!target || target.disabled) return 'NOT_FOUND';
                    target.scrollIntoView({ block: 'center' });
                    target.click();
                    return 'CLICKED';
                })();
                """.trimIndent()
            )
        )
        if (clicked != "CLICKED") {
            val rem = detectCooldownOnPage(webView)
            if (rem != null) {
                store.setRemainingCooldownMs(SiteId.SKINCLUB_LVL3, rem)
                onLog("⏳ [Skin.Club] Ainda em cooldown no site: faltam ${formatRemainingShort(rem)} (sincronizado!).")
            } else {
                onLog("ℹ️ [Skin.Club] Botão 'Abrir' não disponível.")
            }
            return null
        }

        var respRaw = ""
        for (i in 0 until 20) {
            delay(1000L)
            respRaw = unquoteJs(evalJs(webView, "window.__scOpenResp || ''"))
            if (respRaw.startsWith("{")) break
        }
        if (!respRaw.startsWith("{")) return null

        val wrapper = JSONObject(respRaw)
        val status = wrapper.optInt("status", 0)
        val bodyObj = try { JSONObject(wrapper.optString("text", "{}")) } catch (_: Exception) { JSONObject() }

        if (status == 403 && bodyObj.optString("message") == "case.no_free_openings") {
            onLog("ℹ️ [Skin.Club] Bloqueado por cota de depósito (case.no_free_openings).")
            return null
        }

        val dataObj = bodyObj.optJSONObject("data") ?: bodyObj
        val item = dataObj.optJSONObject("item")
            ?: dataObj.optJSONObject("drop")
            ?: dataObj.optJSONArray("drops")?.optJSONObject(0)?.optJSONObject("item")
            ?: return null

        val fullName = item.optString("market_hash_name", item.optString("name", "Not found"))
        val parts = fullName.split("|", limit = 2).map { it.trim() }
        val gun = parts.getOrElse(0) { fullName }
        val skin = parts.getOrElse(1) { "" }
        val rarity = item.optString("exterior", item.optString("quality", "Rarity not defined"))
        val rawPrice = item.optDouble("price", Double.NaN)
        val priceFloat = if (!rawPrice.isNaN()) (if (rawPrice >= 10) rawPrice / 100.0 else rawPrice) else null

        val rawFloat = item.optDouble("float_value", item.optDouble("float", Double.NaN))
        val parsedFloat = if (!rawFloat.isNaN() && rawFloat in 0.0..1.0) rawFloat else null
        val reward = SkinReward(
            siteKey = SiteId.SKINCLUB_LVL3.key,
            siteName = SiteId.SKINCLUB_LVL3.displayName,
            gunName = gun,
            skinName = skin,
            rarity = rarity,
            rarityTier = item.optString("rarity_name", item.optString("rarity", "Consumidor")),
            floatValue = parsedFloat,
            valueDisplay = priceFloat?.let { String.format(Locale.US, "$%.2f", it) } ?: "N/A",
            valueFloat = priceFloat,
            imageUrl = item.optString("image", item.optString("icon_url", "")).ifBlank { null }
        )
        store.addReward(reward)
        store.setLastCollectionMs(SiteId.SKINCLUB_LVL3)
        onLog("✅ [Skin.Club] Coletada: ${reward.fullName} (${reward.valueDisplay})")
        return reward
    }

    private suspend fun collectKeyDrop(
        webView: WebView,
        settings: AppSettings,
        onLog: (String) -> Unit
    ): SkinReward? {
        loadUrl(webView, SiteId.KEYDROP_LVL0.url, waitMs = 6000L)

        // Consulta DailyFree/index dentro do WebView
        evalJs(
            webView,
            """
            window.__kdIndex = null;
            fetch('https://key-drop.com/pt/apiData/DailyFree/index', { credentials: 'include' })
                .then(r => r.text())
                .then(t => { window.__kdIndex = t; })
                .catch(e => { window.__kdIndex = JSON.stringify({ error: String(e) }); });
            """.trimIndent()
        )
        var indexRaw = ""
        for (i in 0 until 10) {
            delay(500L)
            indexRaw = unquoteJs(evalJs(webView, "window.__kdIndex || ''"))
            if (indexRaw.startsWith("{")) break
        }
        if (!indexRaw.startsWith("{")) {
            onLog("⚠️ [Key-Drop] Não foi possível consultar DailyFree/index.")
            return null
        }

        val root = JSONObject(indexRaw)
        val levels = root.optJSONArray("levels") ?: root.optJSONObject("init")?.optJSONArray("levels")
        var lvl0: JSONObject? = null
        if (levels != null) {
            for (i in 0 until levels.length()) {
                val lv = levels.optJSONObject(i)
                if (lv != null && lv.optInt("level", -1) == 0) {
                    lvl0 = lv
                    break
                }
            }
        }
        val avail = lvl0?.optJSONObject("availability")
        val status = avail?.optString("status", "") ?: ""
        val reason = avail?.optString("reason", "") ?: ""

        if (status == "guest") {
            onLog("⚠️ [Key-Drop] Não está logado (faça login na aba Login).")
            return null
        }
        if (status == "blocked") {
            onLog("ℹ️ [Key-Drop] Bloqueado ($reason).")
            return null
        }
        if (lvl0 == null || !lvl0.optBoolean("isAvailable", false)) {
            val serverTime = root.optLong("serverTime", 0L)
            val resetAt = root.optLong("resetAt", 0L)
            val remFromApi = if (serverTime > 0L && resetAt > serverTime) (resetAt - serverTime) else detectCooldownOnPage(webView)
            if (remFromApi != null && remFromApi > 0L) {
                store.setRemainingCooldownMs(SiteId.KEYDROP_LVL0, remFromApi)
                onLog("⏳ [Key-Drop] Em cooldown no site: faltam ${formatRemainingShort(remFromApi)} (sincronizado!).")
            } else {
                onLog("ℹ️ [Key-Drop] Caixa em cooldown.")
            }
            return null
        }

        onLog("ℹ️ [Key-Drop] Disponível para abertura — clique em 'Abrir Caixa Diária' na tela.")
        return null
    }
}
