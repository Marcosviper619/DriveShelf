# DriveShelf — Contexto Vivo do Projeto (`AI_CONTEXT.md`)

> **REGRA DE MANUTENÇÃO CONTÍNUA (IA / DEV):** A cada nova feature, correção ou refatoração feita no código: (1) atualize as seções **Funcionalidades Implementadas**, **Mapa dos Arquivos Principais** e **Últimas Alterações** neste arquivo (`AI_CONTEXT.md`), e (2) adicione os tópicos amigáveis ao usuário final no topo do **`CHANGELOG_PT.md` sempre em Português (PT-BR)** (sem jargões técnicos em inglês).

---

## 1. Identidade e Build
- **App:** DriveShelf (catálogo offline-first e gerenciador de biblioteca pessoal no Google Drive para 50.000+ livros, quadrinhos e revistas).
- **Package / ID:** `applicationId = "com.aistudio.driveshelf.vkrxpm"` | `namespace = "com.example"`.
- **SDKs & Java:** `minSdk = 26` (Android 8.0+), `targetSdk = 35`, `compileSdk = 36`, Java 11, Gradle Kotlin DSL.
- **Repositório GitHub:** `Marcosviper619/DriveShelf` (público).
- **Versionamento CI:** `versionCode = GITHUB_RUN_NUMBER` (fallback `1`) e `versionName = "1.0.<run_number>"` (`1.0.0-local` local).
- **Assinatura:** `debugConfig` usa `debug.keystore` fixa no GitHub Actions via secret `DEBUG_KEYSTORE_BASE64` (preservando SHA-1 constante para OAuth).
- **Auto-Update & Changelog PT-BR:** In-app via GitHub Releases (`version.json` + `DriveShelf.apk`), com modal "Atualização disponível" ("O que vai mudar") e tela "Novidades desta versão" ("O que mudou") 100% em PT-BR alimentados automaticamente a partir do `CHANGELOG_PT.md` (com fallback em português no CI).

---

## 2. Arquitetura e Bibliotecas
- **Arquitetura:** MVVM + Repository + Kotlin Coroutines/Flow + **DI manual via `AppContainer`** (**sem Hilt/Dagger** para manter KSP rápido e sem conflitos).
- **UI:** Jetpack Compose + Material 3 (Temas Escuro Carvão e AMOLED Preto Puro com acento âmbar editorial), Navigation Compose, Edge-to-Edge.
- **Persistência:** Room v6 (`driveshelf_catalog.db`, migrações não destrutivas `1->2->3->4->5->6` adicionando `pageCount`, `pageCountChecked`, `isFavorite` e índices em `publisher` e `isFavorite`) + tabela virtual `@Fts4` (`media_items_fts`) + índices em `category`, `parentFolderId`, `seriesId`, `seriesGroupName`, `normalizedGenre`, `publisher`, `isFavorite`, `isDownloaded`, `metadataStatus`, `averageRating`, `modifiedTime`.
- **Paginação & Preferências:** Paging 3 (`pageSize=40`, `maxSize=200`) + DataStore Preferences (`driveshelf_prefs`).
- **Background:** WorkManager com `DriveShelfWorkerFactory` customizada (`WorkManagerInitializer` desabilitado no `AndroidManifest.xml`).
- **Rede & Mídia:** Retrofit + OkHttp + Moshi (KSP), Coil (cache em disco de 400 MB, `RGB_565` na grade e `ARGB_8888` nos detalhes), Google Play Services Auth (`Identity.getAuthorizationClient()`), Secrets Gradle Plugin (`.env` / `.env.example` com sentinela `UNSET`).

---

