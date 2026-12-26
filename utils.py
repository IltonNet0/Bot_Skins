import datetime
import json
import os
import pickle
import re
import sqlite3
from time import sleep

from selenium.webdriver.common.by import By
from selenium.webdriver.support import expected_conditions as EC
from selenium.webdriver.support.ui import WebDriverWait

from notifications import send_telegram_error, send_telegram_message, send_telegram_photo

DB_FILE = "my_inventory.db"

locator = {
    # Key-Drop
    "join_keydrop": (By.CSS_SELECTOR, 'a[data-testid="login-via-steam-main-page-btn"], a[data-login-link="true"]'),
    "close_sell": (By.XPATH, "/html/body/div[8]/div/div/div/div[2]/div/div[3]/div[2]/button[1]"),
    "box_keydrop": (
        By.XPATH,
        '//button[@data-testid="BTN_LEVEL_PAGE_OPEN_CASE" or contains(normalize-space(.), "Abrir Caixa Diária") or contains(normalize-space(.), "Abrir agora") or contains(normalize-space(.), "Open Daily Case")]',
    ),
    "verify_avatar_keydrop": (
        By.XPATH,
        '//*[@id="check-avatar-step-1"]//button | //button[contains(normalize-space(.), "Verificar avatar") or contains(normalize-space(.), "Verificar novamente")]',
    ),

    # Skin-Club (case-insensitive: no DOM pode estar "Abrir" com CSS uppercase "ABRIR")
    "open_skinclub": (
        By.XPATH,
        '//button['
        'contains(translate(normalize-space(.), "ABCDEFGHIJKLMNOPQRSTUVWXYZÁÉÍÓÚÃÕÇ", "abcdefghijklmnopqrstuvwxyzáéíóúãõç"), "abrir") '
        'or contains(translate(normalize-space(.), "ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz"), "open")'
        '][not(contains(translate(normalize-space(.), "ABCDEFGHIJKLMNOPQRSTUVWXYZÁÉÍÓÚÃÕÇ", "abcdefghijklmnopqrstuvwxyzáéíóúãõç"), "batalha")) '
        'and not(contains(translate(normalize-space(.), "ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz"), "battle"))]',
    ),

    # CSGO-SKINS (case-insensitive para suportar PT 'Abrir caixa' e EN 'Open Case' / 'OPEN CASE')
    "box_csgoskins": (
        By.XPATH,
        '//main//button['
        'contains(translate(normalize-space(.), "ABCDEFGHIJKLMNOPQRSTUVWXYZÁÉÍÓÚÃÕÇ", "abcdefghijklmnopqrstuvwxyzáéíóúãõç"), "abrir caixa") '
        'or contains(translate(normalize-space(.), "ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz"), "open case")'
        ']',
    ),
    "box_csgoskins_fallback": (
        By.XPATH,
        "/html/body/div[1]/div/div/main/div/section[1]/div[2]/div[1]/button",
    ),
    "item_div": (
        By.CSS_SELECTOR,
        "#__layout > div > main > div > section.AppPage_section.section--control > div.section_tapes > div > div.ContainerTape.ContainerTape--list-ended > div > ul > li.ContainerTape_item.item--featured.item--won > div.item_name",
    ),
    "item_div_fallback": (
        By.CSS_SELECTOR,
        ".ContainerTape_item.item--won .item_name",
    ),
    "skin_name_fallback": (
        By.XPATH,
        "/html/body/div[1]/div/div/main/div/section[1]/div[1]/div/div[2]/div/ul/li[42]/div[1]/span",
    ),
    "value_item": (
        By.XPATH,
        '//main//button[.//span[contains(., "R$") or contains(., "$")]]//span[contains(., "R$") or contains(., "$")]',
    ),
    "value_item_fallback": (
        By.XPATH,
        "/html/body/div[1]/div/div/main/div/section[1]/div[2]/div[1]/button[1]/span/span",
    ),
    "turnstile_csgoskins": (By.CSS_SELECTOR, "#Recaptcha iframe, iframe[src*='challenges.cloudflare.com']"),
}


# ---------------------------------------------------------------------------
# Cookies & Banco de Dados
# ---------------------------------------------------------------------------

def save_cookies(driver, file_path):
    with open(file_path, "wb") as f:
        pickle.dump(driver.get_cookies(), f)


