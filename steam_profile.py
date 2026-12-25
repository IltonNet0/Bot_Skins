import os
from time import sleep

import requests
from selenium.common.exceptions import ElementClickInterceptedException
from selenium.webdriver.common.by import By
from selenium.webdriver.support import expected_conditions as EC
from selenium.webdriver.support.ui import WebDriverWait

STEAM_EDIT_INFO_URL = "https://steamcommunity.com/my/edit/info"
STEAM_EDIT_AVATAR_URL = "https://steamcommunity.com/my/edit/avatar"

AVATARS_DIR = "avatars"
DEFAULT_BACKUP_AVATAR = os.path.join(AVATARS_DIR, "original_backup.jpg")


def _is_steam_logged_in(driver):
    return "/login" not in (driver.current_url or "").lower()


def _click_save_button(driver, timeout=15):
    xpath = "//button[contains(normalize-space(.), 'Salvar') or contains(normalize-space(.), 'Save')]"
    btn = WebDriverWait(driver, timeout).until(EC.element_to_be_clickable((By.XPATH, xpath)))
    driver.execute_script("arguments[0].scrollIntoView({block: 'center'});", btn)
    sleep(0.5)
    try:
        btn.click()
    except ElementClickInterceptedException:
        sleep(2)
        driver.execute_script("arguments[0].click();", btn)


def get_steam_nickname(driver):
    """Retorna o apelido atual do perfil Steam logado (ou None se não estiver logado)."""
    driver.get(STEAM_EDIT_INFO_URL)
    sleep(2)
    if not _is_steam_logged_in(driver):
        print("⚠️ [STEAM] Sessão da Steam não está logada no navegador.")
        return None

    name_input = WebDriverWait(driver, 15).until(
        EC.presence_of_element_located((By.NAME, "personaName"))
    )
    return name_input.get_attribute("value") or ""


def set_steam_nickname(driver, new_name):
    """Altera o apelido do perfil Steam logado."""
    driver.get(STEAM_EDIT_INFO_URL)
    sleep(2)
    if not _is_steam_logged_in(driver):
        print("⚠️ [STEAM] Sessão da Steam não está logada no navegador.")
        return False

    name_input = WebDriverWait(driver, 15).until(
        EC.presence_of_element_located((By.NAME, "personaName"))
    )
    current = name_input.get_attribute("value") or ""
    if current == new_name:
        print(f"ℹ️ [STEAM] Nick já está definido como '{new_name}'.")
        return True

    name_input.clear()
    name_input.send_keys(new_name)
    _click_save_button(driver)
    sleep(2)
    print(f"✅ [STEAM] Nick alterado: '{current}' -> '{new_name}'")
    return True


def backup_current_avatar(driver, output_path=DEFAULT_BACKUP_AVATAR):
    """Baixa a imagem do avatar atual da Steam antes de alterá-lo, para restauração fiel."""
    driver.get(STEAM_EDIT_AVATAR_URL)
    sleep(2)
    if not _is_steam_logged_in(driver):
        print("⚠️ [STEAM] Sessão da Steam não está logada no navegador.")
        return None

    img_urls = driver.execute_script(
        """
        const imgs = Array.from(document.querySelectorAll('img'));
        return imgs
            .map(img => img.src || '')
            .filter(src => src.includes('steamstatic.com') && (src.includes('_full') || src.includes('avatars')));
        """
    )
    if not img_urls:
        print("⚠️ [STEAM] Não foi possível localizar a URL do avatar atual para backup.")
        return None

    # Prioriza a versão _full (184x184)
    chosen = next((u for u in img_urls if "_full" in u), img_urls[0])
    os.makedirs(os.path.dirname(output_path) or ".", exist_ok=True)

    resp = requests.get(chosen, timeout=15)
    resp.raise_for_status()
    with open(output_path, "wb") as f:
        f.write(resp.content)

    print(f"💾 [STEAM] Backup do avatar original salvo em: {output_path}")
    return os.path.abspath(output_path)