## 3. Integrações e Regras do Google Drive
- **OAuth 2.0 simplificado:** Apenas `Identity.getAuthorizationClient()` com escopos `drive.readonly`, `userinfo.email` e `userinfo.profile` (exige apenas 1 Android Client ID com package + SHA-1; sem Web Client ID).
- **Sync de alta escala (`DriveSyncEngine`):** Máximo de **15 `parentId` por requisição** (`pageSize=1000`), checkpoints persistidos no Room (`SyncCheckpointEntity`), transações `chunked(500)` e `startPageToken` global no DataStore para Delta Sync (`changes.list`).
- **Miniaturas customizadas (`_DriveShelf_Capas`) & Catálogo Compartilhado:** Durante a sincronização, busca qualquer pasta acessível com `name = '_DriveShelf_Capas'` (sem exigir `'root' in parents` e com `supportsAllDrives=true`), vinculando `<driveFileId>.jpg` ao `thumbnailLink` e importando automaticamente `driveshelf_metadata.json.gz` (ou `.json`) se mais recente que o último import salvo no DataStore (sem sobrescrever downloads locais ou edições manuais).
- **Seletor de Pastas do Drive:** Alternância entre **Meu Drive** e **Compartilhados comigo** (`sharedWithMe = true and mimeType = 'application/vnd.google-apps.folder' and trashed = false`) com navegação completa em subpastas compartilhadas.
- **Pastas ignoradas na indexação:** `00_Lixo_Quadrinhos`, `Todos Livros`, `Wallpapers Kindle`, `teste calibre`, `_DriveShelf_Capas` (comparação case-insensitive).
- **Classificação & Nomeação inteligente:** Todo item e subpasta sincronizado (Sync completo e Delta Sync) herda estritamente a categoria da **Pasta Raiz** (`RootFolderEntity`), sem sobrescrita por nome de arquivo/subpasta. Na classificação automática por nome/caminho (`classifyCategoryByNameOrPath`), termos de quadrinhos (`quadrinho`, `hq`, `comic`, `gibi`, `mangá`) têm prioridade sobre `revista` (tratando `"Quadrinhos e Revistas"` sempre como `QUADRINHOS`). No `Delta Sync`, itens/pastas/séries sob pastas raiz `QUADRINHOS` marcados erroneamente como `REVISTAS` são corrigidos retroativamente para `QUADRINHOS` preservando metadados, capas e `isFavorite`. No `FilenameParser`, subpastas genéricas (ex.: `01`, `Vol 1`, `Extras`, `Scans`) herdam o nome da pasta-avó para formar o `seriesGroupName`.

---