def load_cookies(driver, file_path):
    if not os.path.exists(file_path):
        print(f"⚠️ Arquivo de cookies não encontrado: {file_path}")
        return False

    with open(file_path, "rb") as f:
        cookies = pickle.load(f)

    loaded = 0
    for cookie in cookies:
        cookie_clean = dict(cookie)
        # Selenium rejeita sameSite inválido em alguns cookies exportados
        if cookie_clean.get("sameSite") not in ("Strict", "Lax", "None"):
            cookie_clean.pop("sameSite", None)
        try:
            driver.add_cookie(cookie_clean)
            loaded += 1
        except Exception:
            continue

    driver.refresh()
    return loaded > 0


def convert_to_float(value_item):
    """Converte strings monetárias ('$7.25', 'R$0.12', 'R$ 1,25', '1.234,56') ou números em float."""
    if value_item is None:
        return None
    if isinstance(value_item, (int, float)):
        return float(value_item)

    text = str(value_item).strip()
    if not text:
        return None

    match = re.search(r"-?\d[\d.,]*", text)
    if not match:
        return None

    num_str = match.group(0)
    if "," in num_str and "." in num_str:
        # Decide pelo último separador qual é o decimal
        if num_str.rfind(",") > num_str.rfind("."):
            num_str = num_str.replace(".", "").replace(",", ".")
        else:
            num_str = num_str.replace(",", "")
    elif "," in num_str:
        num_str = num_str.replace(",", ".")

    try:
        return float(num_str)
    except ValueError:
        return None


def saving_on_database(gun_name, skin_name, user_id, value, rarity, website):
    try:
        with sqlite3.connect(DB_FILE) as conn:
            cursor = conn.cursor()
            rarity_check = rarity if rarity else "Rarity not defined"
            source_site = website if website else "Website not defined"
            collection_date = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
            numeric_value = convert_to_float(value)

            sql_insert = """
                INSERT INTO skins
                (gun_name, skin_name, rarity, source_site, collection_date, value, user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?)
            """
            dados_da_skin = (
                gun_name or "Not found",
                skin_name or "",
                rarity_check,
                source_site,
                collection_date,
                numeric_value,
                user_id,
            )
            cursor.execute(sql_insert, dados_da_skin)
            conn.commit()
    except sqlite3.Error as e:
        print(f"❌ Erro ao inserir dados no banco de dados: {e}")


def search_active_users():
    with sqlite3.connect(DB_FILE) as conn:
        conn.row_factory = sqlite3.Row
        cursor = conn.cursor()
        cursor.execute("SELECT id, steam_id, nome_perfil, email, password FROM users")
        return [dict(row) for row in cursor.fetchall()]


def get_remaining_cooldown(user_id, source_sites, cooldown_hours=24):
    """
    Retorna timedelta restante caso já tenha havido coleta dentro de cooldown_hours,
    ou None se já estiver liberado para coletar.
    """
    if isinstance(source_sites, str):
        source_sites = [source_sites]

    placeholders = ",".join("?" for _ in source_sites)
    query = f"""
        SELECT MAX(collection_date)
        FROM skins
        WHERE user_id = ? AND source_site IN ({placeholders})
    """
    with sqlite3.connect(DB_FILE) as conn:
        cursor = conn.cursor()
        cursor.execute(query, [user_id, *source_sites])
        row = cursor.fetchone()

    if not row or not row[0]:
        return None

    try:
        last_dt = datetime.datetime.strptime(row[0], "%Y-%m-%d %H:%M:%S")
    except ValueError:
        return None

    next_allowed = last_dt + datetime.timedelta(hours=cooldown_hours)
    remaining = next_allowed - datetime.datetime.now()
    return remaining if remaining.total_seconds() > 0 else None


def can_collect_now(user_id, source_sites, label, cooldown_hours=24):
    remaining = get_remaining_cooldown(user_id, source_sites, cooldown_hours=cooldown_hours)
    if remaining is not None:
        total_seconds = int(remaining.total_seconds())
        hours, rem = divmod(total_seconds, 3600)
        minutes = rem // 60
        print(f"⏳ [{label}] Cooldown local de {cooldown_hours}h ativo. Faltam {hours:02d}h{minutes:02d}m.")
        return False
    return True


