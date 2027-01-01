package com.jonas.goanime

import android.content.Context
import com.jonas.goanime.source.AnimesFhdSource
import com.jonas.goanime.source.Sources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Carrega a fila de episódios da fonte para retomar pelo Continuar Assistindo.
 * Usa cache fresco quando disponível, busca na fonte caso contrário e cai para
 * o cache antigo se a rede falhar. Garante que o episódio atual esteja na fila
 * mesmo quando a fonte não o retorna, para o player não perder o vínculo.
 */
internal suspend fun loadEpisodeQueueForResume(
    context: Context,
    anime: AnimesFhdSource.AnimeItem,
    versionKey: String,
    currentEpisodeNumber: String,
    currentEpisodeUrl: String,
    currentEpisodeId: Long,
): List<AnimesFhdSource.EpisodeItem> = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val cached = try {
        CacheStore.loadEpisodes(appContext, anime.sourceId, anime.effectiveUrl, versionKey)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    val cachedEpisodes = cached?.episodes.orEmpty()
    var episodes = cachedEpisodes
    if (cached == null || !cached.isFresh || cachedEpisodes.isEmpty()) {
        val fetched = try {
            Sources.episodes(anime, versionKey)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (fetched != null && fetched.second.isNotEmpty()) {
            episodes = fetched.second
            try {
                CacheStore.saveEpisodes(appContext, anime, versionKey, fetched.first, fetched.second)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Cache é apenas otimização; a fila já está pronta para o player.
            }
        }
    }
    withCurrentEpisode(
        episodes = episodes,
        anime = anime,
        currentEpisodeNumber = currentEpisodeNumber,
        currentEpisodeUrl = currentEpisodeUrl,
        currentEpisodeId = currentEpisodeId,
    )
}

private fun withCurrentEpisode(
    episodes: List<AnimesFhdSource.EpisodeItem>,
    anime: AnimesFhdSource.AnimeItem,
    currentEpisodeNumber: String,
    currentEpisodeUrl: String,
    currentEpisodeId: Long,
): List<AnimesFhdSource.EpisodeItem> {
    val deduped = episodes.distinctBy { it.effectiveUrl.ifBlank { "id:${it.id}:${it.number}" } }
    val wanted = parseEpisodeNumber(currentEpisodeNumber)
    val hasCurrent = deduped.any { ep ->
        (currentEpisodeUrl.isNotBlank() && ep.effectiveUrl == currentEpisodeUrl) ||
            (wanted != null && abs(ep.number - wanted) < 0.01)
    }
    if (hasCurrent || wanted == null) return deduped
    val label = if (wanted == wanted.toLong().toDouble()) {
        wanted.toLong().toString()
    } else {
        wanted.toString()
    }
    val current = AnimesFhdSource.EpisodeItem(
        id = currentEpisodeId,
        number = wanted,
        title = "Episódio $label",
        aired = "",
        sourceId = anime.sourceId,
        episodeUrl = currentEpisodeUrl,
        animeUrl = anime.effectiveUrl,
    )
    return (deduped + current).sortedBy { it.number }
}

private fun parseEpisodeNumber(raw: String): Double? {
    val trimmed = raw.trim()
    trimmed.toDoubleOrNull()?.let { return it }
    return Regex("""\d+(?:[.,]\d+)?""").find(trimmed)
        ?.value
        ?.replace(',', '.')
        ?.toDoubleOrNull()
}