## 4. Motor de Metadados e Capas
- **Chaves de API:** `GOOGLE_BOOKS_API_KEY` e `COMIC_VINE_API_KEY` injetadas no build via GitHub Secrets (`BuildConfig`, fallback `UNSET`, nunca commitar valores) com sobrescrita opcional nas Configurações.
- **Estratégia Google Books + Open Library:** Cliente HTTP rápido (`4s`/`5s`), `maxResults=3`, máscara explícita de `fields` incluindo `pageCount`, prioridade `langRestrict=pt` com fusão inteligente dos Top 3 resultados (pegando o primeiro `pageCount > 0` válido); Open Library só é consultada se faltar capa ou sinopse. Fallback local automático conta páginas reais via `PdfRenderer` (`.pdf`) e `ZipInputStream` (`.cbz`) quando o arquivo está baixado offline.
- **Comic Vine & Cache de Série:** `User-Agent` obrigatório, `field_list` enxuto e cache em Room (`SeriesEntity` + siblings por `seriesGroupName`) — abrir edições seguintes da mesma série consome 0 chamadas HTTP.
- **Capas em Alta Resolução & Prioridade por Categoria (`CoverUrlOptimizer`):** Drive `=s600` (grade) / `=s800` (detalhes); Google Books `zoom=2` (grade) / `zoom=0` (detalhes, com fallback automático para `zoom=1`); Comic Vine `medium_url` / `super_url`. Prioridade centralizada via `resolveCoverCandidates` (com fallback automático no Coil em erro): **Livros (`LIVROS`)** priorizam `remoteCoverUrl` (API HD) -> `thumbnailLink` (`_DriveShelf_Capas`/Drive) -> `localCoverPath`; **Quadrinhos e Revistas (`QUADRINHOS`/`REVISTAS`)** priorizam `thumbnailLink` (`_DriveShelf_Capas`/Drive PDF) -> `localCoverPath` -> `remoteCoverUrl` (apenas fallback). Fallback parcial via streaming de 1ª/2ª página para `.cbz` sem capa.
- **Classificação de Gêneros & Normalização de Editoras (`GenreClassifier` + `PublisherNormalizer`):** Heurística por título/nome do arquivo removida (zero falsos positivos). **Livros** recebem gênero somente das categorias oficiais da Google Books API; **Quadrinhos** inferem gênero/editora offline apenas pelos nomes das pastas ancestrais e têm gênero + editora sobrescritos pelos dados oficiais normalizados da Comic Vine (Marvel, DC Comics, Bonelli, Image, Dark Horse, Vertigo, Disney, Turma da Mônica, etc.).
- **Enriquecimento em Lote & Viewport Prefetching:**
  - `BookBatchEnrichmentWorker`: fila inteligente em 2 fases — **Fase 1** processa exclusivamente `LIVROS` com `metadataStatus == PENDING` (1,2s/req, cota diária 800/dia ajustável 200–900, `PeriodicWorkRequest` diário opcional, Wi-Fi e reagendamento em HTTP 429/403); **Fase 2** (automática ao zerar `PENDING`) completa `pageCount` (e campos ainda vazios, sem sobrescrever sinopse/capa) nos livros já enriquecidos (`FOUND`) sem páginas e marca `pageCountChecked = true` para nunca repetir consultas.
  - `ComicSeriesBatchEnrichmentWorker`: agrupa `QUADRINHOS` pendentes por série única (1 consulta Comic Vine/série, intervalo 1,5s, máximo 180 séries/hora), propaga gênero/editora/sinopse a todas as edições e reagenda para a próxima hora em HTTP 420/429.
  - Cancelamento real em Configurações: observa `RUNNING`, `ENQUEUED` e `BLOCKED` de ambos os workers, exibe status claro (`"Em andamento"` / `"Agendado (aguardando cota)"` / `"Pausado pelo usuário"`) e mantém o botão **"Cancelar / Pausar"** sempre ativo cancelando unique works e tags (execuções ativas e reagendamentos futuros).
  - Viewport prefetching controlado (debounce 400 ms) para itens visíveis `PENDING` sem capa.

---

## 5. Funcionalidades Implementadas
- **Biblioteca:** Busca instantânea FTS4, alternância entre Grade 3x / Grade 2x / Lista, filtros por categoria, **Editora** (barra de chips exclusiva em Quadrinhos ordenada por quantidade), gênero normalizado por categoria, formato, status, avaliação mínima e ordenação, selo de estrela nos favoritos e viewport prefetching.
- **Pastas do Drive & Séries Agrupadas:** Navegador hierárquico completo 100% local via Room (`WITH RECURSIVE`) exibindo pastas raiz e subpastas com contagem recursiva total de itens e miniatura de capa representativa, breadcrumbs clicáveis (`Início > ...`), busca rápida na pasta atual, alternância Grade/Lista para os arquivos diretos (com capa, título limpo e selo offline) e navegação de volta nível a nível via `BackHandler`, mantendo alternância com "Séries Agrupadas".
- **Favoritos:** Aba dedicada com ícone de estrela (barra inferior/lateral), filtros rápidos (`Todos`, `Livros`, `Quadrinhos`, `Revistas`), modos Grade 3x / Grade 2x / Lista e persistência local imutável no aparelho (nunca sobrescrita pelo Delta Sync ou importação de `driveshelf_metadata.json.gz`).
- **Detalhes do Item:** Capa em alta resolução (`ARGB_8888`), botão de estrela para favoritar/desfavoritar com feedback via Snackbar, **Editora** em destaque no cabeçalho, contagem de páginas (`"X páginas"` ou `"Páginas não informadas"`, com fallback local para PDF/CBZ baixados), avaliação com estrelas + nota PT-BR + número de avaliadores (e explicação explícita quando sem avaliações), sinopse em PT-BR, metadados completos, busca/edição manual (incluindo páginas), retry para `NOT_FOUND`, download offline e abertura em leitores externos.
- **Downloads (SAF):** Download via WorkManager com barra de progresso, escolha de pasta via Storage Access Framework (espelhando subpastas ou pasta única), extração local de capa e contagem de páginas (PDF/CBZ) e política Somente Wi-Fi configurável.
- **Configurações:** Login Google Drive, seleção de pastas raiz (Meu Drive / Compartilhados comigo), chaves de API, rate-limit, card **Enriquecimento Automático em Lote** (switch diário, livros agora, séries de HQs, progresso ao vivo, pausar/cancelar), **Exportar/Compartilhar/Importar `driveshelf_metadata.json.gz`** (incluindo `pageCount`), backup SQLite `.zip`, limpeza de cache e auto-update.
- **Auto-Update GitHub (100% PT-BR):** Detecção silenciosa a cada 6h, modal "Atualização disponível" ("O que vai mudar"), download via `FileProvider` e diálogo "Novidades desta versão" ("O que mudou") gerados a partir do `CHANGELOG_PT.md`.