def format_currency_value(raw_text, value_float=None):
    """Extrai um valor monetário limpo (ex: 'R$ 0,06' ou '$7.25') removendo textos como 'Vender por'."""
    text = str(raw_text or "").strip()
    match = re.search(r"(R\$|US\$|\$)\s*\d[\d.,]*", text)
    if match:
        return re.sub(r"\s+", " ", match.group(0)).strip()
    if value_float is not None:
        return f"${value_float:.2f}"
    return text or "N/A"


def notify_reward(site_id, website, gun_name, skin_name, rarity, value_display, image_url=None):
    full_name = f"{gun_name} | {skin_name}" if skin_name else gun_name
    message = (
        f"🎉 <b>Nova Skin Coletada!</b>\n\n"
        f"🔫 <b>{full_name}</b>\n"
        f"• Site: <code>{website}</code>\n"
        f"• Desgaste/Raridade: {rarity}\n"
        f"• Valor: <b>{value_display}</b>"
    )
    if image_url:
        send_telegram_photo(site_id, image_url, message, parse_mode="HTML")
    else:
        send_telegram_message(site_id, message, parse_mode="HTML")


# ---------------------------------------------------------------------------
# Helpers de API dentro do navegador (herda sessão e Cloudflare do Chrome)
# ---------------------------------------------------------------------------

def _fetch_json_in_browser(driver, url, method="GET", headers=None, body=None, credentials="include", timeout=20):
    driver.set_script_timeout(timeout)
    script = """
        const [url, method, headers, body, credentials, callback] = arguments;
        const opts = {
            method: method || 'GET',
            credentials: credentials || 'include',
            headers: headers || {},
        };
        if (body !== null && body !== undefined) {
            opts.body = typeof body === 'string' ? body : JSON.stringify(body);
        }
        fetch(url, opts)
            .then(async (res) => {
                const text = await res.text();
                let data = text;
                try { data = JSON.parse(text); } catch (e) {}
                callback({ ok: res.ok, status: res.status, data });
            })
            .catch((err) => callback({ ok: false, status: 0, error: String(err) }));
    """
    return driver.execute_async_script(script, url, method, headers or {}, body, credentials)


def _install_fetch_observer(driver, url_substring):
    """Observa respostas fetch() e XMLHttpRequest (Axios) cujo URL contenha url_substring."""
    script = """
        const needle = arguments[0];
        window.__botCapturedResponses = [];
        window.__botNeedle = needle;

        const recordResponse = (reqUrl, status, text) => {
            if (!reqUrl || !reqUrl.includes(window.__botNeedle)) return;
            let parsed = text;
            try { parsed = JSON.parse(text); } catch (e) {}
            window.__botCapturedResponses.push({ url: reqUrl, status, data: parsed });
        };

        if (!window.__botOrigFetch) {
            window.__botOrigFetch = window.fetch.bind(window);
            window.fetch = async function(...args) {
                const response = await window.__botOrigFetch(...args);
                try {
                    const reqUrl = typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url) || '';
                    if (reqUrl.includes(window.__botNeedle)) {
                        const clone = response.clone();
                        clone.text().then((text) => recordResponse(reqUrl, response.status, text)).catch(() => {});
                    }
                } catch (e) {}
                return response;
            };
        }

        if (!window.__botOrigXhrOpen) {
            window.__botOrigXhrOpen = XMLHttpRequest.prototype.open;
            window.__botOrigXhrSend = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.open = function(method, url, ...rest) {
                this.__botUrl = typeof url === 'string' ? url : String(url || '');
                return window.__botOrigXhrOpen.call(this, method, url, ...rest);
            };
            XMLHttpRequest.prototype.send = function(...args) {
                this.addEventListener('load', function() {
                    try {
                        if (this.__botUrl && this.__botUrl.includes(window.__botNeedle)) {
                            recordResponse(this.__botUrl, this.status, this.responseText || '');
                        }
                    } catch (e) {}
                });
                return window.__botOrigXhrSend.apply(this, args);
            };
        }
    """
    driver.execute_script(script, url_substring)


def _wait_captured_response(driver, timeout=25):
    end_time = datetime.datetime.now().timestamp() + timeout
    while datetime.datetime.now().timestamp() < end_time:
        captured = driver.execute_script("return window.__botCapturedResponses || [];")
        if captured:
            return captured[-1]
        sleep(0.5)
    return None


