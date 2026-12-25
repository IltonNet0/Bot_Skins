import datetime
import html
import json
import sqlite3
from time import sleep

import requests

DB_FILE = "my_inventory.db"


def search_active_sites(site_id):
    with sqlite3.connect(DB_FILE) as conn:
        conn.row_factory = sqlite3.Row
        cursor = conn.cursor()
        cursor.execute(
            "SELECT id, site_link, telegram_token, chat_id, message_thread_id FROM sites WHERE id = ?;",
            (site_id,),
        )
        row = cursor.fetchone()
        if row is None and site_id != 1:
            cursor.execute(
                "SELECT id, site_link, telegram_token, chat_id, message_thread_id FROM sites WHERE id = 1;"
            )
            row = cursor.fetchone()
    return row


def _get_telegram_config(site_id):
    telegram = search_active_sites(site_id)
    if not telegram or not telegram["telegram_token"] or not telegram["chat_id"]:
        print(f"⚠️ Configuração do Telegram não encontrada para site_id={site_id}.")
        return None
    return telegram


def _get_error_topic_config():
    with sqlite3.connect(DB_FILE) as conn:
        conn.row_factory = sqlite3.Row
        cursor = conn.cursor()
        row = cursor.execute(
            "SELECT id, site_link, telegram_token, chat_id, message_thread_id FROM sites WHERE site_link = 'telegram_errors' LIMIT 1;"
        ).fetchone()
    if row and row["telegram_token"] and row["chat_id"]:
        return row
    return _get_telegram_config(1)


def send_telegram_error(source, error_message, details=None):
    """Envia alertas de erro para o tópico dedicado '🚨 Erros Bot' no Telegram."""
    telegram = _get_error_topic_config()
    if not telegram:
        return False

    now = datetime.datetime.now().strftime("%d/%m/%Y %H:%M:%S")
    safe_source = html.escape(str(source))
    safe_error = html.escape(str(error_message))

    lines = [
        f"🚨 <b>Erro no Bot_Skins</b>",
        f"• Origem: <code>{safe_source}</code>",
        f"• Horário: {now}",
        f"• Motivo: {safe_error}",
    ]
    if details:
        trimmed = str(details).strip()[-1500:]
        lines.append(f"\n<pre>{html.escape(trimmed)}</pre>")

    url_api = f"https://api.telegram.org/bot{telegram['telegram_token']}/sendMessage"
    payload = {
        "chat_id": telegram["chat_id"],
        "text": "\n".join(lines),
        "parse_mode": "HTML",
        "disable_web_page_preview": True,
    }
    if telegram["message_thread_id"] is not None:
        payload["message_thread_id"] = telegram["message_thread_id"]

    ok, _ = _post_with_retry(url_api, json_payload=payload)
    if ok:
        print(f"🚨 Erro reportado no tópico de erros do Telegram ({source}).")
    return ok


def _post_with_retry(url, json_payload=None, data_payload=None, files=None, retries=2):
    for attempt in range(1, retries + 1):
        try:
            response = requests.post(
                url,
                json=json_payload,
                data=data_payload,
                files=files,
                timeout=20,
            )
            if response.status_code == 200:
                return True, response
            print(
                f"⚠️ Telegram falhou (tentativa {attempt}/{retries}) "
                f"Status: {response.status_code}, Resposta: {response.text}"
            )
        except Exception as e:
            print(f"⚠️ Erro ao enviar para o Telegram (tentativa {attempt}/{retries}): {e}")
        if attempt < retries:
            sleep(2)
    return False, None


def _download_image_bytes(image_url):
    if not image_url or not str(image_url).startswith(("http://", "https://")):
        return None
    try:
        resp = requests.get(
            image_url,
            timeout=15,
            headers={"User-Agent": "Mozilla/5.0"},
        )
        if resp.status_code == 200 and resp.content:
            return resp.content
    except Exception as e:
        print(f"⚠️ Não foi possível baixar imagem da skin ({image_url}): {e}")
    return None


def send_telegram_message(site_id, menssage, parse_mode="HTML"):
    telegram = _get_telegram_config(site_id)
    if not telegram:
        return False

    url_api = f"https://api.telegram.org/bot{telegram['telegram_token']}/sendMessage"
    payload = {
        "chat_id": telegram["chat_id"],
        "text": menssage,
        "parse_mode": parse_mode,
        "disable_web_page_preview": True,
    }
    if telegram["message_thread_id"] is not None:
        payload["message_thread_id"] = telegram["message_thread_id"]

    ok, _ = _post_with_retry(url_api, json_payload=payload)
    if ok:
        print("📩 Mensagem enviada ao Telegram com sucesso.")
    return ok


