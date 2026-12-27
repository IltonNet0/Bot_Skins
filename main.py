import os
import sys
import traceback

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")

import undetected_chromedriver as uc

from notifications import send_telegram_collection_report, send_telegram_error
from steam_profile import SteamProfileGuard
from utils import (
    can_collect_now,
    csgoskins,
    keydrop,
    save_cookies,
    search_active_users,
    skinclub,
)

# Perfil dedicado do Chrome dentro do projeto: mantém Steam e todos os sites logados
# sem conflitar com o seu Chrome principal aberto.
DEFAULT_PROFILE_DIR = os.path.abspath("chrome_profile")
CHROME_USER_DATA_DIR = os.getenv("CHROME_USER_DATA_DIR", DEFAULT_PROFILE_DIR)

# Key-Drop: caminho opcional do avatar exigido (até XP nível 20)
KEYDROP_AVATAR_PATH = os.getenv("KEYDROP_AVATAR_PATH", "avatars/keydrop.jpg")
AUTO_SWAP_STEAM_AVATAR = os.getenv("AUTO_SWAP_STEAM_AVATAR", "0") == "1"
ORIGINAL_AVATAR_PATH = os.getenv("ORIGINAL_AVATAR_PATH")

# CSGO-SKINS (cs2-case): exige 'SKINS' no apelido da Steam (restaurado automaticamente ao final)
AUTO_SWAP_CS2_NICKNAME = os.getenv("AUTO_SWAP_CS2_NICKNAME", "1") == "1"

# Flags opcionais para ativar/desativar sites (ex: desativar Key-Drop na nuvem)
ENABLE_SKINCLUB = os.getenv("ENABLE_SKINCLUB", "1") == "1"
ENABLE_KEYDROP = os.getenv("ENABLE_KEYDROP", "1") == "1"


def build_driver():
    options = uc.ChromeOptions()
    options.add_argument("--start-maximized")

    # Flags recomendadas para Chrome rodar de forma estável em servidores Linux (GitHub Actions / Docker)
    if sys.platform.startswith("linux"):
        options.add_argument("--no-sandbox")
        options.add_argument("--disable-dev-shm-usage")

    if CHROME_USER_DATA_DIR:
        os.makedirs(CHROME_USER_DATA_DIR, exist_ok=True)
        options.add_argument(f"--user-data-dir={CHROME_USER_DATA_DIR}")

    version_main_env = os.getenv("CHROME_VERSION_MAIN")
    binary_path = os.getenv("CHROME_BINARY_PATH")
    if not binary_path and sys.platform.startswith("linux"):
        for candidate in ("/usr/bin/google-chrome", "/usr/bin/chromium", "/usr/bin/chromium-browser"):
            if os.path.exists(candidate):
                binary_path = candidate
                break

    kwargs = {"options": options}
    if binary_path:
        kwargs["browser_executable_path"] = binary_path
    if version_main_env and version_main_env.isdigit():
        kwargs["version_main"] = int(version_main_env)

    return uc.Chrome(**kwargs)


def setup_login():
    """
    Abre o Chrome no perfil dedicado do bot com Steam, CSGO-SKINS, Skin.Club e Key-Drop
    para você fazer login UMA ÚNICA VEZ. Ao pressionar Enter, salva também os cookies .pkl.
    """
    sites = [
        ("Steam", "https://steamcommunity.com/login/home/", None),
        ("CSGO-SKINS", "https://csgo-skins.com/case/daily-case", "csgoskins.pkl"),
        ("Skin.Club", "https://skin.club/pt/cases/open/lvl-3", "cookies_skinclub.pkl"),
        ("Key-Drop", "https://key-drop.com/pt/daily-case/level/0", "key-drop.pkl"),
    ]

    print(f"🔐 Abrindo Chrome com perfil dedicado em: {CHROME_USER_DATA_DIR}")
    driver = build_driver()
    try:
        for idx, (name, url, _) in enumerate(sites):
            if idx == 0:
                driver.get(url)
            else:
                driver.switch_to.new_window("tab")
                driver.get(url)

        print("\n=== PASSO ÚNICO DE LOGIN ===")
        print("1. Faça login na Steam na primeira aba.")
        print("2. Faça login no CSGO-SKINS, Skin.Club e Key-Drop nas abas seguintes.")
        print("3. Quando todos estiverem logados, volte aqui e pressione ENTER.")
        input("\nPressione ENTER após concluir os logins...")

        # Salva também os .pkl como backup (útil para rodar em nuvem/Docker)
        handles = driver.window_handles
        for idx, (name, url, pkl_file) in enumerate(sites):
            if pkl_file and idx < len(handles):
                try:
                    driver.switch_to.window(handles[idx])
                    save_cookies(driver, pkl_file)
                    print(f"💾 Cookies de {name} salvos em {pkl_file}")
                except Exception as e:
                    print(f"⚠️ Não foi possível salvar cookies de {name}: {e}")

        print("\n✅ Sessões salvas! Nas próximas execuções de executar_bot.bat os sites já abrirão logados.")
    finally:
        driver.quit()


def _has_pending_collections(list_users):
    for row in list_users:
        uid = row["id"]
        checks = [
            (["CSGO-SKINS (daily-case)", "CSGO-SKINS"], "CSGO-SKINS (daily-case)"),
            (["CSGO-SKINS (cs2-case)"], "CSGO-SKINS (cs2-case)"),
        ]
        if ENABLE_SKINCLUB:
            checks.append((["SKIN.CLUB (lvl-3)", "SKIN.CLUB"], "SKIN.CLUB (lvl-3)"))
        if ENABLE_KEYDROP:
            checks.append((["KEY-DROP (level 0)", "KEY-DROP"], "KEY-DROP (level 0)"))
        if any(can_collect_now(uid, keys, label) for keys, label in checks):
            return True
    return False