def _get_cookie_value(driver, name):
    cookie = driver.get_cookie(name)
    return cookie["value"] if cookie else None


# ---------------------------------------------------------------------------
# Site 1: CSGO-SKINS (daily-case e cs2-case)
# ---------------------------------------------------------------------------

def csgoskins(driver, row, case_slug="daily-case", site_id=1, use_cookies_file=True, send_notification=True):
    """
    Abre uma caixa diária grátis no CSGO-SKINS ('daily-case' ou 'cs2-case').
    Não encerra o driver — o chamador (main.py) gerencia driver.quit().
    """
    url = f"https://csgo-skins.com/case/{case_slug}"
    source_label = f"CSGO-SKINS ({case_slug})"
    cooldown_keys = [source_label, "CSGO-SKINS"] if case_slug == "daily-case" else [source_label]

    if not can_collect_now(row["id"], cooldown_keys, source_label):
        return None

    try:
        driver.get(url)
        sleep(4)

        if use_cookies_file and not _get_cookie_value(driver, "token"):
            if load_cookies(driver, "csgoskins.pkl"):
                sleep(4)

        if not _get_cookie_value(driver, "token"):
            msg = "Usuário não autenticado (cookie 'token' ausente)."
            print(f"⚠️ [{source_label}] {msg}")
            send_telegram_error(source_label, msg)
            return None

        # Localiza o botão de abrir caixa (seletor estável com fallback)
        open_btn = None
        for key in ("box_csgoskins", "box_csgoskins_fallback"):
            try:
                open_btn = WebDriverWait(driver, 12).until(
                    EC.presence_of_element_located(locator[key])
                )
                break
            except Exception:
                continue

        if open_btn is None:
            page_title = (driver.title or "").strip()
            current_url = (driver.current_url or "").strip()
            title_lower = page_title.lower()
            try:
                btn_texts = [
                    b.text.strip().replace("\n", " ")
                    for b in driver.find_elements(By.CSS_SELECTOR, "main button")
                    if b.text and b.text.strip()
                ][:6]
            except Exception:
                btn_texts = []

            is_cloudflare = any(
                k in title_lower for k in ("just a moment", "attention required", "cloudflare", "um momento")
            )
            diag = f"title='{page_title}' | url='{current_url}' | buttons={btn_texts}"
            if is_cloudflare:
                msg = "Bloqueado pela verificação do Cloudflare (IP de datacenter / Just a moment)."
                print(f"⛔ [{source_label}] {msg} ({diag})")
                send_telegram_error(source_label, msg, details=diag)
            else:
                msg = "Botão 'Abrir caixa' não encontrado (cooldown, requisito ou bloqueio)."
                print(f"ℹ️ [{source_label}] {msg} ({diag})")
                send_telegram_error(source_label, msg, details=diag)
            return None

        driver.execute_script("arguments[0].scrollIntoView({block: 'center'});", open_btn)
        sleep(1)

        if not open_btn.is_enabled():
            print(f"ℹ️ [{source_label}] Botão desabilitado (cooldown ou requisito pendente).")
            return None

        WebDriverWait(driver, 15).until(EC.element_to_be_clickable(open_btn)).click()
        sleep(2)

        # Verifica se apareceu desafio Turnstile visível
        turnstiles = driver.find_elements(*locator["turnstile_csgoskins"])
        if any(el.is_displayed() for el in turnstiles):
            msg = "Cloudflare Turnstile visível — requer verificação manual."
            print(f"⚠️ [{source_label}] {msg}")
            send_telegram_error(source_label, msg)
            return None

        # Aguarda o item sorteado aparecer na roleta
        item_div = None
        for key in ("item_div", "item_div_fallback"):
            try:
                item_div = WebDriverWait(driver, 30).until(
                    EC.presence_of_element_located(locator[key])
                )
                break
            except Exception:
                continue

        if item_div is None:
            print(f"❌ [{source_label}] Item sorteado não apareceu no tempo esperado.")
            return None

        # Extrai skin_name do <span> interno (com fallback)
        skin_name = ""
        try:
            skin_name = item_div.find_element(By.TAG_NAME, "span").text.strip()
        except Exception:
            try:
                skin_name = driver.find_element(*locator["skin_name_fallback"]).text.strip()
            except Exception:
                skin_name = ""

        # Extrai gun_name e rarity dos nós de texto diretos do item_div
        script_js = """
            const element = arguments[0];
            const textNodes = [];
            for (const node of element.childNodes) {
                if (node.nodeType === 3 && node.textContent.trim() !== '') {
                    textNodes.push(node.textContent.trim());
                }
            }
            return textNodes;
        """
        texts = driver.execute_script(script_js, item_div) or []
        gun_name = texts[0] if len(texts) > 0 and texts[0] else "Not found"
        rarity = texts[1] if len(texts) > 1 and texts[1] else "Rarity not defined"

        # Extrai a URL da imagem da skin sorteada
        image_url = None
        try:
            won_li = item_div.find_element(By.XPATH, "./ancestor::li[1]")
            img_el = won_li.find_element(By.TAG_NAME, "img")
            image_url = img_el.get_attribute("src")
        except Exception:
            image_url = None

        # Extrai o valor do item e limpa textos extras ('Vender por\nR$0.06' -> 'R$0.06')
        raw_value_text = ""
        for key in ("value_item", "value_item_fallback"):
            try:
                raw_value_text = WebDriverWait(driver, 15).until(
                    EC.presence_of_element_located(locator[key])
                ).text.strip()
                if raw_value_text:
                    break
            except Exception:
                continue

        value_float = convert_to_float(raw_value_text)
        value_clean = format_currency_value(raw_value_text, value_float)

        saving_on_database(gun_name, skin_name, row["id"], value_float, rarity, source_label)

        reward = {
            "site": source_label,
            "gun_name": gun_name,
            "skin_name": skin_name,
            "rarity": rarity,
            "value_item": value_clean,
            "value_float": value_float,
            "image_url": image_url,
        }

        if send_notification:
            notify_reward(site_id, source_label, gun_name, skin_name, rarity, value_clean, image_url=image_url)
        print(f"✅ [{source_label}] Recompensa capturada: {reward}")
        return reward

    except Exception as e:
        print(f"❌ [{source_label}] Erro ao capturar skin: {e}")
        send_telegram_error(source_label, f"Erro ao capturar skin: {e}")
        return None


