# Changelog — Maou

## 1.0.32 — desempenho, acessibilidade e estabilidade da interface

- **Home e listas mais fluídas**: cache inicial e operações de arquivo saem da Main, listas usam chaves estáveis e `contentType`, e cálculos repetidos são memorizados.
- **Cancelamento correto**: buscas, resolução de títulos e leitura de metadados preservam `CancellationException` em vez de continuar trabalho descartado.
- **Acessibilidade**: controles clicáveis recebem semântica, rótulos de ação, regiões de status e alvos de toque maiores.
- **Progresso confiável**: índice de progresso prefere a variante exata, usa `default` como fallback e mantém referências de episódios estáveis.

## 1.0.31 — correção da abertura do instalador e status em tempo real

- **`UpdateInstallReceiver.kt`**: corrigida a leitura do `Intent` de confirmação em `STATUS_PENDING_USER_ACTION`, trocando a chave incorreta `android.content.pm.extra.INTENT` por `Intent.EXTRA_INTENT` (`android.intent.extra.INTENT`), para abrir a tela de confirmação do instalador do sistema; incluída leitura segura de `PackageInstaller.EXTRA_STATUS_MESSAGE` sem expor o conteúdo em log.
- **`UpdateChecker.kt` e `MainActivity.kt`**: novo `InstallStatus(message, isError)` persistido e emitido por `SharedFlow`, exibindo erros e cancelamentos imediatamente na UI sem aguardar o próximo `ON_RESUME`.

## 1.0.30 — Home com lançamentos reais e atualização

- **Feed real de lançamentos na AnimeFire**: `AnimeFireSource.kt` ganhou `releaseFeed()` usando `/animes/lancamentos` via `UrlPolicy`; `recentEpisodes` é ordenado por `last_episode_at desc` e `recentAdded` por `published_at desc`, em vez de reaproveitar a busca vazia de populares.
- **Atualização da Home**: `HomeScreen.kt` usa o feed real com fallback, executa `refresh(force = true)` ao abrir, adiciona `PullToRefreshBox` para puxar e atualizar e usa `key(home.savedAtEpochMs)` para resetar as trilhas ao renovar o snapshot.
- **Cache mais responsivo**: `CacheStore.kt` reduz o `HOME_TTL_MS` de `3h` para `15m`, mantendo o bloqueio do gênero Hentai.

## 1.0.29 — bloqueio do gênero Hentai no catálogo

- **Gênero Hentai bloqueado sem filtro global**: o gênero é removido da lista do AniList e bloqueado em `searchByGenre` (`AniList.kt`), descartado na Home (`HomeScreen.kt`) e saneado nos snapshots de cache (`CacheStore.kt`), sem aplicar filtro global `isAdult: false` que pudesse esconder títulos borderline em outras abas.

## 1.0.28 — correção do botão "Próximo ep." ao retomar

- **Continuar na Biblioteca com fila de episódios**: ao abrir um episódio pela aba **Continuar**, `ResumeQueue.kt` carrega a fila da fonte com cache e fallback, garantindo o episódio atual na fila. O botão **Próximo ep.** volta a aparecer e a avançar ao retomar, preservando `positionMs`, `versionKey`, `sourceId` e as validações do `UrlPolicy`; o último episódio segue sem ação de próximo.

## 1.0.27 — atualização in-app corrigida e navegação reorganizada

- **Fluxo de atualização in-app corrigido**: `UpdateInstallReceiver` registrado no manifest trata `STATUS_PENDING_USER_ACTION` e abre a confirmação do instalador via `PackageInstaller`; antes, o `PendingIntent` não tinha receiver e a instalação nunca chegava à tela do Android.
- **Permissão e erros visíveis**: checagem de `canRequestPackageInstalls()` com redirecionamento para `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` e retomada automática ao voltar; `InstallResult` diferencia sucesso, permissão pendente e erro, com mensagens exibidas na UI e `consumeInstallStatus()` no `ON_RESUME`.
- **Download com progresso real**: `DownloadProgress` reporta bytes baixados, total e velocidade; o APK continua validado por allowlist GitHub, SHA-256, limite de tamanho e assinatura antes de instalar.
- **Novo `UpdateDialog` Material 3**: badge da versão, versão atual, tamanho do APK, novidades da release, barra de progresso determinística com porcentagem/velocidade e botões contextuais `Baixar atualização`, `Instalar atualização` ou `Permitir instalação`, além de `Agora não`.
- **Navegação reorganizada**: aba `Biblioteca` (`Tab.BIBLIOTECA`) agrupa `Continuar` e `Completos` em seletor segmentado; `BackupsScreen` sai do menu solto e passa a ser acessada pelo card `Backups neste aparelho` dentro de `Configurações`, com retorno via `BackHandler`; botão `⚙ Configurações` fica direto na barra superior.