def run():
    list_users = search_active_users()
    if not list_users:
        print("⚠️ Nenhum usuário encontrado na tabela 'users'.")
        return

    if not _has_pending_collections(list_users):
        print("⏳ Todos os sites ainda estão no período de cooldown de 24h. Nada a coletar agora.")
        return

    # Usa cookies .pkl apenas como fallback se o perfil persistente não estiver autenticado
    use_cookies_file = True
    driver = build_driver()

    try:
        for row in list_users:
            user_label = row.get("nome_perfil") or f"ID {row['id']}"
            print(f"\n=== Executando coleta para usuário: {user_label} ===")

            collected_rewards = []
            site_statuses = []

            # 1A. CSGO-SKINS - Daily Case (pula automaticamente se já coletou nas últimas 24h)
            if can_collect_now(row["id"], ["CSGO-SKINS (daily-case)", "CSGO-SKINS"], "CSGO-SKINS (daily-case)"):
                r = csgoskins(
                    driver,
                    row,
                    case_slug="daily-case",
                    site_id=1,
                    use_cookies_file=use_cookies_file,
                    send_notification=False,
                )
                if r:
                    collected_rewards.append(r)
                    site_statuses.append("✅ CSGO-SKINS (daily-case): coletada")
                else:
                    site_statuses.append("⚠️ CSGO-SKINS (daily-case): não coletada")
            else:
                site_statuses.append("⏭️ CSGO-SKINS (daily-case): já coletada (<24h)")

            # 1B. CSGO-SKINS - CS2 Case (altera e restaura nick 'SKINS' automaticamente)
            if can_collect_now(row["id"], ["CSGO-SKINS (cs2-case)"], "CSGO-SKINS (cs2-case)"):
                if AUTO_SWAP_CS2_NICKNAME:
                    with SteamProfileGuard(driver, nickname_tag="SKINS", wait_after_nickname=10):
                        r = csgoskins(
                            driver,
                            row,
                            case_slug="cs2-case",
                            site_id=1,
                            use_cookies_file=use_cookies_file,
                            send_notification=False,
                        )
                else:
                    r = csgoskins(
                        driver,
                        row,
                        case_slug="cs2-case",
                        site_id=1,
                        use_cookies_file=use_cookies_file,
                        send_notification=False,
                    )
                if r:
                    collected_rewards.append(r)
                    site_statuses.append("✅ CSGO-SKINS (cs2-case): coletada")
                else:
                    site_statuses.append("⚠️ CSGO-SKINS (cs2-case): não coletada")
            else:
                site_statuses.append("⏭️ CSGO-SKINS (cs2-case): já coletada (<24h)")

            # 2. Skin.Club (verifica preço == 0 via API/DOM antes de abrir)
            if not ENABLE_SKINCLUB:
                site_statuses.append("⏭️ SKIN.CLUB (lvl-3): desativado")
            elif can_collect_now(row["id"], ["SKIN.CLUB (lvl-3)", "SKIN.CLUB"], "SKIN.CLUB (lvl-3)"):
                r = skinclub(
                    driver,
                    row,
                    case_slug="lvl-3",
                    site_id=1,
                    use_cookies_file=use_cookies_file,
                    send_notification=False,
                )
                if r:
                    collected_rewards.append(r)
                    site_statuses.append("✅ SKIN.CLUB (lvl-3): coletada")
                else:
                    site_statuses.append("ℹ️ SKIN.CLUB (lvl-3): indisponível/cota")
            else:
                site_statuses.append("⏭️ SKIN.CLUB (lvl-3): já coletada (<24h)")

            # 3. Key-Drop (verifica disponibilidade/cota pela API antes de abrir)
            if not ENABLE_KEYDROP:
                site_statuses.append("⏭️ KEY-DROP (level 0): desativado")
            elif can_collect_now(row["id"], ["KEY-DROP (level 0)", "KEY-DROP"], "KEY-DROP (level 0)"):
                if AUTO_SWAP_STEAM_AVATAR and os.path.exists(KEYDROP_AVATAR_PATH):
                    with SteamProfileGuard(
                        driver,
                        avatar_path=KEYDROP_AVATAR_PATH,
                        original_avatar_path=ORIGINAL_AVATAR_PATH,
                    ):
                        r = keydrop(
                            driver,
                            row,
                            level=0,
                            site_id=1,
                            use_cookies_file=use_cookies_file,
                            send_notification=False,
                        )
                else:
                    r = keydrop(
                        driver,
                        row,
                        level=0,
                        site_id=1,
                        use_cookies_file=use_cookies_file,
                        send_notification=False,
                    )
                if r:
                    collected_rewards.append(r)
                    site_statuses.append("✅ KEY-DROP (level 0): coletada")
                else:
                    site_statuses.append("ℹ️ KEY-DROP (level 0): indisponível/cota")
            else:
                site_statuses.append("⏭️ KEY-DROP (level 0): já coletada (<24h)")

            # Envia 1 relatório consolidado no Telegram com TODAS as skins coletadas + fotos
            if collected_rewards:
                send_telegram_collection_report(1, user_label, collected_rewards, site_statuses)
    except Exception as e:
        print(f"❌ Erro crítico no fluxo principal: {e}")
        send_telegram_error("MAIN / RPA", f"Erro crítico no fluxo principal: {e}", details=traceback.format_exc())
        raise
    finally:
        driver.quit()


if __name__ == "__main__":
    if "--login" in sys.argv:
        setup_login()
    else:
        run()