# ---------------------------------------------------------------------------
# Site 2: Skin.Club (API híbrida + clique seguro com preço == 0)
# ---------------------------------------------------------------------------

def _skinclub_headers(driver, is_post=False):
    headers = {
        "x-site-mode": "original",
        "x-site-type": "full",
        "x-site-url": "skin.club",
        "x-requested-with": "XMLHttpRequest",
    }
    if is_post:
        headers["content-type"] = "application/json"
    token = _get_cookie_value(driver, "act")
    if token:
        headers["authorization"] = f"Bearer {token}"
    return headers


def _extract_skinclub_reward(payload, site_label="SKIN.CLUB (lvl-3)"):
    """Extrai dados da skin a partir do JSON retornado por gate.skin.club ao abrir a caixa."""
    if not isinstance(payload, dict):
        return None

    data = payload.get("data", payload)
    item = None
    if isinstance(data, dict):
        for key in ("drop", "item", "won_item", "skin"):
            if isinstance(data.get(key), dict):
                item = data[key]
                break
        if item is None:
            for key in ("drops", "items", "openings"):
                val = data.get(key)
                if isinstance(val, list) and val:
                    first = val[0]
                    item = first.get("item", first) if isinstance(first, dict) else None
                    break
    elif isinstance(data, list) and data:
        first = data[0]
        item = first.get("item", first) if isinstance(first, dict) else None

    if not isinstance(item, dict):
        return None

    full_name = item.get("market_hash_name") or item.get("name") or item.get("title") or ""
    gun_name = item.get("weapon") or item.get("gun_name") or ""
    skin_name = item.get("skin_name") or item.get("pattern") or ""

    if not gun_name and "|" in full_name:
        parts = [p.strip() for p in full_name.split("|", 1)]
        gun_name = parts[0]
        skin_name = skin_name or parts[1]
    elif not gun_name:
        gun_name = full_name or "Not found"

    rarity = (
        item.get("exterior")
        or item.get("quality")
        or item.get("rarity_name")
        or item.get("rarity")
        or "Rarity not defined"
    )
    if isinstance(rarity, dict):
        rarity = rarity.get("name") or rarity.get("title") or "Rarity not defined"

    raw_price = item.get("price")
    # Skin.Club costuma trabalhar com valores em centavos (int) na API v2
    if isinstance(raw_price, int) and raw_price >= 10:
        price_float = round(raw_price / 100.0, 2)
    else:
        price_float = convert_to_float(raw_price)

    image_url = (
        item.get("image")
        or item.get("image_url")
        or item.get("icon_url")
        or item.get("icon")
    )

    return {
        "site": site_label,
        "gun_name": gun_name,
        "skin_name": skin_name,
        "rarity": str(rarity),
        "value_float": price_float,
        "value_item": f"${price_float:.2f}" if price_float is not None else "N/A",
        "image_url": image_url,
    }