## 1.0.26 — melhorias nas fontes AnimeFire e AnimesDigital

- **AnimesDigital — paginação robusta**: fallback `?paged=N` (aceito só quando traz episódio novo) e slug antigo `/anime/a/<titulo-slug>` reconstruído a partir do `<h1>` sem acento; todas as URLs testadas passam por `UrlPolicy` restrito a `ANIMES_DIGITAL_HOSTS`.
- **AnimesDigital — probe HLS do primeiro segmento**: além de `#EXTM3U`, lê o primeiro variant e testa `Range: bytes=0-0` no primeiro segmento com `Referer: https://api.anivideo.net/`, validando a URL via `UrlPolicy` e lendo no máximo 1 byte.
- **AnimesDigital — parser `/cdn/` mais estrito**: itera sobre todos os `file: "..."` e aceita somente URLs HTTPS com path `.m3u8` validadas por `UrlPolicy.requireAllowedHttps`.
- **AnimeFire — probe de playlist**: envia `Accept: */*` e mantém a URL como último recurso (`unchecked`) apenas em erro de rede/timeout ou HTTP `5xx`, nunca para `404`/`410`, demais `4xx`, `SecurityException` ou resposta não-HLS.

## 1.0.25 — hardening de segurança, rede, atualizador e backups

- **Rede somente HTTPS e sem cleartext**: `usesCleartextTraffic="false"`, `network_security_config` restritivo e validação central de URLs (`UrlPolicy`) com allowlists de hosts e bloqueio de redirecionamentos cross-protocol nas fontes, capas, player e atualizador.
- **Proteção contra vazamento de URLs assinadas**: logs do app não expõem URLs completas, tokens, assinaturas ou parâmetros sensíveis; regras de ProGuard/release reforçam a remoção de logs e metadados sensíveis no build ofuscado.
- **Atualizador seguro**: verificação de atualização passa a exigir URL permitida, validação de integridade por SHA-256 e assinatura do APK antes de instalar, usando `PackageInstaller` e confirmação explícita do usuário.
- **Backups validados**: importação/restauração verifica estrutura, fontes e URLs, rejeitando entradas com `http://` ou destinos fora da allowlist; `allowBackup="false"` impede cópia automática de dados locais pelo sistema.
- **Assinatura de debug separada da release**: configuração de assinatura de debug isolada da release, mantendo a chave de produção apenas no ambiente de build/release e preservando a atualização por cima via assinatura de release.

## 1.0.24 — pausa automática ao perder foco e legendas com contorno nítido

- **Pausa automática do player**: ao sair do app, trocar de aplicativo ou bloquear a tela, o vídeo e o áudio pausam imediatamente e o progresso é salvo no ponto exato. Ao voltar, o player permanece pausado para você retomar.
- **Legendas sem fundo/cápsula**: removido o fundo atrás das legendas; o texto usa branco suave (`#F4F4F6`) com contorno preto nítido de 4 dp (`Stroke`), sem caixa, sem sombra borrada e sem duplicação entre o overlay Compose e o `SubtitleView` nativo.
- **Diagnóstico e correção de legendas**: faixas externas e embutidas validadas no player, com legibilidade em cenas claras e escuras, em 1 ou várias linhas; o fallback nativo mantém fundo transparente e contorno preto quando necessário.

## 1.0.23 — pausa automática ao perder foco e legendas externas no player

- **Novidades:**
  - **Pausa automática do player**: ao sair do app, trocar de aplicativo ou bloquear a tela, o vídeo e o áudio pausam imediatamente e o progresso é salvo no ponto exato. Ao voltar, o player permanece pausado para o usuário retomar.
