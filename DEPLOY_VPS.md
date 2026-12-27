# 🚀 Guia de Deploy 24/7 na Nuvem (Oracle Cloud Always Free / VPS Linux)

Este guia coloca o **Bot_Skins** rodando 24/7 em uma VM Linux na nuvem (sem precisar deixar o seu PC ligado), respeitando automaticamente o cooldown de 24h por site e enviando as skins (com foto) e erros no Telegram.

---

## 1. Criar a VM Gratuita na Oracle Cloud (Always Free)

1. Acesse [https://www.oracle.com/cloud/free/](https://www.oracle.com/cloud/free/) e crie sua conta gratuita *(exige cartão apenas para validação anti-fraude — não cobra nada no plano Always Free)*.
2. No painel, vá em **Compute → Instances → Create Instance**:
   - **Name:** `bot-skins`
   - **Image:** `Ubuntu 22.04` ou `Ubuntu 24.04`
   - **Shape:**
     - **Recomendado:** `Ampere VM.Standard.A1.Flex` (**Always Free** — escolha `1 OCPU` e `6 GB RAM`; o `Dockerfile` instala Chromium ARM64 automaticamente), **ou**
     - `AMD VM.Standard.E2.1.Micro` (**Always Free** — `1 OCPU`, `1 GB RAM`; neste caso, ative 2 GB de swap abaixo).
   - **Add SSH keys:** clique em **Save private key** (guarde o arquivo `.key` no seu PC).
3. Clique em **Create** e anote o **Public IP address** da VM.

---

## 2. Conectar na VM e instalar Docker

No PowerShell do seu PC (substitua `caminho\chave.key` e `IP_DA_VM`):

```powershell
ssh -i "caminho\chave.key" ubuntu@IP_DA_VM
```

Dentro da VM Ubuntu, instale o Docker e o Git:

```bash
sudo apt-get update
sudo apt-get install -y git docker.io docker-compose-v2
sudo usermod -aG docker $USER
newgrp docker
```

*(Apenas se tiver escolhido a VM AMD de 1 GB de RAM, crie 2 GB de swap:)*
```bash
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

---

## 3. Clonar o projeto na VM

```bash
git clone https://github.com/IltonNet0/Bot_Skins.git
cd Bot_Skins
mkdir -p chrome_profile avatars logs
touch csgoskins.pkl cookies_skinclub.pkl key-drop.pkl
```

---

## 4. Enviar seu banco de dados e cookies do seu PC para a VM

Em um **novo PowerShell no seu PC** (na pasta `Bot_Skins`), copie seus arquivos locais (que nunca vão para o GitHub) direto para a VM:

```powershell
scp -i "caminho\chave.key" my_inventory.db csgoskins.pkl cookies_skinclub.pkl key-drop.pkl ubuntu@IP_DA_VM:~/Bot_Skins/
```

*(Opcional: para levar também sua sessão da Steam e alterar o nick `SKINS` automaticamente na `cs2-case`, você pode copiar a pasta `chrome_profile` ou configurar o login da Steam uma vez na VM.)*

---

## 5. Subir o Bot 24/7 com Docker Compose

De volta no terminal SSH da VM:

```bash
cd ~/Bot_Skins
docker compose up -d --build
```

### Comandos úteis no dia a dia:
- **Ver logs em tempo real:** `docker compose logs -f`
- **Reiniciar o bot:** `docker compose restart`
- **Atualizar código do GitHub:**
  ```bash
  git pull && docker compose up -d --build
  ```
- **Ativar Skin.Club / Key-Drop depois:** edite `ENABLE_SKINCLUB: "1"` ou `ENABLE_KEYDROP: "1"` no `docker-compose.yml` e rode `docker compose up -d`.

---

## Observação sobre Cloudflare
Alguns blocos de IP de datacenter podem receber desafio do Cloudflare (`Just a moment...`). Caso isso aconteça na VM, o bot avisa automaticamente no tópico **🚨 Erros Bot** do Telegram.