---

## 6. Mapa dos Arquivos Principais
- `app/src/main/java/com/example/di/AppContainer.kt` — Container manual de DI, clientes OkHttp/Retrofit, Room, Coil e `DriveShelfWorkerFactory`.
- `app/src/main/java/com/example/data/sync/DriveSyncEngine.kt` — Varredura em lote (15 pais/req), Delta Sync, `_DriveShelf_Capas`, pastas ignoradas, herança estrita de categoria da Pasta Raiz e correção retroativa de HQs.
- `app/src/main/java/com/example/workers/DriveSyncWorker.kt` — Worker foreground de sincronização com notificações de progresso.
- `app/src/main/java/com/example/data/metadata/MetadataEnricher.kt` — Motor Google Books/Open Library/Comic Vine, fusão Top 3, cache de série e detecção de HTTP 429.
- `app/src/main/java/com/example/workers/BookBatchEnrichmentWorker.kt` — Lote diário de livros em 2 fases (Fase 1 `PENDING` + Fase 2 backfill de `pageCount` com `pageCountChecked`, 1,2s, 800/dia, Wi-Fi, reagendamento em HTTP 429/403).
- `app/src/main/java/com/example/workers/ComicSeriesBatchEnrichmentWorker.kt` — Lote por série única de HQs (1,5s, 180/hora, propagação em bloco, reagendamento em HTTP 420/429).
- `app/src/main/java/com/example/workers/MetadataBatchWorker.kt` — Worker de lote por pasta/série sob demanda com pausa/retomada e cancelamento.
- `app/src/main/java/com/example/data/storage/MetadataCatalogManager.kt` — Exportação/importação em streaming zero-OOM de `driveshelf_metadata.json.gz` (SAF, Share Sheet e Drive Sync).
- `app/src/main/java/com/example/domain/util/CoverUrlOptimizer.kt` — Upgrade de URLs de capa para alta resolução (Drive, Google Books, Comic Vine) e prioridade por categoria (`resolveCoverCandidates`).
- `app/src/main/java/com/example/domain/util/GenreClassifier.kt` & `PublisherNormalizer.kt` — Classificação de gêneros sem heurística de título (API oficial + pastas ancestrais) e normalização de editoras de HQs.
- `app/src/main/java/com/example/domain/util/FilenameParser.kt` — Parser de título/autor/edição/ano, subpastas genéricas e sanitização de query FTS4.
- `app/src/main/java/com/example/data/local/DriveShelfDatabase.kt` & `dao/DriveShelfDaos.kt` — Schema Room v6 (`pageCount`, `pageCountChecked`, `isFavorite`, índice em `publisher`), FTS4, migrações (`1->2->3->4->5->6`) e queries paginadas/recursivas.
- `app/src/main/java/com/example/data/local/SettingsRepository.kt` — Preferências DataStore (tema, SAF, chaves, rate-limit, cota diária 800/dia, auto-sync catálogo, token de sync).
- `app/src/main/java/com/example/ui/components/DriveFolderPickerDialog.kt` — Seletor interativo de pastas raiz do Drive com abas Meu Drive / Compartilhados comigo.
- `app/src/main/java/com/example/ui/components/FolderComponents.kt` — Breadcrumbs clicáveis, barra de busca rápida + alternador Grade/Lista e cards de pasta com capa representativa e contagem recursiva.
- `app/src/main/java/com/example/ui/screens/{Library,Folders,Favorites,Details,Downloads,Settings}Screen.kt` — Telas Compose Material 3 da aplicação.
- `CHANGELOG_PT.md` — Registro oficial em Português (PT-BR) das novidades para o usuário final (lido automaticamente no CI).
- `.github/workflows/build.yml` — Pipeline CI de build, geração de `version.json`/`whats_new.json` (via `CHANGELOG_PT.md` + fallback PT-BR)/`PROJECT_SNAPSHOT.txt` e publicação no GitHub Releases.

