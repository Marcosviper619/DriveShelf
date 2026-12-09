# DriveShelf

Aplicativo Android nativo (Kotlin + Jetpack Compose + Material 3) offline-first de alta performance, estilo **Calibre Sync**, projetado para catalogar, enriquecer, pesquisar instantaneamente e baixar bibliotecas pessoais massivas (**50.000+ livros, quadrinhos e revistas**) armazenadas no **Google Drive**.

---

## Destaques de Arquitetura e Performance

- **Room + SQLite + FTS4 + Paging 3**:
  - Tabela virtual `@Fts4` (`media_items_fts`) sincronizada automaticamente com `media_items` para busca instantânea em milissegundos (com debounce de 300ms, zero `LIKE '%...%'`).
  - Índices dedicados em `category`, `parentFolderId`, `seriesId`, `isDownloaded`, `metadataStatus`, `averageRating` e `modifiedTime`.
  - Inserções e atualizações em lotes `chunked(500)` dentro de `@Transaction`, preservando metadados enriquecidos e estado de downloads locais.
  - Paginação estrita com `PagingConfig(pageSize = 40, prefetchDistance = 20, maxSize = 200, enablePlaceholders = false)`.
- **Injeção de Dependência Manual (`AppContainer`, sem Hilt)**:
  - Sem conflitos de KSP entre Room, WorkManager e Compose.
  - `DriveShelfApplication` implementa `Configuration.Provider` com `DriveShelfWorkerFactory` customizada e `WorkManagerInitializer` desabilitado no `AndroidManifest.xml`.
- **Sincronização Ultra-Rápida com Google Drive API v3**:
  - Roda em `WorkManager` como Foreground Service (`dataSync`) com notificação de progresso em tempo real e botão Cancelar.
  - Agrupa no máximo **15 `parentId` por requisição** na cláusula `q` (`pageSize=1000`, `fields` mínimo), evitando erros HTTP 400/414.
  - Checkpoints persistentes (`sync_checkpoints`) para retomar de onde parou se a internet cair no meio de 50.000 arquivos.
  - **Delta Sync global** via `changes.list` com `startPageToken` salvo globalmente no DataStore; novas pastas raiz passam por varredura inicial seletiva sem reescanear toda a biblioteca.
- **Coil Otimizado Anti-OOM**:
  - Cache em RAM limitado a **18%** e cache em disco LRU de **400 MB**.
  - `Bitmap.Config.RGB_565` e redimensionamento explícito na grade (`260x390`), carregando alta resolução apenas na tela de Detalhes.
  - Interceptor `Authorization: Bearer` restrito aos domínios do Google Drive + renovação automática sob demanda de `thumbnailLink` expirado (HTTP 403/404) via `files.get(fields="thumbnailLink")`.
- **Motor de Metadados Anti-Bloqueio (`MetadataEnricher`)**:
  - Máquina de estados (`PENDING`, `FOUND`, `NOT_FOUND`, `MANUAL`), rate-limit configurável (padrão ~1 req/s) + backoff exponencial em HTTP 429 e cache negativo obrigatório.
  - **Regra de ouro**: nunca dispara enriquecimento em massa após sincronizar — apenas sob demanda ao abrir Detalhes (`PENDING`) ou em lote controlado pelo usuário com pausa/cancelamento.
  - Herança de metadados por Série/Pasta (`SeriesEntity`) para Quadrinhos e Revistas.
  - Extração local de capa pós-download para `.epub` (OPF/ZIP), `.cbz` (primeira imagem ordenada) e `.pdf` (`PdfRenderer` página 1).
- **Downloads via SAF e Backup SQLite `.zip`**:
  - Zero permissões amplas de armazenamento — usa Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`), com espelhamento de subpastas do Drive por padrão e política **Somente Wi-Fi** configurável.
  - Abertura direta no KOReader, Mihon, ReadEra e Moon+ Reader via `Intent.ACTION_VIEW` com MIME type exato.
  - Backup e restauração do banco SQLite em `.zip` por streaming direto após `PRAGMA wal_checkpoint(TRUNCATE)` (zero JSON gigante em RAM).

---

## Configuração do Google Cloud Console (OAuth Android + SHA-1)

O DriveShelf utiliza autenticação simplificada **exclusivamente via `Identity.getAuthorizationClient()`** com os escopos `drive.readonly`, `userinfo.email` e `userinfo.profile`.

> **Importante:** Você precisa configurar apenas **1 Android OAuth Client ID** (pacote + SHA-1). **Não é necessário criar Web Client ID.**

### Passo 1 — Criar Projeto e Ativar a Google Drive API

1. Acesse o [Google Cloud Console](https://console.cloud.google.com/).
2. Clique no seletor de projetos no topo e crie um novo projeto (ex.: `DriveShelf Personal`).
3. No menu lateral, vá em **APIs e serviços → Biblioteca**.
4. Pesquise por **Google Drive API** e clique em **Ativar**.

### Passo 2 — Configurar a Tela de Permissão OAuth (OAuth Consent Screen)

1. No menu lateral, vá em **APIs e serviços → Tela de permissão OAuth** (ou **Google Auth Platform → Público-alvo / Acesso aos dados**).
2. Escolha o tipo **Externo** e clique em **Criar**.
3. Preencha o nome do app (`DriveShelf`), seu e-mail de suporte e e-mail de contato do desenvolvedor.
4. Na etapa **Escopos**, clique em **Adicionar ou remover escopos** e adicione:
   - `https://www.googleapis.com/auth/drive.readonly`
   - `https://www.googleapis.com/auth/userinfo.email`
   - `https://www.googleapis.com/auth/userinfo.profile`