def _skinclub_dom_shows_free(driver):
    """Fallback seguro: verifica no DOM se o preço exibido para abrir a caixa é exatamente 0,00."""
    try:
        return bool(
            driver.execute_script(
                """
                const text = (document.body.innerText || '').replace(/\\s+/g, ' ');
                return /(R\\$\\s*0[.,]00|\\$\\s*0[.,]00)/.test(text);
                """
            )
        )
    except Exception:
        return False


def skinclub(driver, row, case_slug="lvl-3", site_id=1, use_cookies_file=True, send_notification=True):
    """
    Verifica elegibilidade e preço grátis (== 0) pela API do Skin.Club antes de abrir
    (com fallback seguro no DOM se houver bloqueio de CORS).
    Garante que nunca gaste saldo real da carteira.
    """
    url = f"https://skin.club/pt/cases/open/{case_slug}"
    source_label = f"SKIN.CLUB ({case_slug})"

    if not can_collect_now(row["id"], [source_label, "SKIN.CLUB"], source_label):
        return None

    try:
        driver.get(url)
        sleep(5)

        if use_cookies_file and not _get_cookie_value(driver, "act"):
            if load_cookies(driver, "cookies_skinclub.pkl"):
                # Aguarda o frontend do Skin.Club renovar o cookie 'act' (30min) usando 'rft' (100 dias)
                for _ in range(15):
                    if _get_cookie_value(driver, "act"):
                        break
                    sleep(1)

        get_headers = _skinclub_headers(driver, is_post=False)
        post_headers = _skinclub_headers(driver, is_post=True)
        if "authorization" not in get_headers:
            msg = "Usuário não autenticado (cookie 'act' ausente)."
            print(f"⚠️ [{source_label}] {msg}")
            send_telegram_error(source_label, msg)
            return None

        # 1. Confirma sessão ativa (credentials='omit' evita bloqueio de CORS em subdomínio gate.skin.club)
        api_verified = False
        me_resp = _fetch_json_in_browser(
            driver,
            "https://gate.skin.club/apiv2/me",
            headers=get_headers,
            credentials="omit",
        )
        if me_resp and me_resp.get("ok"):
            api_verified = True
        else:
            print(f"⚠️ [{source_label}] Aviso ao consultar /apiv2/me ({me_resp}); verificando via DOM...")

        # 2. Se API respondeu, valida is_openable e calculate-price == 0
        price_is_free = False
        if api_verified:
            cases_resp = _fetch_json_in_browser(
                driver,
                "https://gate.skin.club/apiv2/v2/daily-cases?page=1&per-page=50",
                headers=get_headers,
                credentials="omit",
            )
            if cases_resp and cases_resp.get("ok") and isinstance(cases_resp.get("data"), dict):
                cases_list = cases_resp["data"].get("data") or cases_resp["data"].get("items") or []
                case_info = next((c for c in cases_list if c.get("name") == case_slug), None)
                if case_info and not case_info.get("is_openable", False):
                    print(f"ℹ️ [{source_label}] Caixa não está disponível para abertura agora (is_openable=False).")
                    return None

            price_resp = _fetch_json_in_browser(
                driver,
                f"https://gate.skin.club/apiv2/cases/{case_slug}/calculate-price",
                method="POST",
                headers=post_headers,
                body={"count": 1},
                credentials="omit",
            )
            if price_resp and price_resp.get("ok") and isinstance(price_resp.get("data"), dict):
                price_data = price_resp["data"].get("data", {})
                if isinstance(price_data, dict) and price_data.get("1") == 0:
                    price_is_free = True
        else:
            # Fallback seguro via DOM: só abre se a página mostrar explicitamente R$ 0,00 / $0.00
            price_is_free = _skinclub_dom_shows_free(driver)

        if not price_is_free:
            print(f"⛔ [{source_label}] Abertura abortada por segurança: não foi possível confirmar preço == 0.")
            return None

        # 3. Instala observador de fetch/XHR antes de clicar em ABRIR para capturar o JSON do prêmio
        _install_fetch_observer(driver, f"/apiv2/cases/{case_slug}/open")

        open_btn = WebDriverWait(driver, 15).until(
            EC.element_to_be_clickable(locator["open_skinclub"])
        )
        driver.execute_script("arguments[0].scrollIntoView({block: 'center'});", open_btn)
        sleep(1)
        open_btn.click()

        captured = _wait_captured_response(driver, timeout=25)
        if captured and captured.get("status") == 403:
            err_data = captured.get("data") if isinstance(captured.get("data"), dict) else {}
            if err_data.get("message") == "case.no_free_openings":
                dep_req = err_data.get("deposit_required")
                dep_usd = f"${dep_req / 100:.2f}" if isinstance(dep_req, (int, float)) else "depósito mínimo"
                print(
                    f"ℹ️ [{source_label}] Bloqueado por cota (case.no_free_openings): "
                    f"exige {dep_usd} de depósito para liberar novas aberturas gratuitas."
                )
                return None

        reward = _extract_skinclub_reward(captured.get("data"), site_label=source_label) if captured else None

        if not reward:
            msg = "Caixa aberta, mas não foi possível extrair o JSON do prêmio."
            print(f"⚠️ [{source_label}] {msg}: {captured}")
            send_telegram_error(source_label, msg, details=captured)
            return None

        saving_on_database(
            reward["gun_name"],
            reward["skin_name"],
            row["id"],
            reward["value_float"],
            reward["rarity"],
            source_label,
        )
        if send_notification:
            notify_reward(
                site_id,
                source_label,
                reward["gun_name"],
                reward["skin_name"],
                reward["rarity"],
                reward["value_item"],
                image_url=reward.get("image_url"),
            )
        print(f"✅ [{source_label}] Recompensa capturada: {reward}")
        return reward

    except Exception as e:
        err_msg = f"{type(e).__name__}: {getattr(e, 'msg', str(e)) or 'timeout/elemento não encontrado'}"
        print(f"❌ [{source_label}] Erro ao capturar skin: {err_msg}")
        send_telegram_error(source_label, f"Erro ao capturar skin: {err_msg}")
        return None


