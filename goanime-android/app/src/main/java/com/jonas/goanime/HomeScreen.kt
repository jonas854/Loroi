package com.jonas.goanime

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.Role
import com.jonas.goanime.source.AnimeFireSource
import com.jonas.goanime.source.AnimesFhdSource
import com.jonas.goanime.source.Sources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val MaouPurple = Color(0xFF9D4EDD)
private val MaouDeepPurple = Color(0xFF7B2CBF)
private val MaouSurface = Color(0xFF0D0B12)
private val TitleNormalizationRegex = Regex("[^a-z0-9]+")

private fun cleanDisplayTitle(item: AniListAnime): String = displayAnimeTitle(item)

/** Erros de rede viram mensagem amigável (nada de exceção técnica em inglês na tela). */
private fun friendlyHomeError(e: Exception): String {
    val m = e.message.orEmpty()
    val offline = e is java.io.IOException ||
        "Unable to resolve host" in m ||
        "No address associated" in m ||
        "Failed to connect" in m
    return if (offline) {
        "Sem conexão com a internet. Verifique o Wi-Fi/dados móveis e tente novamente."
    } else {
        m.ifBlank { "Não foi possível carregar a Home." }
    }
}

@Composable
fun HomeSectionTitle(title: String) {
    Text(
        title,
        color = MaterialTheme.colorScheme.onBackground,
        fontSize = 23.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.padding(start = 16.dp, top = 22.dp, bottom = 10.dp),
    )
}

