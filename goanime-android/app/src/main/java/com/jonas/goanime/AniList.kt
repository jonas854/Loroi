package com.jonas.goanime

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class AniListAnime(
    val id: Long,
    val title: String,
    val coverUrl: String?,
    val bannerUrl: String?,
    val description: String,
    val score: Int?,
    val year: Int?,
    val genres: List<String>,
    val episodeNumber: Int? = null,
    val sourceUrl: String = "",
    /** Todos os títulos do AniList (english/romaji/native) p/ casar com o catálogo das fontes. */
    val altTitles: List<String> = emptyList(),
) {
    fun toJson() = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("coverUrl", coverUrl ?: "")
        .put("bannerUrl", bannerUrl ?: "")
        .put("description", description)
        .put("score", score ?: 0)
        .put("year", year ?: 0)
        .put("genres", JSONArray(genres))
        .put("episodeNumber", episodeNumber ?: 0)
        .put("sourceUrl", sourceUrl)
        .put("altTitles", JSONArray(altTitles))

    companion object {
        fun fromJson(o: JSONObject) = AniListAnime(
            id = o.optLong("id"),
            title = o.optString("title"),
            coverUrl = o.optString("coverUrl").ifBlank { null },
            bannerUrl = o.optString("bannerUrl").ifBlank { null },
            description = o.optString("description"),
            score = o.optInt("score").takeIf { it > 0 },
            year = o.optInt("year").takeIf { it > 0 },
            genres = o.optJSONArray("genres")?.let { a ->
                List(a.length()) { a.optString(it) }
            }.orEmpty(),
            episodeNumber = o.optInt("episodeNumber").takeIf { it > 0 },
            sourceUrl = o.optString("sourceUrl"),
            altTitles = o.optJSONArray("altTitles")?.let { a ->
                List(a.length()) { a.optString(it) }
            }.orEmpty().filter { it.isNotBlank() },
        )
    }
}

/** AniList expõe gêneros cujo catálogo adulto não é coberto pelas fontes do app. */
internal fun isBlockedAniListGenre(genre: String): Boolean =
    genre.trim().equals("Hentai", ignoreCase = true)

/** Título válido: nunca blank, literal "null", "Anime" genérico nem "Anime <id>". */
internal fun validAnimeTitle(raw: String?): String? {
    val value = raw?.trim() ?: return null
    if (value.isBlank()) return null
    if (value.equals("null", ignoreCase = true)) return null
    if (value.equals("Anime", ignoreCase = true)) return null
    if (Regex("^Anime\\s+\\d+$").matches(value)) return null
    return value
}

/** Último fallback da cadeia: slug da URL formatado como título legível. */
internal fun formatSlugTitle(url: String?): String? {
    val segment = url?.trim()?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: return null
    val decoded = runCatching {
        java.net.URLDecoder.decode(segment, "UTF-8")
    }.getOrDefault(segment)
    val formatted = decoded.replace('_', ' ').replace('-', ' ')
        .replace(Regex("\\s+"), " ").trim()
    if (formatted.length < 3 || formatted.none { it.isLetter() }) return null
    if (formatted.equals("null", ignoreCase = true)) return null
    return formatted.replaceFirstChar { it.titlecase() }
}

/** Cadeia oficial de títulos: fonte -> AniList (romaji/english/native) -> slug. */
internal fun displayAnimeTitle(item: AniListAnime): String =
    validAnimeTitle(item.title)
        ?: formatSlugTitle(item.sourceUrl)
        ?: "Anime"

// ---------- Casamento de títulos (resolução AniList -> catálogo das fontes) ----------

private val matchStopwords = setOf(
    "the", "a", "o", "as", "os", "um", "uma", "de", "do", "da", "dos", "das",
    "e", "to", "no", "na", "ni", "wa", "ga",
)

/** Tokens normalizados (minoúsculos, sem acento/pontuação, sem stopwords). */
internal fun titleMatchTokens(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    val decomposed = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
    val plain = decomposed.replace(Regex("\\p{M}+"), "").lowercase()
    return plain.replace(Regex("[^a-z0-9]+"), " ")
        .split(' ')
        .filter { it.length >= 2 && it !in matchStopwords }
}