def set_steam_avatar(driver, image_path, wait_seconds=25):
    """
    Envia uma imagem como avatar da Steam usando <input type="file"> (sem pynput / sem janela do Windows).
    """
    abs_path = os.path.abspath(image_path)
    if not os.path.exists(abs_path):
        print(f"❌ [STEAM] Arquivo de avatar não encontrado: {abs_path}")
        return False

    driver.get(STEAM_EDIT_AVATAR_URL)
    sleep(2)
    if not _is_steam_logged_in(driver):
        print("⚠️ [STEAM] Sessão da Steam não está logada no navegador.")
        return False

    file_input = WebDriverWait(driver, 15).until(
        EC.presence_of_element_located((By.CSS_SELECTOR, 'input[type="file"]'))
    )
    file_input.send_keys(abs_path)
    sleep(2)

    _click_save_button(driver)
    print(f"✅ [STEAM] Avatar enviado ({os.path.basename(abs_path)}). Aguardando {wait_seconds}s para propagação...")
    sleep(wait_seconds)
    return True


class SteamProfileGuard:
    """
    Context manager que altera temporariamente o nick e/ou avatar da Steam
    e SEMPRE restaura os originais ao sair do bloco (mesmo em caso de erro).

    Exemplo:
        with SteamProfileGuard(driver, nickname_tag="SKINS"):
            csgoskins(driver, row, case_slug="cs2-case")
    """

    def __init__(
        self,
        driver,
        nickname_tag=None,
        avatar_path=None,
        original_avatar_path=None,
        wait_after_nickname=10,
        wait_after_avatar=25,
    ):
        self.driver = driver
        self.nickname_tag = nickname_tag
        self.avatar_path = avatar_path
        self.original_avatar_path = original_avatar_path
        self.wait_after_nickname = wait_after_nickname
        self.wait_after_avatar = wait_after_avatar

        self._original_nickname = None
        self._nickname_changed = False
        self._backup_avatar_path = None
        self._avatar_changed = False

    def __enter__(self):
        if self.nickname_tag:
            current_nick = get_steam_nickname(self.driver)
            if current_nick is not None and self.nickname_tag.lower() not in current_nick.lower():
                self._original_nickname = current_nick
                new_nick = f"{current_nick} {self.nickname_tag}".strip()
                if set_steam_nickname(self.driver, new_nick):
                    self._nickname_changed = True
                    if self.wait_after_nickname > 0:
                        print(f"⏳ [STEAM] Aguardando {self.wait_after_nickname}s para sincronizar o novo nick...")
                        sleep(self.wait_after_nickname)

        if self.avatar_path:
            if self.original_avatar_path and os.path.exists(self.original_avatar_path):
                self._backup_avatar_path = os.path.abspath(self.original_avatar_path)
            else:
                self._backup_avatar_path = backup_current_avatar(self.driver)

            if self._backup_avatar_path:
                if set_steam_avatar(self.driver, self.avatar_path, wait_seconds=self.wait_after_avatar):
                    self._avatar_changed = True
            else:
                print(
                    "⚠️ [STEAM] Alteração de avatar pulada porque não foi possível garantir "
                    "backup do avatar original."
                )

        return self

    def __exit__(self, exc_type, exc_val, exc_tb):
        if self._nickname_changed and self._original_nickname is not None:
            try:
                set_steam_nickname(self.driver, self._original_nickname)
            except Exception as e:
                print(f"❌ [STEAM] Falha ao restaurar nick original '{self._original_nickname}': {e}")

        if self._avatar_changed and self._backup_avatar_path:
            try:
                set_steam_avatar(self.driver, self._backup_avatar_path, wait_seconds=5)
            except Exception as e:
                print(f"❌ [STEAM] Falha ao restaurar avatar original: {e}")

        # Não suprime exceções do bloco interno
        return False