5. Na etapa **Usuários de teste (Test Users)**, clique em **+ ADD USERS** e adicione o seu próprio e-mail do Google (enquanto o app estiver em modo Teste, apenas os e-mails listados aqui poderão fazer login — gratuito e sem necessidade de verificação pública do Google!).
6. Salve e conclua.

### Passo 3 — Gerar uma `debug.keystore` Fixa e Extrair o SHA-1

Para garantir que o login OAuth funcione sempre no seu celular (tanto compilando localmente quanto via GitHub Actions), use uma `debug.keystore` fixa na raiz do projeto:

1. Se você ainda não possui uma `debug.keystore` fixa, gere uma com os dados compatíveis com `app/build.gradle.kts`:
   ```bash
   keytool -genkeypair -v \
     -keystore debug.keystore \
     -storepass android \
     -alias androiddebugkey \
     -keypass android \
     -keyalg RSA \
     -keysize 2048 \
     -validity 10000 \
     -dname "CN=Android Debug,O=Android,C=US"
   ```
2. Extraia a impressão digital **SHA-1**:
   ```bash
   keytool -list -v -keystore debug.keystore -alias androiddebugkey -storepass android -keypass android
   ```
3. Copie o valor da linha **`SHA1:`** (formato `AA:BB:CC:...`).

### Passo 4 — Criar o Android OAuth Client ID

1. No Google Cloud Console, acesse **APIs e serviços → Credenciais**.
2. Clique em **+ Criar credenciais → ID do cliente OAuth**.
3. Em **Tipo de aplicativo**, selecione **Android**.
4. Preencha exatamente:
   - **Nome**: `DriveShelf Android`
   - **Nome do pacote (Package name)**: `com.aistudio.driveshelf.vkrxpm`
   - **Impressão digital do certificado SHA-1**: cole o **SHA-1** obtido no Passo 3.
5. Clique em **Criar**.
6. Aguarde cerca de **5 minutos** para propagação nos servidores do Google e conecte sua conta na aba **Configurações** do app.

> *Dica:* Se futuramente compilar builds de **Release** com outra keystore, crie um segundo Android Client ID no mesmo projeto do Google Cloud com o mesmo Package Name e o SHA-1 da keystore de release.

---

## Keystore Consistente no GitHub Actions (`DEBUG_KEYSTORE_BASE64`)

O workflow `.github/workflows/build.yml` compila `./gradlew assembleDebug` no **JDK 17** e publica o `.apk` como artifact.

Para que o SHA-1 do APK gerado no GitHub Actions seja **idêntico** ao cadastrado no Google Cloud Console (fazendo o OAuth funcionar direto no APK baixado do CI):

1. Converta sua `debug.keystore` fixa para Base64 em uma única linha:
   - **Linux:**
     ```bash
     base64 -w 0 debug.keystore
     ```
   - **macOS:**
     ```bash
     base64 -i debug.keystore | tr -d '\n'
     ```
   - **Windows (PowerShell):**
     ```powershell
     [Convert]::ToBase64String([IO.File]::ReadAllBytes("debug.keystore")) | Set-Clipboard
     ```
2. No seu repositório GitHub, vá em **Settings → Secrets and variables → Actions → New repository secret**.
3. Crie o secret:
   - **Name**: `DEBUG_KEYSTORE_BASE64`
   - **Value**: cole a string Base64 gerada.
4. *(Opcional)* Se o secret não estiver configurado, o workflow gera automaticamente uma `debug.keystore` padrão como fallback para que o build continue compilando normalmente.

---

## Atualização Automática In-App (GitHub Releases)

A cada push na branch `main` (ou execução manual em *Actions*), o workflow `.github/workflows/build.yml` executa todo o ciclo automaticamente:

1. Gera `versionCode = GITHUB_RUN_NUMBER` e `versionName = 1.0.<run_number>`.
2. Extrai automaticamente as novidades do `CHANGELOG.md` (ou dos commits desde a última tag) e grava em `app/src/main/assets/whats_new.json` (embutido no APK) e `version.json`.
3. Compila `DriveShelf.apk` com a `debug.keystore` consistente (`DEBUG_KEYSTORE_BASE64`) e imprime o SHA-1 no log.
4. Publica uma GitHub Release (`v1.0.<run_number>`) anexando os dois arquivos fixos: **`DriveShelf.apk`** e **`version.json`**.

No aparelho, o DriveShelf verifica `https://github.com/Marcosviper619/DriveShelf/releases/latest/download/version.json` a cada 6 horas (ou sob demanda em **Configurações → Atualizações e Sobre**), exibe o modal de novidades antes do download/instalação e, após atualizar, abre automaticamente a tela **"DriveShelf atualizado!"** lendo `assets/whats_new.json` offline.

---

## API Keys Opcionais de Metadados (Configurações do App)

- **Google Books API**: funciona sem chave para uso leve; para maior estabilidade de cota, gere uma chave gratuita em *Google Cloud Console → Books API → Credenciais → Chave de API* e cole em **Configurações → Motor de Metadados**.
- **Comic Vine API (Quadrinhos)**: crie uma conta gratuita em [comicvine.gamespot.com/api](https://comicvine.gamespot.com/api/) e insira sua API Key nas Configurações para enriquecer sinopses e editoras no nível de Série/Pasta.