# ---------------------------------------------------------------------------
# Site 3: Key-Drop (verifica disponibilidade/cota pela API antes de abrir)
# ---------------------------------------------------------------------------

def _extract_keydrop_reward(payload, site_label="KEY-DROP (level 0)"):
    if not isinstance(payload, dict):
        return None

    item = payload.get("item") or payload.get("prize") or payload.get("data") or payload
    if isinstance(item, dict) and isinstance(item.get("item"), dict):
        item = item["item"]
    if not isinstance(item, dict):
        return None

    gun_name = item.get("title") or item.get("weapon") or item.get("gun") or ""
    skin_name = item.get("subtitle") or item.get("skin") or item.get("name") or ""
    rarity = item.get("condition") or item.get("wear") or item.get("rarity") or "Rarity not defined"
    raw_price = item.get("price") or item.get("value")
    price_float = convert_to_float(raw_price)
    image_url = item.get("icon") or item.get("img") or item.get("image") or item.get("image_url")

    if not gun_name and not skin_name:
        return None

    return {
        "site": site_label,
        "gun_name": gun_name or "Not found",
        "skin_name": skin_name,
        "rarity": str(rarity),
        "value_float": price_float,
        "value_item": f"${price_float:.2f}" if price_float is not None else str(raw_price or "N/A"),
        "image_url": image_url,
    }


