import datetime
import os
import traceback
from time import sleep

from main import run
from notifications import send_telegram_error

# Intervalo entre verificações (em minutos).
# Como cada site já tem trava de 24h no SQLite, checar a cada 60 min garante
# que assim que completar 24h da última coleta o bot abre a próxima caixa.
CHECK_INTERVAL_MINUTES = int(os.getenv("CHECK_INTERVAL_MINUTES", "60"))


def main():
    print(
        f"🕒 Scheduler iniciado (verificando a cada {CHECK_INTERVAL_MINUTES} min, "
        f"respeitando cooldown de 24h por site)."
    )
    while True:
        now = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        print(f"\n[{now}] Verificando caixas disponíveis...")
        try:
            run()
        except Exception as e:
            print(f"❌ Erro inesperado na rodada do scheduler: {e}")
            send_telegram_error("SCHEDULER", f"Erro inesperado na rodada: {e}", details=traceback.format_exc())

        sleep(CHECK_INTERVAL_MINUTES * 60)


if __name__ == "__main__":
    main()