/**
 * Similaridade 0..1 entre os títulos consultados e os títulos do candidato:
 * contenção de frase normalizada vale >= 0.85; senão, Jaccard dos tokens.
 * Ex.: "Overflow" x "Overlord" = 0; "Lady Blue" x "Blue Lock" = 0,33.
 */
internal fun titleMatchScore(queryTitles: List<String>, candidateTitles: List<String>): Double {
    if (queryTitles.isEmpty() || candidateTitles.isEmpty()) return 0.0
    var best = 0.0
    val queryData = queryTitles.map { titleMatchTokens(it) }.filter { it.isNotEmpty() }
    val candData = candidateTitles.map { titleMatchTokens(it) }.filter { it.isNotEmpty() }
    if (queryData.isEmpty() || candData.isEmpty()) return 0.0
    for (q in queryData) {
        val qSet = q.toSet()
        val qPhrase = q.joinToString(" ")
        for (c in candData) {
            val cSet = c.toSet()
            val cPhrase = c.joinToString(" ")
            val inter = qSet.intersect(cSet).size
            val union = qSet.union(cSet).size
            var score = if (union == 0) 0.0 else inter.toDouble() / union
            if (qPhrase == cPhrase || (minOf(qSet.size, cSet.size) >= 2 &&
                    (qPhrase.contains(cPhrase) || cPhrase.contains(qPhrase)))
            ) {
                score = maxOf(score, 0.85)
            }
            if (score > best) best = score
        }
    }
    return best
}

data class AniListHome(
    val trending: List<AniListAnime>,
    val recentEpisodes: List<AniListAnime>,
    val recentAdded: List<AniListAnime>,
    val genres: List<String>,
    val savedAtEpochMs: Long,
) {
    val all: List<AniListAnime> get() = (trending + recentEpisodes + recentAdded).distinctBy { it.id }
}

object AniListClient {
    private const val endpoint = "https://graphql.anilist.co/"

    suspend fun loadHome(): AniListHome = coroutineScope {
        val now = (System.currentTimeMillis() / 1000).toInt()
        val trendingDeferred = async(Dispatchers.IO) {
            queryMedia(
                """
                query(${"$"}page:Int){ Page(page:${"$"}page,perPage:18){ media(sort:TRENDING_DESC,type:ANIME){ ${mediaFields()} } } }
                """.trimIndent(), JSONObject().put("page", 1),
            )
        }
        val recentAddedDeferred = async(Dispatchers.IO) {
            queryMedia(
                """
                query(${"$"}page:Int){ Page(page:${"$"}page,perPage:18){ media(sort:START_DATE_DESC,type:ANIME,status:RELEASING){ ${mediaFields()} } } }
                """.trimIndent(), JSONObject().put("page", 1),
            )
        }
        val recentEpisodesDeferred = async(Dispatchers.IO) {
            runCatching { queryRecentEpisodes(now) }.getOrDefault(emptyList())
        }
        val genresDeferred = async(Dispatchers.IO) {
            runCatching { queryGenres() }.getOrDefault(emptyList())
        }
        val trending = trendingDeferred.await()
        val recentAdded = recentAddedDeferred.await()
        val recentEpisodes = recentEpisodesDeferred.await()
        val genres = genresDeferred.await()
        AniListHome(
            trending = trending,
            recentEpisodes = recentEpisodes.ifEmpty { recentAdded },
            recentAdded = recentAdded,
            genres = genres.ifEmpty {
                (trending + recentAdded).flatMap { it.genres }.distinct()
            }.distinct().take(18),
            savedAtEpochMs = System.currentTimeMillis(),
        )
    }

    fun searchByGenre(genre: String): List<AniListAnime> {
        if (isBlockedAniListGenre(genre)) return emptyList()
        return queryMedia(
            """
            query(${"$"}genre:String){ Page(perPage:18){ media(sort:TRENDING_DESC,type:ANIME,genre:${"$"}genre){ ${mediaFields()} } } }
            """.trimIndent(), JSONObject().put("genre", genre),
        )
    }

    private fun mediaFields() =
        "id title{romaji english native} coverImage{extraLarge large} bannerImage " +
            "description(asHtml:false) averageScore seasonYear genres format status"