- **Correções:**
  - **Legendas externas no player (Spirit Circle / AnimesFHD)**: o player agora carrega e seleciona automaticamente a faixa de legenda externa (`WebVTT`/`SRT`/`ASS`/`TTML`) fornecida pela fonte. No AnimesFHD, *Spirit Circle* entrega legenda PT-BR separada nos episódios 1–6 (e no Player 2 do episódio 7), que antes era ignorada pelo `MediaItem` do ExoPlayer; o Player 1 do episódio 7 já tem legenda embutida (hardsub). A indisponibilidade nas demais fontes é real da própria fonte (AnimeFire sem episódios e AnimesDigital sem o título).

## 1.0.22 — próximo episódio rápido e aba Completos

- **Nova assinatura**: a keystore original não estava disponível, então esta versão usa uma nova keystore local. Para atualizar da 1.0.21 ou anterior sem perder dados, exporte o backup em **Mais → Backups**, desinstale a versão antiga, instale a 1.0.22 e restaure o backup.
- **Próximo episódio mais rápido**: resolução compartilhada com cache em memória + `CacheStore`, deduplicação de requisições em andamento e prefetch automático do próximo episódio quando o primeiro frame fica pronto. Clicar em **Próximo ep.** (ou no aviso dos 3s / auto-play) reaproveita o prefetch e mantém o episódio atual tocando com estado de carregamento e botão Cancelar, sem derrubar o player; em falha, mostra erro com Tentar de novo.
- **Fallback AnimeFire → AnimesFHD**: ao resolver o próximo episódio, se a fonte principal falhar ou não retornar opções, busca o anime na AnimesFHD por similaridade de título validada e resolve o episódio pelo número; a fonte principal continua AnimeFire.
- **Logs de tempo `MaouPlayNext`**: `t0` no clique/aviso 3s/auto-play, `t1` no fim da resolução, `t2` no prepare/buffering/ready do Media3 e `t3` no primeiro frame (`elapsedRealtime` em ms), para medir no logcat.
- **Mais → Completos / Estatísticas**: nova aba mostra animes completos, temporadas/versões concluídas e horas assistidas, agrupadas por anime e por temporada/versão (`variantKey`) a partir das tabelas Room existentes (sem migração de schema).
  - **Regra das horas**: soma de `durationMs` de `episode_progress` com `isWatched = 1` e `durationMs > 0`; episódios assistidos sem duração salva (marcados manualmente/legado) entram com estimativa de **24 min** cada e são contados à parte no texto da tela.
  - **Regra de conclusão**: `anime_progress.isCompleted = 1` é por temporada/versão; um anime é contado como completo quando todas as temporadas/versões registradas para ele no Room estão concluídas.

## 1.0.21 — sinopses sempre em português

- **Sinopse da AnimeFire lida do endpoint certo**: a busca da API não devolve descrição; o texto PT-BR está em `data.hero.synopsis` de `/anime/<id>`. O parser agora lê esse campo (a busca segue leve, sem custo extra de rede).
- **Descrição do AniList não é mais injetada** na Home nem na abertura de animes: o AniList só oferece descrição em inglês, então ela fazia a sinopse aparecer em inglês nos títulos vindos da Home/genêros. O AniList continua enriquecendo nota, banner, gêneros e ano.
- **Filtro de idioma**: textos aparentemente em inglês são descartados em `Sources.description()` (a sinopse passa a vir sempre da fonte — AnimeFire `hero`, AnimesFHD API, AnimesDigital metadados da página).

## 1.0.20 — AnimesDigital reativada como terceira fonte

- **AnimesDigital de volta** (desativada na 1.0.9): busca WordPress via Jsoup com variantes Legendado/Dublado (página dublada via fragmento interno de versão), player 1 (`api.anivideo.net`, `/cdn/` ou `videohls.php`) probado com Referer do host de vídeo e opções por resolução via manifesto. Episódios só com Player 2 (Blogger) seguem com erro explícito.
- Aparece como chip próprio na Buscar (Todas/AnimeFire/AnimesFHD/AnimesDigital/Dublados) e como terceiro fallback validado na resolução de itens da Home/AniList; chave de versão `ad:<url>` integrada ao progresso/backup e à migração de variantes.

## 1.0.19 — correções dos achados de debug na aba Backups e fluxos