---

## 7. Restrições Críticas (Não Quebrar)
- **NÃO alterar `signingConfigs` (`release` e `debugConfig`) nem `signingConfig` em `buildTypes`** no `app/build.gradle.kts`, nem modificar `debug.keystore` no workspace.
- **NÃO alterar `applicationId` (`com.aistudio.driveshelf.vkrxpm`) nem `namespace` (`com.example`)** — quebra o OAuth configurado no Google Cloud e atualizações in-app.
- **NUNCA commitar chaves de API reais** no repositório público; manter sentinela `UNSET` em `.env.example` e injeção via GitHub Secrets.
- **NÃO introduzir Hilt/Dagger**; manter `AppContainer` e manter `WorkManagerInitializer` desabilitado no `AndroidManifest.xml`.
- **Manter `minSdk = 26`** e usar migrações não destrutivas no Room ao evoluir o schema.
- **Manter `CHANGELOG_PT.md` sempre em Português (PT-BR):** Toda nova alteração deve atualizar o topo do `CHANGELOG_PT.md` com itens claros em português para o usuário final (sem jargões técnicos em inglês).

---

## 8. Últimas Alterações
- **Prioridade da Pasta Raiz & Correção Retroativa de Quadrinhos:** Removida a sobrescrita de categoria por nome de subpasta/arquivo no `DriveSyncEngine` (Sync completo e Delta Sync herdam sempre `RootFolderEntity.category`); criada `classifyCategoryByNameOrPath` priorizando `"quadrinho"`/`"hq"`/`"comic"` antes de `"revista"` (tratando `"Quadrinhos e Revistas"` como `QUADRINHOS`, também aplicada na sugestão do `DriveFolderPickerDialog`); adicionada correção retroativa automática no início do `Delta Sync` (`reconcileMisclassifiedComicsUnderComicRoots` + pastas/séries) convertendo `REVISTAS` sob pastas raiz `QUADRINHOS` para `QUADRINHOS` sem alterar metadados, capas ou `isFavorite`.
- **Aba Favoritos & Proteção Local (`isFavorite`):** Room v6 (`MIGRATION_5_6` não destrutiva) adicionando `isFavorite` (indexado) preservado por aparelho em todos os syncs/importações `.json.gz`; botão de estrela no cabeçalho de `DetailsScreen` com Snackbar, selo de estrela nos cards (`MediaGridCard`/`MediaCompactListRow`) e nova aba `FavoritesScreen` com filtros por categoria e alternância Grade 3x / Grade 2x / Lista.
- **Fim da Classificação por Título & Filtro de Editoras em Quadrinhos:** Removida toda inferência de gênero pelo nome do arquivo em `GenreClassifier` (livros só via categorias oficiais da API; HQs via pastas ancestrais no offline e editora oficial Comic Vine sobrescrevendo gênero anterior); criado `PublisherNormalizer`, indexada coluna `publisher`, adicionada barra de chips de **Editora** na aba Quadrinhos (ordenada por quantidade) e exibição da `Editora` no cabeçalho dos Detalhes.
- **Prioridade de Capas por Categoria (Biblioteca, Pastas e Detalhes):** Centralizada em `CoverUrlOptimizer.resolveCoverCandidates` (com fallback automático no Coil em `MediaCoverImage`, `FolderSummaryCard` e `GroupedSeriesCard`, e ordenação representativa nas queries de pastas em `FolderDao`): `LIVROS` priorizam sempre `remoteCoverUrl` (Google Books HD) com `_DriveShelf_Capas`/local apenas como fallback; `QUADRINHOS` e `REVISTAS` mantêm `_DriveShelf_Capas` / thumbnail nativo do Drive como prioridade máxima e usam `remoteCoverUrl` apenas como fallback.
- **Cancelamento Real de Filas Agendadas & Fase 2 Automática de Páginas (`pageCountChecked`):** Room v5 (`MIGRATION_4_5` não destrutiva) adicionando `pageCountChecked`; `BookBatchEnrichmentWorker` atualizado para 2 fases (Fase 1 `PENDING` prioritária + Fase 2 automática completando `pageCount` e campos vazios em livros `FOUND` sem sobrescrever sinopse/capa e sem repetir consultas); `SettingsViewModel`/`SettingsScreen` agora observam `RUNNING`, `ENQUEUED` e `BLOCKED` de livros e HQs, exibindo status claro (`"Em andamento"` / `"Agendado (aguardando cota)"` / `"Completando páginas: X / Y livros"`) e mantendo o botão **"Cancelar / Pausar"** sempre habilitado com cancelamento imediato via `cancelUniqueWork` + `cancelAllWorkByTag`.
- **Contagem de Páginas (`pageCount`), Avaliações Detalhadas & Changelog 100% PT-BR:** Room v4 (`MIGRATION_3_4` não destrutiva) + `pageCount` na Google Books API (fusão Top 3), no catálogo `.json.gz` e com fallback local via `PdfRenderer`/`.cbz`; tela de Detalhes com páginas, estrelas + avaliadores em PT-BR e motivo claro quando ausente; criação do `CHANGELOG_PT.md` integrado ao `.github/workflows/build.yml` (com fallback traduzido em PT-BR) e revisão 100% PT-BR dos diálogos de atualização.
- **Navegador Hierárquico Real na Aba Pastas (100% Local via Room):** Aprimorada a aba Pastas com seletor **Pastas do Drive** / **Séries Agrupadas**, queries Room `WITH RECURSIVE` (`FolderSummary`) com contagem recursiva total e capa representativa para pastas raiz e subpastas, barra de breadcrumbs clicável (`Início > ...`), busca rápida dentro da pasta atual, alternador Grade/Lista reutilizando os cards da Biblioteca e retorno nível a nível no `BackHandler`.
- **Lote Livros + Séries de HQs & Catálogo Compartilhado `.json.gz`:** Criados `BookBatchEnrichmentWorker` (1,2s, 800/dia, `PeriodicWorkRequest`, reagendamento em 429/403), `ComicSeriesBatchEnrichmentWorker` (1x/série, 1,5s, 180/h, reagendamento em 420/429), `MetadataCatalogManager` (`driveshelf_metadata.json.gz` via SAF/Share Sheet e auto-merge no `DriveSyncEngine` a partir de `_DriveShelf_Capas`) e card **Enriquecimento Automático em Lote** com progresso ao vivo.
- **Pastas Compartilhadas & Capas para Contas Convidadas:** Adicionado filtro **Compartilhados comigo** (`sharedWithMe = true`) no seletor de pastas do Drive e busca global de `_DriveShelf_Capas` sem `'root' in parents` + `supportsAllDrives=true`.
- **Documentação Viva `AI_CONTEXT.md` + Snapshot no CI:** Criado `AI_CONTEXT.md` na raiz e geração automática de `PROJECT_SNAPSHOT.txt` no `.github/workflows/build.yml`.
- **Capas HD & Performance de Metadados:** Criado `CoverUrlOptimizer`, clientes HTTP rápidos (`4s`/`5s`), chaves embutidas via GitHub Secrets (`UNSET`), cache de séries Comic Vine no Room e timestamp `NOT_FOUND` (Room v3).
- **Auto-Update In-App via GitHub Releases:** Implementados versionamento automático no CI (`1.0.<run_number>`), `AppUpdater`, modal pré-update, instalação via `FileProvider` e tela "O que mudou".
