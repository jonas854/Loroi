<p align="center">
  <img src="assets/maou-icon.svg" width="140" alt="Ícone do Maou">
</p>

<h1 align="center">Maou</h1>

<p align="center">
  Aplicativo Android nativo em Kotlin e Jetpack Compose para assistir e acompanhar animes.
</p>

## Sobre o projeto

O **Maou** reúne catálogo, acompanhamento de episódios e reprodução de animes em um app Android com visual AMOLED preto (`#000000`) e acentos roxos (`#9D4EDD`). Os dados de favoritos, progresso e backups ficam no próprio aparelho, e a reprodução acontece em um player nativo integrado com escape para um player externo.

O projeto não hospeda conteúdo: o catálogo e os streams são obtidos diretamente das fontes configuradas no aplicativo.

## Principais recursos

### Streaming e player

- **Player nativo com Media3/ExoPlayer**, com suporte a HLS, MP4 e cabeçalhos HTTP necessários das fontes.
- **Fontes integradas**:
  - **AnimeFire** como fonte principal;
  - **AnimesFHD** como fallback, inclusive na resolução do próximo episódio;
  - **AnimesDigital** como opção adicional de catálogo e reprodução;
  - **AniList** para enriquecimento assíncrono de metadados (nota, gêneros, banners e ano).
- **Gestos no player**: arrastar o lado esquerdo da tela ajusta o brilho e arrastar o lado direito ajusta o volume, com HUD discreto.
- **Pular introdução**: botão que avança 85 segundos no episódio atual e salva a nova posição no Room.
- **Próximo episódio**: botão manual, aviso nos últimos 3 segundos do episódio e pré-carregamento em cache para trocar de episódio com mais rapidez.
- **Auto-play opcional**: a reprodução automática do próximo episódio vem **desligada por padrão** e pode ser ativada em **Mais → Configurações → Reprodução automática**.
- **Player externo**: o app oferece escape via `Intent.ACTION_VIEW` quando o usuário prefere reproduzir em outro player instalado no aparelho.

### Catálogo, progresso e estatísticas

- **Busca agregada** por título, com filtros por fonte e opções legendado/dublado quando disponíveis.
- **Home e favoritos** com continuidade de progresso por anime, temporada e versão.
- **Progresso persistido no Room/SQLite**: episódio assistido, minutagem, **Marcar assistido**, **Desmarcar** e **Marcar anteriores**.
- **Continuar Assistindo** com os animes em andamento e retomada da posição salva.
- **Aba Completos** no menu **Mais**: animes e temporadas concluídos, agrupados por temporada/versão, com total de horas assistidas (duração real quando disponível e estimativa de 24 minutos para episódios sem duração registrada).
- **Backups locais** para salvar, exportar e restaurar favoritos e histórico de progresso.

## Stack técnica

- **Linguagem/UI:** Kotlin, Jetpack Compose e Material 3.
- **Tema:** AMOLED preto (`#000000`) com acentos roxos (`#9D4EDD`, `#7B2CBF` e `#5A189A`).
- **Persistência:** Room/SQLite local e backups em JSON.
- **Mídia:** Media3/ExoPlayer com fontes HTTPS (HLS/MP4).
- **Rede e dados:** APIs JSON (AnimeFire, AnimesFHD e AniList GraphQL) e Jsoup para páginas HTML.
- **Android:** `minSdk 26`, `compileSdk`/`targetSdk 35`.

## Download e instalação

Baixe o APK mais recente na página de **[Releases](https://github.com/jonas854/Maou/releases)** do GitHub.

> **Nota sobre assinatura:** o APK oficial de release é compilado e assinado pelo GitHub Actions e publicado nas **Releases**. Builds debug locais usam uma keystore de debug separada e não substituem o APK oficial. Para atualizar da versão `1.0.21` ou anterior para `1.0.22` ou mais recente, exporte um backup em **Mais → Backups**, desinstale a versão antiga, instale a nova e restaure o backup.

## Como compilar localmente

Pré-requisitos:

- JDK 17 ou superior (o workflow de release usa JDK 21);
- Android SDK com a plataforma 35 configurada (`ANDROID_HOME` ou `goanime-android/local.properties`).

```bash
cd goanime-android
./gradlew --no-daemon assembleDebug
```

O APK de debug é gerado em `goanime-android/app/build/outputs/apk/debug/app-debug.apk`.

Para desenvolvimento local, o script [`scripts/build-and-install.sh`](scripts/build-and-install.sh) é um atalho portátil que compila o APK de debug, instala via ADB e abre o app em um aparelho conectado. Ele usa `JAVA_HOME` e `ANDROID_HOME`/`ANDROID_SDK_ROOT` do ambiente (com fallback opcional para `tools/` dentro do repositório) e exige `adb` ou o Android SDK configurado:

```bash
./scripts/build-and-install.sh
```

## Assinatura de release e GitHub Actions

O workflow [`.github/workflows/release.yml`](.github/workflows/release.yml) compila o APK de release, verifica a assinatura e publica o arquivo em uma GitHub Release quando uma tag `vX.Y.Z` é enviada ou quando o workflow é disparado manualmente via `workflow_dispatch`.

A assinatura de release é feita com GitHub Actions Secrets, sem credenciais no repositório:

- `MAOU_KEYSTORE_BASE64`
- `MAOU_KEY_ALIAS`
- `MAOU_KEYSTORE_PASSWORD`
- `MAOU_KEY_PASSWORD`

Os valores desses secrets nunca devem ser versionados, impressos ou commitados. Localmente, o Gradle também pode ler credenciais de variáveis de ambiente ou de um `keystore.properties` ignorado pelo Git.

## Aviso Legal / Isenção de Responsabilidade (Disclaimer)

O **Maou** é um projeto de software voltado exclusivamente à interface/player e à organização de catálogo. O aplicativo **não hospeda, armazena, envia ou distribui** arquivos de vídeo, áudio ou qualquer conteúdo protegido por direitos autorais, e não possui servidor de mídia próprio.

- **Fontes externas:** links, streams e metadados exibidos ou obtidos pelo aplicativo são indexados ou fornecidos por fontes externas de terceiros, sobre as quais o projeto e seu mantenedor não têm controle, propriedade ou vínculo.
- **Uso pelo usuário:** o aplicativo não incentiva a violação de direitos autorais. A responsabilidade pelo uso do aplicativo e pelo acesso a fontes externas é inteiramente do usuário, que deve respeitar a legislação aplicável e os termos das fontes utilizadas.
- **Contato e remoção (DMCA / Notice & Takedown):** detentores de direitos que identificarem algum link ou referência externa indevida podem abrir uma issue no [repositório oficial](https://github.com/jonas854/Maou/issues) ou contatar o mantenedor pelo perfil [@jonas854](https://github.com/jonas854) no GitHub, informando a referência, a URL e o motivo da solicitação. Cada caso será analisado e, quando aplicável, a referência sob o escopo do projeto será removida ou ajustada.

Consulte o texto completo em [`DISCLAIMER.md`](DISCLAIMER.md).

## Licença

Este projeto é distribuído sob a **PolyForm Noncommercial License 1.0.0**. Consulte o arquivo [`LICENSE`](LICENSE) para os termos completos.