- **Backups internos acessíveis**: a tela de Backups agora rola inteira (cabeçalho, botões e a lista “Backups neste aparelho” no mesmo scroll) — antes a lista ficava espremida num filete no rodapé, com Restaurar/Excluir fora da tela.
- **Diálogo de restauração completo**: corrigida a precedência do `if-else` na montagem do texto — voltam as linhas de contagem e o aviso “Isso substitui seus favoritos e sua lista atual”.
- **Leitura dos backups fora da UI**: contagens dos arquivos são lidas em `Dispatchers.IO` (nada de IO síncrono durante a composição).
- **Excluir backup pede confirmação**; arquivos internos passam a se chamar `maou-backup-<data>.json` (com milissegundos, sem sobrescrever no mesmo segundo). Backups antigos com o nome anterior continuam listados/restauráveis.
- **Continuar Assistindo sem duplicados**: progresso/episódios salvos com `variantKey` canônico em todos os caminhos (Buscar, Continuar Assistindo e backup); migração única funde as linhas legadas `variantKey="default"` na chave canônica (`af:<url>`/`fhd:<id>`) sem perder assistido/posição.
- **“Limpar cache” pede confirmação** antes de apagar.
- **Assistir do destaque funciona**: o botão resolve o anime, abre os episódios e já pede a reprodução do primeiro episódio não assistido (antes era idêntico a “Detalhes”).
- **Erros offline mais claros**: mensagens de rede na Home viram texto amigável em português (sem exceção técnica em inglês) e os avisos por fonte na Buscar não são mais exibidos em duplicado.

## 1.0.18 — correções de bugs do debug (player, tema, orientação, capas e gêneros AniList)

- **Voltar do player preserva a tela**: o player embutido agora entra como overlay sobre o Scaffold (antes a tela de busca/detalhes era descartada da composição e o retorno caía na busca vazia, perdendo query, resultados e episódios).
- **Tema Claro funcional**: `ThemeMode` agora é aplicado de fato (`dark` era calculado e ignorado; o tema era sempre o AMOLED escuro). Novo esquema claro roxo; Home usa fundo/textos do tema.
- **Orientação restaurada ao sair do player**: captura a orientação anterior em vez de voltar para `UNSPECIFIED` (que podia prender a tela em landscape com o giro automático desligado).
- **Resolução de títulos do AniList validada (categoria Hentai/gêneros)**: ao abrir um item vindo de gênero, os candidatos da AnimeFire/AnimesFHD são conferidos por similaridade de título (english/romaji/native × BR/US/JP) antes de abrir — “Overflow” não resolve mais para “Overlord”, e título sem correspondência mostra aviso claro em vez de tela de detalhes com erro 404 e 0 episódios.
- **Capas com downsampling e cache LRU limitado (32 MB)**: bitmaps são decodificados reduzidos (máx. 1200px) e o cache em memória tem teto — menos jank no scroll da Home e memória sob controle na sessão.
- **Chip de fonte na Buscar refiltra sozinho**: ao trocar Todas/AnimeFire/AnimesFHD/Dublados com uma busca ativa, a pesquisa é refeita na hora (antes era preciso tocar na lupa/Enter de novo).
- Gênero selecionado na Home é preservado ao trocar de aba (`rememberSaveable`).

## 1.0.17 — rebranding para Maou, ícone preto, HUDs sem tremor e Pular intro

- Rebranding completo para **Maou** (nome do app, telas, backup, README, `rootProject.name`, repositório GitHub `jonas854/Maou`). `applicationId`, keystore e arquivos internos de dados (banco local, cache e preferências) foram preservados para atualizar por cima sem perder favoritos/progresso; backups antigos continuam restauráveis.
- Ícone do grimório com Play em **preto AMOLED** (`#000000`), contornos lilás e páginas claras para manter contraste; recursos `ic_launcher*`/`mipmap` atualizados dentro da safe zone do Adaptive Icon.
- Gestos de brilho/volume no player isolados por metade da tela, com percentuais inteiros e HUDs de geometria fixa (fonte tabular `tnum`): sem tremor de espessura/largura e sem a barra de volume piscar ao soltar o gesto de brilho.
- Botão discreto **Pular intro** (+85s com clamp em `[0, durationMs-1000]`, salvando o novo ponto no Room).