def send_telegram_photo(site_id, image_url, caption, parse_mode="HTML"):
    telegram = _get_telegram_config(site_id)
    if not telegram:
        return False

    img_bytes = _download_image_bytes(image_url)
    if not img_bytes:
        return send_telegram_message(site_id, caption, parse_mode=parse_mode)

    url_api = f"https://api.telegram.org/bot{telegram['telegram_token']}/sendPhoto"
    data = {
        "chat_id": telegram["chat_id"],
        "caption": caption[:1024],
        "parse_mode": parse_mode,
    }
    if telegram["message_thread_id"] is not None:
        data["message_thread_id"] = telegram["message_thread_id"]

    ok, _ = _post_with_retry(
        url_api,
        data_payload=data,
        files={"photo": ("skin.png", img_bytes)},
    )
    if ok:
        print("📸 Foto + mensagem enviadas ao Telegram com sucesso.")
        return True

    return send_telegram_message(site_id, caption, parse_mode=parse_mode)


def send_telegram_collection_report(site_id, user_name, rewards, site_statuses=None):
    """
    Envia um relatório consolidado e bem formatado de TODAS as skins coletadas na rodada,
    anexando as fotos das skins quando disponíveis (sendPhoto para 1 foto, sendMediaGroup para 2+).
    """
    telegram = _get_telegram_config(site_id)
    if not telegram:
        return False

    lines = [f"🎁 <b>Relatório de Coleta — {user_name}</b>\n"]

    total_value = 0.0
    if rewards:
        lines.append(f"✅ <b>Skins coletadas ({len(rewards)}):</b>")
        for idx, r in enumerate(rewards, start=1):
            gun = r.get("gun_name") or "Arma"
            skin = r.get("skin_name") or ""
            full_name = f"{gun} | {skin}" if skin else gun
            rarity = r.get("rarity") or "-"
            val_str = r.get("value_item") or "N/A"
            site = r.get("site") or ""
            if isinstance(r.get("value_float"), (int, float)):
                total_value += float(r["value_float"])
            lines.append(
                f"\n<b>{idx}. {full_name}</b>\n"
                f"   • Site: <code>{site}</code>\n"
                f"   • Desgaste/Raridade: {rarity}\n"
                f"   • Valor: <b>{val_str}</b>"
            )
        lines.append(f"\n💰 <b>Total estimado da rodada:</b> {total_value:.2f}")
    else:
        lines.append("ℹ️ Nenhuma nova skin foi coletada nesta execução.")

    if site_statuses:
        lines.append("\n📋 <b>Status dos sites:</b>")
        for st in site_statuses:
            lines.append(f"• {st}")

    report_text = "\n".join(lines)

    # Baixa as fotos disponíveis das skins coletadas
    photos = []
    for r in rewards:
        img_url = r.get("image_url")
        img_bytes = _download_image_bytes(img_url) if img_url else None
        if img_bytes:
            photos.append((r, img_bytes))

    # Caso 1: exatamente 1 foto -> sendPhoto com legenda completa (se couber em 1024 chars)
    if len(photos) == 1 and len(report_text) <= 1024:
        url_api = f"https://api.telegram.org/bot{telegram['telegram_token']}/sendPhoto"
        data = {
            "chat_id": telegram["chat_id"],
            "caption": report_text,
            "parse_mode": "HTML",
        }
        if telegram["message_thread_id"] is not None:
            data["message_thread_id"] = telegram["message_thread_id"]
        ok, _ = _post_with_retry(
            url_api,
            data_payload=data,
            files={"photo": ("skin.png", photos[0][1])},
        )
        if ok:
            print("📸 Relatório com foto enviado ao Telegram com sucesso.")
            return True

    # Caso 2: 2 ou mais fotos -> sendMediaGroup (álbum) com legenda na primeira foto
    if len(photos) >= 2:
        url_api = f"https://api.telegram.org/bot{telegram['telegram_token']}/sendMediaGroup"
        media = []
        files = {}
        for idx, (r, img_bytes) in enumerate(photos[:10]):
            attach_name = f"photo_{idx}"
            files[attach_name] = (f"skin_{idx}.png", img_bytes)
            item = {"type": "photo", "media": f"attach://{attach_name}"}
            if idx == 0 and len(report_text) <= 1024:
                item["caption"] = report_text
                item["parse_mode"] = "HTML"
            media.append(item)

        data = {
            "chat_id": telegram["chat_id"],
            "media": json.dumps(media),
        }
        if telegram["message_thread_id"] is not None:
            data["message_thread_id"] = telegram["message_thread_id"]

        ok, _ = _post_with_retry(url_api, data_payload=data, files=files)
        if ok:
            print(f"📸 Álbum com {len(media)} foto(s) enviado ao Telegram com sucesso.")
            if len(report_text) > 1024:
                send_telegram_message(site_id, report_text, parse_mode="HTML")
            return True

    # Fallback: envia apenas texto formatado em HTML
    return send_telegram_message(site_id, report_text, parse_mode="HTML")