@Composable
private fun ScoreText(item: AniListAnime) {
    if (item.score != null) {
        Text(
            "★ ${(item.score / 10.0).let { "%.1f".format(it) }}",
            color = MaouPurple,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun WideAnimeCard(item: AniListAnime, modifier: Modifier = Modifier, onOpen: (AniListAnime) -> Unit) {
    // Largura travada: título longo nunca estica o card nem deixa buraco preto.
    Column(modifier = modifier.width(232.dp).clickable(role = Role.Button) { onOpen(item) }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaouSurface),
        ) {
            CoverImage(
                item.bannerUrl ?: item.coverUrl,
                Modifier.size(232.dp, 132.dp).clip(RoundedCornerShape(14.dp)),
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            cleanDisplayTitle(item),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (item.episodeNumber != null) {
            Text(
                "Episódio ${item.episodeNumber}",
                color = Color(0xFFB9AFc7),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PosterAnimeCard(item: AniListAnime, onOpen: (AniListAnime) -> Unit) {
    Column(
        modifier = Modifier.width(126.dp).clickable(role = Role.Button) { onOpen(item) },
    ) {
        CoverImage(
            item.coverUrl,
            Modifier.size(126.dp, 176.dp).clip(RoundedCornerShape(14.dp)),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            cleanDisplayTitle(item),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ScoreText(item)
            if (item.year != null) {
                Text(item.year.toString(), color = Color(0xFFB9AFC7), fontSize = 11.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenAnime: (AniListAnime) -> Unit,
    onPlayAnime: (AniListAnime) -> Unit = onOpenAnime,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<AniListHome?>(null) }
    var cacheLoading by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedGenre by rememberSaveable { mutableStateOf<String?>(null) }
    var genreItems by remember { mutableStateOf<List<AniListAnime>>(emptyList()) }
    var genreLoading by remember { mutableStateOf(false) }

    fun normalizeTitle(raw: String): String {
        val valid = validAnimeTitle(raw) ?: return ""
        return valid.lowercase().replace(TitleNormalizationRegex, " ").trim()
    }

    fun animeFireHome(): AniListHome {
        fun convert(items: List<AnimesFhdSource.AnimeItem>): List<AniListAnime> =
            items.mapNotNull { animeItem ->
                // Cadeia: título da fonte -> slug formatado da URL. Nunca "Anime".
                val title = validAnimeTitle(animeItem.title)
                    ?: formatSlugTitle(animeItem.effectiveUrl)
                    ?: return@mapNotNull null
                AniListAnime(
                    id = animeItem.effectiveUrl.hashCode().toLong(),
                    title = title,
                    coverUrl = animeItem.coverUrl,
                    bannerUrl = animeItem.coverUrl,
                    description = animeItem.description.replace("null", "", ignoreCase = true).trim(),
                    score = null,
                    year = animeItem.year.takeIf { it > 0 },
                    genres = animeItem.category.split(",", "•").map { it.trim() }.filter { it.isNotBlank() },
                    sourceUrl = animeItem.effectiveUrl,
                )
            }
        val converted = convert(Sources.search(AnimeFireSource.name, ""))
        val feed = runCatching { AnimeFireSource.releaseFeed() }.getOrNull()
        val recentEpisodes = feed?.recentEpisodes?.let(::convert).orEmpty()
            .ifEmpty { converted }
        val recentAdded = feed?.recentAdded?.let(::convert).orEmpty()
            .ifEmpty { converted.reversed() }
        val genres = (converted + recentAdded).flatMap { it.genres }.distinct()
            .ifEmpty { listOf("Ação", "Aventura", "Comédia", "Drama", "Romance") }
        return AniListHome(
            trending = converted,
            recentEpisodes = recentEpisodes,
            recentAdded = recentAdded,
            genres = genres.take(18),
            savedAtEpochMs = System.currentTimeMillis(),
        )
    }

    suspend fun enrichWithAniList(base: AniListHome): AniListHome {
        val ani = withTimeoutOrNull(6_000) {
            withContext(Dispatchers.IO) { AniListClient.loadHome() }
        } ?: return base
        // Só enriquece com título válido e correspondência exata normalizada;
        // nunca troca o título da fonte nem colide por sinopse parecida.
        val byTitle = ani.all
            .filter { validAnimeTitle(it.title) != null }
            .associateBy { normalizeTitle(it.title) }
            .filterKeys { it.isNotBlank() && it != "anime" && it != "null" }
        fun merge(item: AniListAnime): AniListAnime {
            if (validAnimeTitle(item.title) == null) return item
            val extra = byTitle[normalizeTitle(item.title)] ?: return item
            return item.copy(
                // Descrição do AniList é sempre em inglês: não injetar na Home
                // (a sinopse exibida vem da fonte, em PT-BR) — e limpa qualquer
                // descrição em inglês que tenha vindo de cache antigo.
                description = if (Sources.looksEnglish(item.description)) "" else item.description,
                score = item.score ?: extra.score,
                bannerUrl = extra.bannerUrl ?: item.bannerUrl,
                genres = item.genres.ifEmpty { extra.genres },
                year = item.year ?: extra.year,
            )
        }
        return base.copy(
            trending = base.trending.map(::merge),
            recentEpisodes = base.recentEpisodes.map(::merge),
            recentAdded = base.recentAdded.map(::merge),
            genres = (base.genres + ani.genres)
                .filterNot { isBlockedAniListGenre(it) }
                .distinct()
                .take(18),
        )
    }

    suspend fun refresh(force: Boolean) {
        val current = snapshot
        val stale = current == null || force ||
            System.currentTimeMillis() - current.savedAtEpochMs >= CacheStore.HOME_TTL_MS
        if (!stale || loading) return
        loading = true
        error = null
        try {
            // 1) AnimeFire/cache primeiro: abre a Home sem esperar o AniList.
            val primary = withContext(Dispatchers.IO) {
                runCatching { animeFireHome() }.getOrNull()
                    ?.takeIf { it.trending.isNotEmpty() }
            }
            val base = primary ?: withTimeoutOrNull(8_000) {
                withContext(Dispatchers.IO) { AniListClient.loadHome() }
            }
            if (base == null) {
                if (snapshot == null) error = "Não foi possível carregar a Home."
                return
            }
            withContext(Dispatchers.IO) { CacheStore.saveHomeSnapshot(context, base) }
            snapshot = base
            // 2) AniList só enriquece (notas/sinopse/banner) sem bloquear a abertura.
            val enriched = enrichWithAniList(base)
            if (enriched !== base) {
                withContext(Dispatchers.IO) { CacheStore.saveHomeSnapshot(context, enriched) }
                snapshot = enriched
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (snapshot == null) error = friendlyHomeError(e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(context) {
        try {
            snapshot = runCatchingCancellable {
                withIo { CacheStore.loadHomeSnapshot(context.applicationContext) }
            }.getOrNull()
        } finally {
            cacheLoading = false
        }
        refresh(force = true)
    }

    LaunchedEffect(selectedGenre) {
        val genre = selectedGenre ?: run {
            genreItems = emptyList()
            genreLoading = false
            return@LaunchedEffect
        }
        if (isBlockedAniListGenre(genre)) {
            genreItems = emptyList()
            genreLoading = false
            return@LaunchedEffect
        }
        genreLoading = true
        try {
            val aniListGenre = when (genre) {
                "Ação" -> "Action"
                "Aventura" -> "Adventure"
                "Comédia" -> "Comedy"
                "Drama" -> "Drama"
                "Romance" -> "Romance"
                else -> genre
            }
            runCatchingCancellable {
                withContext(Dispatchers.IO) { AniListClient.searchByGenre(aniListGenre) }
            }.onSuccess { genreItems = it }
                .onFailure { genreItems = snapshot?.all?.filter { genre in it.genres }.orEmpty() }
        } finally {
            genreLoading = false
        }
    }

    val home = snapshot
    if (home == null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (loading || cacheLoading) {
                CircularProgressIndicator(color = MaouPurple)
                Spacer(Modifier.height(14.dp))
                Text("Carregando a Home…", color = MaterialTheme.colorScheme.onBackground)
            } else {
                Text(error ?: "Home indisponível no momento.", color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { scope.launch { refresh(force = true) } }) {
                    Text("Tentar novamente")
                }
            }
        }
        return
    }

    val featured = home.trending.firstOrNull { !it.bannerUrl.isNullOrBlank() } ?: home.trending.firstOrNull()
    val fixedGenreSections = remember(home) {
        listOf("Aventura" to "Adventure", "Comédia" to "Comedy", "Slice of Life" to "Slice of Life")
            .map { (label, genreName) -> label to home.all.filter { genreName in it.genres } }
            .filter { (_, items) -> items.isNotEmpty() }
    }
    PullToRefreshBox(
        isRefreshing = loading,
        onRefresh = { scope.launch { refresh(force = true) } },
        modifier = Modifier.fillMaxSize(),
    ) {
    LazyColumn(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        item(contentType = "home-actions") {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.weight(1f))
                    if (loading) CircularProgressIndicator(color = MaouPurple, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { scope.launch { refresh(force = true) } }) {
                        Text(
                            "Atualizar",
                            color = MaouPurple,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
        if (featured != null) {
            item(contentType = "featured-anime") {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(role = Role.Button) { onOpenAnime(featured) },
                ) {
                    CoverImage(
                        featured.bannerUrl ?: featured.coverUrl,
                        Modifier.fillMaxWidth().height(218.dp).clip(RoundedCornerShape(18.dp)),
                    )
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)),
                                ),
                            ),
                    )
                    Column(
                        modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                    ) {
                        Text(
                            cleanDisplayTitle(featured),
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (featured.description.isNotBlank() && !Sources.looksEnglish(featured.description)) {
                            Text(
                                featured.description,
                                color = Color(0xFFE6DDF2),
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            ScoreText(featured)
                            Text(featured.genres.take(3).joinToString(" • "), color = Color(0xFFD8CCEB), fontSize = 11.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onPlayAnime(featured) },
                                colors = ButtonDefaults.buttonColors(containerColor = MaouDeepPurple),
                            ) { Text("Assistir") }
                            Button(
                                onClick = { onOpenAnime(featured) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaouSurface,
                                    contentColor = Color.White,
                                ),
                            ) { Text("Detalhes") }
                        }
                    }
                }
            }
        }

        item(contentType = "genre-filter-row") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                home.genres.forEach { genre ->
                    FilterChip(
                        selected = selectedGenre == genre,
                        onClick = { selectedGenre = if (selectedGenre == genre) null else genre },
                        label = { Text(genre, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaouPurple,
                            selectedLabelColor = Color.White,
                            containerColor = MaouSurface,
                            labelColor = Color(0xFFE6DDF2),
                        ),
                    )
                }
            }
        }

        if (selectedGenre != null) {
            item(contentType = "section-title") { HomeSectionTitle(selectedGenre!!) }
            item(contentType = "selected-genre-content") {
                if (genreLoading) {
                    Row(Modifier.padding(16.dp)) {
                        CircularProgressIndicator(color = MaouPurple, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Carregando gênero…", color = Color.White, fontSize = 13.sp)
                    }
                } else {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    ) {
                        items(
                            items = genreItems,
                            key = { "genre-${it.id}" },
                            contentType = { "poster-anime" },
                        ) { item -> PosterAnimeCard(item, onOpenAnime) }
                    }
                }
            }
        }

        item(contentType = "section-title") { HomeSectionTitle("Em alta") }
        item(contentType = "anime-carousel") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                items(
                    items = home.trending,
                    key = { "trending-${it.id}" },
                    contentType = { "wide-anime" },
                ) { item -> WideAnimeCard(item, onOpen = onOpenAnime) }
            }
        }

        item(contentType = "section-title") { HomeSectionTitle("Novos episódios") }
        item(contentType = "anime-carousel") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                items(
                    items = home.recentEpisodes,
                    key = { "episode-${it.id}-${it.episodeNumber}" },
                    contentType = { "wide-anime" },
                ) { item -> WideAnimeCard(item, onOpen = onOpenAnime) }
            }
        }

        item(contentType = "section-title") { HomeSectionTitle("Recém adicionados") }
        item(contentType = "anime-carousel") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                items(
                    items = home.recentAdded,
                    key = { "recent-${it.id}" },
                    contentType = { "poster-anime" },
                ) { item -> PosterAnimeCard(item, onOpenAnime) }
            }
        }

        fixedGenreSections.forEach { (label, itemsForGenre) ->
            item(contentType = "section-title") { HomeSectionTitle(label) }
            item(contentType = "anime-carousel") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    items(
                        items = itemsForGenre,
                        key = { "$label-${it.id}" },
                        contentType = { "poster-anime" },
                    ) { item -> PosterAnimeCard(item, onOpenAnime) }
                }
            }
        }

        item(contentType = "home-footer") {
            Spacer(Modifier.height(26.dp))
            Text(
                "Catálogo Maou. A reprodução usa a fonte disponível para cada episódio.",
                color = Color(0xFF9B8FB0),
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            Spacer(Modifier.height(12.dp))
        }
    }
    }
}