## 1.0.16 — gestos de brilho/volume no player e novo ícone

- Player embutido com gestos verticais nas laterais: **esquerda** ajusta brilho da tela (restaurado ao sair) e **direita** ajusta volume de mídia, com indicador vertical AMOLED preto/roxo e porcentagem.
- Novo ícone do aplicativo: **grimório aberto** com páginas estilizadas, marcador de página e **botão Play** centralizado.

## 1.0.15 — correção de URLs do AniList, erros HTTP e player horizontal

- `openHomeAnime()` agora valida se `sourceUrl` é da AnimeFire ou AnimesFHD antes de abrir direto; itens vindos do AniList (filtros de gênero ou fallback) são resolvidos por título na AnimeFire (fallback AnimesFHD).
- `AnimeFireSource.getJson()` deixou de mascarar erros HTTP (`404`, `403`, `429`, `5xx`) como "Sem conexão".
- Player embutido abre automaticamente em **modo horizontal (landscape)** por padrão e restaura a orientação ao sair.
- Adicionados botões circulares **`-10s`** e **`+10s`** junto ao Play/Pause no player.

## 1.0.14 — Room, Media3/ExoPlayer, layout compacto e responsividade

- Migração de persistência para **Room/SQLite** (`favorites`, `episode_progress`, `anime_progress`) com migração única do JSON legado e chave estrita `(source, animeKey, episodeNumber, variantKey)`.
- Transações atômicas (`@Transaction`) para marcar assistido, desmarcar (limpando posição residual), marcar anteriores (sem alterar o episódio atual) e conclusão automática (`>= 92%` ou `STATE_ENDED` com `durationMs > 0`).
- **Player embutido Media3/ExoPlayer** AMOLED preto (`#000000`) com acentos `#9D4EDD`, headers preservados, escape para player externo (`Intent.ACTION_VIEW`), tela cheia com `WindowInsetsControllerCompat`, botão manual **Próximo ep.**, aviso nos últimos **3 segundos**, toggle **Reprodução automática** (desligado por padrão) em Mais → Configurações e salvamento/seek preciso.
- Layout corrigido nos episódios em andamento: chip compacto de minutagem + barra fina de progresso na base + `↶ Desmarcar` + `Marcar anteriores` em `FlowRow` sem sobrepor o botão de Play.
- Otimizações de responsividade: abertura direta pela Home sem busca bloqueante, episódios carregados antes da sinopse, leitura assíncrona via Room `Flow`, throttle na limpeza LRU do cache e probe paralelo das trilhas HLS.

## 1.0.13 — redesenho de Buscar e Detalhes/Episódios

- Busca em pill com chips compactos (Todas, AnimeFire, AnimesFHD, Dublados) e cards escuros com badges.
- Detalhes em card com borda sutil, “Episódios (N)” e linhas de episódio com play à direita.
- Home: largura fixa nos cards de trilhos para títulos longos não esticarem o layout.

## 1.0.12 — correção de títulos genéricos na Home

- Títulos vindos de campos JSON nulos (“null”/“Anime”) não são mais exibidos nem mantidos em cache; snapshots inválidos são descartados e reconsultados.
- Cadeia de títulos preservada: fonte/AnimeFire → romaji/english/native do AniList → slug formatado da URL.

## 1.0.11 — polimento visual e ergonomia

- Home sem selos repetidos de fonte sobre os cards.
- Busca mais compacta e com busca pelo OK/Enter do teclado.
- Continuar Assistindo em tiras baixas com ícones de player e confirmação de remoção.

## 1.0.10 — Home AnimeFire-first e barras compactas

- Home passa a abrir primeiro pelo AnimeFire/cache local; AniList virou enriquecimento assíncrono com timeout curto.
- Corrigida a exibição literal de títulos “null” vindos de campos JSON nulos.
- TopBar e BottomBar compactas; Configurações movidas para a aba Mais.

## 1.0.9 — Home AniList, tema AMOLED roxo e fontes reduzidas

- Nova Home via AniList GraphQL (destaque, Em alta, Novos episódios e Recém adicionados), com snapshot em cache e TTL de 3 horas.
- Tema AMOLED preto/roxo e navegação em Início, Buscar, Favoritos e Mais.
- Reprodução restrita a AnimeFire (principal) e AnimesFHD (fallback).

