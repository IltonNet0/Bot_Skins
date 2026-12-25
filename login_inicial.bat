@echo off
chcp 65001 >nul
set "PYTHONIOENCODING=utf-8"
set "PYTHONUTF8=1"
cd /d "%~dp0"

echo ==============================================
echo   Bot_Skins - Configuracao Inicial de Login
echo ==============================================
echo.
echo Vai abrir um Chrome exclusivo do bot (pasta chrome_profile).
echo Faca login na Steam e nos sites UMA UNICA VEZ.
echo Depois disso, o executar_bot.bat ja abrira tudo logado!
echo.

if not exist "venv\Scripts\python.exe" (
    echo [ERRO] Ambiente virtual venv\Scripts\python.exe nao encontrado.
    pause
    exit /b 1
)

"venv\Scripts\python.exe" main.py --login
pause
