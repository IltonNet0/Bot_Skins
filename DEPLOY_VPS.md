# 🚀 Guia de Deploy 24/7 Grátis na Nuvem (AWS Free Tier — EC2, CPF)

Este guia coloca o **Bot_Skins** rodando **24/7 na AWS Free Tier** (aceita Pessoa Física / CPF, **sem pré-pagamento de R$ 170**), respeitando o cooldown de 24h e enviando skins (com foto) e erros no Telegram.

---

## 1. Criar conta gratuita na AWS (Pessoa Física)

1. Acesse [https://aws.amazon.com/pt/free/](https://aws.amazon.com/pt/free/) e clique em **Criar uma conta gratuita**.
2. Em tipo de conta, escolha **Pessoal — para seus próprios projetos** (CPF).
3. Cadastre o cartão (apenas verificação simbólica de ~US$ 1 estornada automaticamente).
4. Na última tela, selecione o plano **Suporte básico — Gratuito** (*Basic support - Free*).

---

## 2. Criar a VM Ubuntu gratuita (EC2)

No Console AWS (`https://console.aws.amazon.com`), escolha a região no topo direito (**`sa-east-1` São Paulo** ou **`us-east-1` Norte da Virgínia**), pesquise por **EC2** e clique em **Executar instância** (*Launch instance*):

- **Nome:** `bot-skins`
- **Imagem de aplicativo e SO (AMI):** **Ubuntu** → **Ubuntu Server 24.04 LTS** (`Qualificado para o nível gratuito`, `64 bits (x86)`)
- **Tipo de instância:** escolha **`t2.micro`** ou **`t3.micro`** (a que estiver marcada como **`Qualificado para o nível gratuito`** na sua região)
- **Par de chaves (login):** clique em **Criar novo par de chaves**, nome `bot-skins-key`, formato **`.pem`**, e salve o arquivo no seu PC.
- **Configurar armazenamento:** mude de `8` GB para **`20` GB** (`gp3`) *(até 30 GB é gratuito no Free Tier)*.
- Clique em **Executar instância** e aguarde ficar **Em execução** (*Running*).

---

## 3. Conectar na VM e instalar Swap + Docker

1. Na lista de instâncias EC2, clique na instância `bot-skins` → clique em **Conectar** → aba **Conexão de instância do EC2** → **Conectar** *(abre o terminal direto no navegador!)*.
2. Cole e execute no terminal da VM (cria 2 GB de swap para o Chrome rodar estável em 1 GB de RAM e instala Docker + Git):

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

Anote o **Endereço IPv4 público** da instância `bot-skins` no painel da AWS.
No PowerShell do seu PC (na pasta `Bot_Skins`), execute substituindo o caminho do `.pem` e o `IP_DA_VM`:

```powershell
scp -i "C:\caminho\para\bot-skins-key.pem" my_inventory.db csgoskins.pkl cookies_skinclub.pkl key-drop.pkl ubuntu@IP_DA_VM:~/Bot_Skins/
```

---

## 6. Subir o Bot 24/7

De volta no terminal da VM:

```bash
cd ~/Bot_Skins
docker compose up -d --build
docker compose logs -f
```
*(Aperte `Ctrl + C` para sair dos logs — o bot continua rodando 24/7 em segundo plano!)*

---

## Comandos úteis no dia a dia
- **Ver logs:** `docker compose logs -f --tail=100`
- **Reiniciar:** `docker compose restart`
- **Atualizar código do GitHub:** `cd ~/Bot_Skins && git pull && docker compose up -d --build`
- **Ativar Skin.Club / Key-Drop no futuro:** altere `ENABLE_SKINCLUB: "1"` ou `ENABLE_KEYDROP: "1"` em `docker-compose.yml` e rode `docker compose up -d`.