## 1.0.8 — correção de favoritos e crash em listas

- Corrigido o toggle da estrela na busca, preservando a fonte real e removendo favoritos legados por URL.
- Favoritos duplicados/legados são normalizados ao carregar e salvar.
- Chaves das listas Compose foram reforçadas para impedir crash com dados duplicados.

## 1.0.7 — AnimeFire como fonte principal

- AnimeFire agora é a primeira fonte na busca agregada, nos chips de seleção e na busca inicial de populares.
- AnimesFHD e as demais fontes continuam disponíveis como fallback.

## 1.0.6 — TTLs de cache, atualizador via GitHub Releases e correção na troca de episódios

- Cache de episódios/temporadas ajustado para 6 horas (exibe o cache primeiro e atualiza em segundo plano após expirar).
- Sinopse, metadados e capas com cache persistente de 30 dias, preservados independentemente da expiração da lista de episódios.
- Verificação de atualizações via GitHub Releases (`releases/latest`) com cooldown automático de 3 dias, aviso discreto não bloqueante, seção em Configurações, download via `DownloadManager` e abertura do instalador padrão via `FileProvider`.
- Corrigido bug em que selecionar o Episódio 2+ após reproduzir o Episódio 1 mantinha as opções do episódio anterior no seletor de fontes.

## 1.0.5 — cache persistente de episódios e fontes

- Cache em disco de episódios/temporadas e fontes de reprodução, com TTL de 24 horas.
- Evicção LRU automática com limite de 150 MB.
- Revalidação manual de listas e fontes, além de atualização automática de cache expirado.
- Configurações agora mostram o uso do cache e oferecem “Limpar cache”.

## 1.0.4 — reformulação visual de busca e detalhes

- Cards com pôster vertical ampliado, metadados/tags reorganizados e estrela compacta.
- Página do anime com capa ampliada, metadados, favorito e sinopse expansível na mesma rolagem dos episódios.
- Sinopses obtidas da API do AnimesFHD e, nas fontes HTML, por metadados/blocos disponíveis na página.

## 1.0.3 — marcação manual e player do aparelho

- Reprodução delegada ao player de vídeo escolhido pelo Android, sem exigir VLC ou player interno.
- Marcação manual de episódio, toggle para desmarcar e confirmação para marcar episódios anteriores em lote.
- Marcações sincronizadas com a página do anime, “Continuar Assistindo” e o backup atual.
- Indicador ✓ Assistido e ▶ Em andamento na lista de episódios.
- Lista de episódios assistidos persistida junto ao histórico.
- Voltar fecha seletor/dialog; na página de anime retorna à origem (resultados, Favoritos ou Continuar).

## 1.0.2 — ajuste visual final

- Espaçamento superior uniforme com statusBars/cutout.
- Cabeçalho e filtros da busca ocultados na página do anime; botão voltar restaura resultados.
- Removida linha duplicada de título/favorito na página de episódios.

## 1.0.1 — ajuste visual

- Topo de todas as telas respeita statusBars/cutout com folga consistente.
- Ao abrir um anime pela busca, o cabeçalho de busca e os filtros são ocultos; volta aos resultados com o botão “‹ Resultados”.
- Mantido o ícone anterior com personagem de anime 3D e nome do launcher.

## 1.0.0 — versão final

- App em Kotlin + Jetpack Compose, Android minSdk 26.
- 4 abas: Continuar Assistindo, Buscar, Favoritos e Backups.
- Reprodução via Intent para o player de vídeo escolhido pelo Android.
- Seletor antes da reprodução com fontes, qualidade e preferência local.
- Favoritos, histórico, posição e data/hora em arquivos JSON locais.
- Backups: salvar interno, exportar/restaurar via Storage Access Framework e validação/cancelamento seguro.
- Tema claro, escuro e seguir o aparelho.
- Fontes: AnimesFHD; AnimeFire; AnimesDigital (player 1); HiAnime; AnimeDrive (catalogação, stream sujeito ao Cloudflare da CDN); AnimesROLL (decoder, fontes/video Google podem expirar).
- Busca agregada em paralelo com timeout de 9 s por fonte.
- APK release assinada localmente, 1,27 MB, R8+shrinking.
