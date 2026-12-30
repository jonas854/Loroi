package com.jonas.goanime.source

import com.jonas.goanime.UrlPolicy
import com.jonas.goanime.titleMatchScore
import org.jsoup.Jsoup

/**
 * Dispatcher das fontes de reprodução do Maou.
 * AnimeFire é a fonte principal; AnimesFHD e AnimesDigital são os fallbacks.
 */
object Sources {
    val ids = listOf(AnimeFireSource.name, AnimesFhdSource.name, AnimesDigitalSource.name)
    const val ALL = "Todas"

    fun search(sourceId: String, query: String): List<AnimesFhdSource.AnimeItem> = when (sourceId) {
        AnimeFireSource.name -> AnimeFireSource.search(query)
        AnimesDigitalSource.name -> AnimesDigitalSource.search(query)
        else -> AnimesFhdSource.search(query)
    }

    fun defaultVersionKey(anime: AnimesFhdSource.AnimeItem): String = when (anime.sourceId) {
        AnimeFireSource.name -> "af:${anime.effectiveUrl}"
        AnimesDigitalSource.name -> "ad:${anime.effectiveUrl}"
        else -> "fhd:${anime.id}"
    }

    /**
     * Detecta texto aparentemente em inglês (o AniList só oferece descrição em
     * inglês). Critério conservador: palavras-função EN frequentes e ausência de
     * acentos/diacríticos típicos do PT-BR. Usado p/ não exibir/injetar sinopse EN.
     */
    fun looksEnglish(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val t = text.lowercase()
        val hasDiacritic = t.any { it in "áàâãäéèêëíìîïóòôõöúùûüçñ" }
        if (hasDiacritic) return false
        val words = t.replace(Regex("[^a-z ]"), " ").split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 8) return false
        val stop = setOf("the", "a", "an", "and", "of", "to", "in", "is", "are", "was", "were", "his", "her", "their", "he", "she", "with", "for", "from", "who", "one")
        val hits = words.count { it in stop }
        return hits >= 4 && hits.toDouble() / words.size >= 0.12
    }

    private fun ptDescription(raw: String?): String =
        if (raw.isNullOrBlank() || looksEnglish(raw)) "" else raw.trim()

    /**
     * Tenta obter uma sinopse leve da fonte. APIs que já devolvem o texto são
     * preferidas; nas fontes HTML usamos apenas metadados/blocos da própria página.
     * Texto em inglês (ex.: descrição vinda do AniList) é descartado aqui.
     */
    fun description(anime: AnimesFhdSource.AnimeItem): String {
        ptDescription(anime.description).takeIf { it.isNotBlank() }?.let { return it }
        if (anime.sourceId == AnimesFhdSource.name && anime.id > 0) {
            return runCatching {
                AnimesFhdSource.detail(anime.id, 1).description
            }.getOrDefault("").let { ptDescription(it) }
        }
        if (anime.sourceId == AnimeFireSource.name) {
            val hero = AnimeFireSource.heroSynopsis(anime.effectiveUrl)
            ptDescription(hero).takeIf { it.isNotBlank() }?.let { return it }
        }
        return runCatching {
            val allowedHosts = UrlPolicy.hostsForSource(anime.sourceId)
                ?: return@runCatching ""
            val conn = UrlPolicy.openHttpsConnection(
                rawUrl = anime.effectiveUrl,
                allowedHosts = allowedHosts,
                resolveDns = true,
                connectTimeoutMs = 12_000,
                readTimeoutMs = 12_000,
            ) { c ->
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Maou")
            }
            val html = try {
                val code = conn.responseCode
                if (code !in 200..299) return@runCatching ""
                conn.inputStream.use {
                    UrlPolicy.readTextLimited(it, UrlPolicy.MAX_TEXT_RESPONSE_BYTES)
                }
            } finally {
                conn.disconnect()
            }
            val doc = Jsoup.parse(html, anime.effectiveUrl)
            doc.select(
                "meta[name=description], meta[property=og:description], " +
                    ".description, .description-content, .film-description, .anime-description",
            ).asSequence()
                .map { if (it.tagName() == "meta") it.attr("content") else it.text() }
                .map { it.trim() }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
        }.getOrDefault("")
    }

    fun episodes(
        anime: AnimesFhdSource.AnimeItem,
        versionKey: String,
    ): Pair<List<AnimesFhdSource.Version>, List<AnimesFhdSource.EpisodeItem>> = when (anime.sourceId) {
        AnimeFireSource.name -> emptyList<AnimesFhdSource.Version>() to
            AnimeFireSource.episodes(anime.effectiveUrl)
        AnimesDigitalSource.name -> {
            val targetUrl = when {
                versionKey.startsWith("ad:") -> versionKey.removePrefix("ad:")
                else -> anime.effectiveUrl
            }
            AnimesDigitalSource.versionsAndEpisodes(targetUrl)
        }
        else -> AnimesFhdSource.episodes(versionKey.removePrefix("fhd:").toLongOrNull() ?: anime.id)
    }

    fun streamOptions(sourceId: String, episodeId: Long, episodeUrl: String): List<StreamOption> =
        when (sourceId) {
            AnimeFireSource.name -> AnimeFireSource.streamOptions(episodeUrl)
            AnimesDigitalSource.name -> AnimesDigitalSource.streamOptions(episodeUrl)
            else -> AnimesFhdSource.listStreamOptions(episodeId)
        }

    /**
     * Resolve streams na fonte principal e, se ela falhar/ficar sem opções,
     * tenta a AnimesFHD pelo título + número do episódio. Preserva AnimeFire
     * como fonte principal e AnimesFHD como fallback.
     */
    fun streamOptionsWithFallback(
        sourceId: String,
        episodeId: Long,
        episodeUrl: String,
        animeTitle: String,
        episodeNumber: String,
    ): List<StreamOption> {
        val primaryError: Exception? = try {
            val options = streamOptions(sourceId, episodeId, episodeUrl)
            if (options.isNotEmpty()) return options
            AnimesFhdSource.SourceException("$sourceId não retornou fontes de vídeo.")
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            e
        }

        if (sourceId != AnimesFhdSource.name) {
            val fallback = runCatching {
                resolveAnimesFhdFallback(animeTitle, episodeNumber)
            }.getOrNull()
            if (!fallback.isNullOrEmpty()) return fallback
        }
        throw primaryError ?: AnimesFhdSource.SourceException(
            "Nenhuma fonte de vídeo disponível para este episódio agora.",
        )
    }

    /** Busca o anime na AnimesFHD por similaridade de título e o episódio pelo número. */
    private fun resolveAnimesFhdFallback(
        animeTitle: String,
        episodeNumber: String,
    ): List<StreamOption> {
        val title = animeTitle.trim()
        val wanted = episodeNumber.trim().toDoubleOrNull() ?: return emptyList()
        if (title.isBlank()) return emptyList()
        val candidates = runCatching { AnimesFhdSource.search(title) }
            .getOrDefault(emptyList())
        if (candidates.isEmpty()) return emptyList()
        val best = candidates
            .map { candidate ->
                candidate to titleMatchScore(
                    listOf(title),
                    listOf(candidate.title) + candidate.altTitles,
                )
            }
            .maxByOrNull { it.second }
            ?.takeIf { it.second >= 0.55 }
            ?.first
            ?: return emptyList()
        val (_, episodes) = AnimesFhdSource.episodes(best.id)
        val match = episodes.firstOrNull { ep ->
            kotlin.math.abs(ep.number - wanted) < 0.01
        } ?: return emptyList()
        return AnimesFhdSource.listStreamOptions(match.id)
    }
}