def keydrop(driver, row, level=0, site_id=1, use_cookies_file=True, send_notification=True):
    """
    Consulta GET /pt/apiData/DailyFree/index antes de tentar abrir a caixa diária.
    Evita cliques desnecessários quando bloqueado por cota de depósito, cooldown ou avatar.
    """
    url = f"https://key-drop.com/pt/daily-case/level/{level}"
    source_label = f"KEY-DROP (level {level})"

    if not can_collect_now(row["id"], [source_label, "KEY-DROP"], source_label):
        return None

    try:
        driver.get(url)
        sleep(4)

        if use_cookies_file and not _get_cookie_value(driver, "session_id"):
            if load_cookies(driver, "key-drop.pkl"):
                sleep(4)

        # 1. Consulta status da caixa diária pela API interna
        index_resp = _fetch_json_in_browser(driver, "https://key-drop.com/pt/apiData/DailyFree/index")
        if not index_resp or not index_resp.get("ok") or not isinstance(index_resp.get("data"), dict):
            print(f"⚠️ [{source_label}] Não foi possível consultar DailyFree/index: {index_resp}")
            return None

        data = index_resp["data"]
        levels = data.get("levels") or data.get("init", {}).get("levels") or []
        level_info = next((lv for lv in levels if lv.get("level") == level), None)

        if not level_info:
            print(f"⚠️ [{source_label}] Nível {level} não encontrado na resposta da API.")
            return None

        availability = level_info.get("availability") or {}
        status = availability.get("status")
        reason = availability.get("reason")

        if status == "guest":
            msg = "Usuário não autenticado no Key-Drop."
            print(f"⚠️ [{source_label}] {msg}")
            send_telegram_error(source_label, msg)
            return None

        if status == "blocked":
            if reason == "quota":
                min_dep = availability.get("minimumDeposit")
                dep_days = availability.get("depositDays")
                print(
                    f"ℹ️ [{source_label}] Bloqueado por cota (quota): exige depósito mínimo de "
                    f"${min_dep} nos últimos {dep_days} dias."
                )
            else:
                print(f"ℹ️ [{source_label}] Indisponível: status={status}, reason={reason}.")
            return None

        # 2. Se a tarefa de avatar ainda não estiver validada, dispara checkAvatar
        tasks = level_info.get("tasks") or []
        avatar_task = next((t for t in tasks if t.get("type") == "avatar"), None)
        if avatar_task and not avatar_task.get("completed", False):
            print(f"ℹ️ [{source_label}] Avatar pendente — acionando verificação...")
            _fetch_json_in_browser(driver, "https://key-drop.com/pt/apiData/DailyFree/checkAvatar")
            sleep(3)

        if not level_info.get("isAvailable", False):
            print(f"ℹ️ [{source_label}] Caixa em cooldown (isAvailable=False).")
            return None

        # 3. Instala observador de fetch para capturar o JSON retornado por DailyFree/open
        _install_fetch_observer(driver, "apiData/DailyFree/open")

        try:
            WebDriverWait(driver, 5).until(EC.element_to_be_clickable(locator["close_sell"])).click()
        except Exception:
            pass

        open_btn = WebDriverWait(driver, 15).until(
            EC.element_to_be_clickable(locator["box_keydrop"])
        )
        driver.execute_script("arguments[0].scrollIntoView({block: 'center'});", open_btn)
        sleep(1)
        open_btn.click()

        captured = _wait_captured_response(driver, timeout=25)
        reward = _extract_keydrop_reward(captured.get("data"), site_label=source_label) if captured else None

        if not reward:
            print(f"⚠️ [{source_label}] Abertura acionada, mas sem prêmio no JSON capturado: {captured}")
            return None

        saving_on_database(
            reward["gun_name"],
            reward["skin_name"],
            row["id"],
            reward["value_float"],
            reward["rarity"],
            source_label,
        )
        if send_notification:
            notify_reward(
                site_id,
                source_label,
                reward["gun_name"],
                reward["skin_name"],
                reward["rarity"],
                reward["value_item"],
                image_url=reward.get("image_url"),
            )
        print(f"✅ [{source_label}] Recompensa capturada: {reward}")
        return reward

    except Exception as e:
        print(f"❌ [{source_label}] Erro ao capturar skin: {e}")
        send_telegram_error(source_label, f"Erro ao capturar skin: {e}")
        return None