    private fun queryGenres(): List<String> {
        val root = post("query { GenreCollection }")
        val arr = root.getJSONObject("data").getJSONArray("GenreCollection")
        return List(arr.length()) { arr.optString(it) }
            .filter { it.isNotBlank() && !isBlockedAniListGenre(it) }
    }

    private fun queryRecentEpisodes(now: Int): List<AniListAnime> {
        val query = """
            query(${"$"}now:Int){ Page(perPage:18){ airingSchedules(sort:TIME_DESC,airingAt_lesser:${"$"}now){ episode media{ ${mediaFields()} } } } }
        """.trimIndent()
        val root = post(query, JSONObject().put("now", now))
        val arr = root.getJSONObject("data").getJSONObject("Page").getJSONArray("airingSchedules")
        val out = mutableListOf<AniListAnime>()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val media = item.optJSONObject("media") ?: continue
            out += parseMedia(media).copy(episodeNumber = item.optInt("episode").takeIf { it > 0 })
        }
        return out
    }

    private fun queryMedia(query: String, variables: JSONObject): List<AniListAnime> {
        val root = post(query, variables)
        val arr = root.getJSONObject("data").getJSONObject("Page").getJSONArray("media")
        return List(arr.length()) { i -> parseMedia(arr.getJSONObject(i)) }
    }

    private fun JSONObject.cleanString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key).trim()
        return value.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }

    private fun parseMedia(m: JSONObject): AniListAnime {
        val titles = m.optJSONObject("title")
        val allTitles = listOf("english", "romaji", "native")
            .mapNotNull { titles?.cleanString(it) }
            .mapNotNull { validAnimeTitle(it) }
            .distinct()
        val title = allTitles.firstOrNull() ?: "Anime ${m.optLong("id")}"
        val covers = m.optJSONObject("coverImage")
        val genresArr = m.optJSONArray("genres")
        val genres = genresArr?.let { a ->
            List(a.length()) { a.optString(it) }
        }.orEmpty().filter { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        val description = (m.cleanString("description") ?: "")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return AniListAnime(
            id = m.optLong("id"),
            title = title,
            coverUrl = covers?.cleanString("extraLarge")
                ?: covers?.cleanString("large"),
            bannerUrl = m.cleanString("bannerImage"),
            description = description,
            score = if (m.has("averageScore") && !m.isNull("averageScore")) {
                m.optInt("averageScore").takeIf { it > 0 }
            } else null,
            year = if (m.has("seasonYear") && !m.isNull("seasonYear")) {
                m.optInt("seasonYear").takeIf { it > 0 }
            } else null,
            genres = genres,
            sourceUrl = "https://anilist.co/anime/${m.optLong("id")}",
            altTitles = allTitles,
        )
    }

    private fun post(queryText: String, variables: JSONObject? = null): JSONObject {
        var lastError: Exception? = null
        repeat(2) {
            try {
                val url = UrlPolicy.requireAllowedHttps(
                    endpoint,
                    allowedHosts = UrlPolicy.ANILIST_HOSTS,
                    resolveDns = true,
                )
                val conn = url.openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 6_000
                    conn.readTimeout = 9_000
                    conn.instanceFollowRedirects = false
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.setRequestProperty("Accept", "application/json")
                    conn.setRequestProperty("User-Agent", "Maou/1.0.21 Android")
                    val body = JSONObject().put("query", queryText)
                    if (variables != null) body.put("variables", variables)
                    conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    if (code in 300..399) throw IOException("AniList redirecionamento inesperado")
                    val text = if (code in 200..299) {
                        conn.inputStream.use {
                            UrlPolicy.readTextLimited(it, UrlPolicy.MAX_TEXT_RESPONSE_BYTES)
                        }
                    } else {
                        conn.errorStream?.use {
                            runCatching {
                                UrlPolicy.readTextLimited(it, 64 * 1024)
                            }.getOrDefault("")
                        }.orEmpty()
                    }
                    if (code !in 200..299) throw IOException("AniList HTTP $code")
                    return JSONObject(text)
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                if (e is InterruptedException) throw e
                lastError = e
            }
        }
        throw IOException("AniList indisponível: ${lastError?.message ?: "erro de rede"}", lastError)
    }
}
