@echo off
chcp 65001 >nul
set "PYTHONIOENCODING=utf-8"
set "PYTHONUTF8=1"
cd /d "%~dp0"

REM === Configuracoes opcionais ===
REM Por padrao o bot usa a pasta local .\chrome_profile (rode login_inicial.bat 1 vez).
REM set "CHROME_USER_DATA_DIR=%LOCALAPPDATA%\Google\Chrome\User Data"

REM Altera e restaura automaticamente o nick da Steam com 'SKINS' para a cs2-case (1 = ativo, 0 = desativado):
set "AUTO_SWAP_CS2_NICKNAME=1"

REM Trocar e restaurar automaticamente o avatar da Steam para o Key-Drop (1 = ativo, 0 = desativado):
REM set "AUTO_SWAP_STEAM_AVATAR=1"
REM set "ORIGINAL_AVATAR_PATH=avatars\original.jpg"

if not exist "logs" mkdir "logs"

if not exist "venv\Scripts\python.exe" (
    echo [ERRO] Ambiente virtual venv\Scripts\python.exe nao encontrado. >> "logs\ultimo_exec.log"
    exit /b 1
)

echo ============================================== > "logs\ultimo_exec.log"
echo   Bot_Skins - Inicio (%date% %time%) >> "logs\ultimo_exec.log"
echo ============================================== >> "logs\ultimo_exec.log"

"venv\Scripts\python.exe" main.py >> "logs\ultimo_exec.log" 2>&1
set "EXIT_CODE=%ERRORLEVEL%"

echo Finalizado com codigo %EXIT_CODE% em %date% %time% >> "logs\ultimo_exec.log"
exit /b %EXIT_CODE%
