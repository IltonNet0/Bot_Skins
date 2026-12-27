# 🚀 Guia de Deploy 24/7 Grátis na Nuvem (Google Cloud Always Free — CPF)

Este guia coloca o **Bot_Skins** rodando **24/7 grátis para sempre** no **Google Cloud Always Free** (aceita Pessoa Física / CPF), respeitando o cooldown de 24h e enviando skins (com foto) e erros no Telegram.

---

## 1. Criar conta no Google Cloud (Pessoa Física)

1. Acesse [https://cloud.google.com/free](https://cloud.google.com/free) e clique em **Comece gratuitamente**.
2. Faça login com sua conta Google, selecione **Brasil** e em **Tipo de conta** escolha **Individual** (Pessoa Física / CPF).
3. Informe seu CPF e cartão para validação *(o Google não cobra automaticamente ao fim do período de avaliação gratuita — e a VM abaixo fica 100% dentro do **Always Free** mesmo depois)*.

---

## 2. Criar a VM `e2-micro` (100% dentro do Always Free)

No Console do Google Cloud (`https://console.cloud.google.com`), abra o menu lateral → **Compute Engine → Instâncias de VM → Criar instância** e configure **exatamente** estes campos para ficar grátis para sempre:

- **Nome:** `bot-skins`
- **Região:** escolha **uma** destas 3 dos EUA *(obrigatório para o Always Free)*:
  - `us-central1` (Iowa)
  - `us-west1` (Oregon)
  - `us-east1` (Carolina do Sul)
- **Configuração da máquina → Uso geral → Série `E2` → Tipo de máquina:** **`e2-micro`** *(2 vCPUs compartilhadas, 1 GB de memória)*
- **Disco de inicialização (Alterar):**
  - **Sistema operacional:** `Ubuntu`
  - **Versão:** `Ubuntu 22.04 LTS` (ou `24.04 LTS`, x86/64)
  - **Tipo de disco de inicialização:** **Disco permanente padrão** (*Standard persistent disk* — **não** use SSD/Balanceado para não sair do grátis!)
  - **Tamanho:** `30` GB (limite gratuito do Always Free)
- Clique em **Criar** e aguarde ~30 segundos até ficar com o ícone verde.

---

## 3. Abrir o terminal da VM e configurar Swap + Docker

1. Na lista de VMs, clique no botão **SSH** ao lado de `bot-skins` (abre o terminal direto no navegador, sem precisar configurar chave SSH!).
2. Cole e execute os comandos abaixo (cria 2 GB de swap para o Chrome rodar folgado em 1 GB de RAM e instala Docker + Git):

```bash
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab

sudo apt-get update
sudo apt-get install -y git docker.io docker-compose-v2
sudo usermod -aG docker $USER
newgrp docker
```

---

## 4. Baixar o projeto na VM

```bash
git clone https://github.com/IltonNet0/Bot_Skins.git
cd Bot_Skins
mkdir -p chrome_profile avatars logs
touch csgoskins.pkl cookies_skinclub.pkl key-drop.pkl
```

---

## 5. Enviar seu `my_inventory.db` e os `.pkl` do seu PC para a VM

No próprio topo da janela de **SSH do navegador do Google Cloud**, clique no botão **Fazer upload de arquivo** (*Upload file*) e envie estes 4 arquivos da sua pasta `Bot_Skins`:
- `my_inventory.db`
- `csgoskins.pkl`
- `cookies_skinclub.pkl`
- `key-drop.pkl`

Eles caem na pasta inicial `~`. Mova-os para dentro de `~/Bot_Skins`:

```bash
mv ~/my_inventory.db ~/csgoskins.pkl ~/cookies_skinclub.pkl ~/key-drop.pkl ~/Bot_Skins/
```

---

## 6. Subir o Bot 24/7

```bash
cd ~/Bot_Skins
docker compose up -d --build
```

Acompanhe os logs ao vivo para confirmar que iniciou certinho:

```bash
docker compose logs -f
```
*(Aperte `Ctrl + C` para sair dos logs — o bot continua rodando em segundo plano 24/7!)*

---

## Comandos úteis no dia a dia
- **Ver logs:** `docker compose logs -f --tail=100`
- **Reiniciar:** `docker compose restart`
- **Atualizar código do GitHub:**
  ```bash
  cd ~/Bot_Skins && git pull && docker compose up -d --build
  ```
- **Ativar Skin.Club / Key-Drop no futuro:** altere `ENABLE_SKINCLUB: "1"` ou `ENABLE_KEYDROP: "1"` em `docker-compose.yml` e rode `docker compose up -d`.

---

## Observação sobre Cloudflare
Alguns blocos de IP de datacenter podem receber verificação do Cloudflare (`Just a moment...`). Se acontecer, o bot reporta imediatamente no tópico **🚨 Erros Bot** do Telegram.
