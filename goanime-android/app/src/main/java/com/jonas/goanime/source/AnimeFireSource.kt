package com.jonas.goanime.source

import com.jonas.goanime.UrlPolicy
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Porte do cliente Go `providers/animefire` (api.go/client.go):
 * API JSON em api.animefire.one, streams HLS por trilha de áudio com
 * probe do manifesto (#EXTM3U) antes de oferecer a opção.
 * Headers: Origin/Referer da siteBase + UA Firefox compartilhado.
 */
object AnimeFireSource {
    const val name = "AnimeFire"
    private const val apiBase = "https://api.animefire.one"
    private const val siteBase = "https://animefire.one"
    private const val userAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:109.0) Gecko/20100101 Firefox/121.0"
    private const val acceptLanguage = "pt-BR,pt;q=0.8,en-US;q=0.5,en;q=0.3"

    fun search(query: String): List<AnimesFhdSource.AnimeItem> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val obj = getJson("$apiBase/animes/pesquisar?q=$q&v=3")
        val arr = obj.optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                parseItem(arr.getJSONObject(i))?.let(::add)
            }
        }
    }

    /**
     * Feed de lançamentos: "Novos episódios" ordena por último episódio
     * publicado e "Recém adicionados" por data de lançamento mais nova.
     */
    data class ReleaseFeed(
        val recentEpisodes: List<AnimesFhdSource.AnimeItem>,
        val recentAdded: List<AnimesFhdSource.AnimeItem>,
    )

    fun releaseFeed(): ReleaseFeed {
        val obj = getJson("$apiBase/animes/lancamentos")
        val arr = obj.optJSONObject("data")?.optJSONArray("animes")
            ?: return ReleaseFeed(emptyList(), emptyList())
        data class Release(
            val item: AnimesFhdSource.AnimeItem,
            val publishedAt: String,
            val lastEpisodeAt: String,
        )
        val releases = buildList {
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                val item = parseItem(a) ?: continue
                add(
                    Release(
                        item = item,
                        publishedAt = a.optString("published_at"),
                        lastEpisodeAt = a.optString("last_episode_at"),
                    ),
                )
            }
        }
        return ReleaseFeed(
            recentEpisodes = releases
                .sortedWith(
                    compareByDescending<Release> { it.lastEpisodeAt }
                        .thenByDescending { it.publishedAt },
                )
                .take(30)
                .map { it.item },
            recentAdded = releases
                .sortedWith(
                    compareByDescending<Release> { it.publishedAt }
                        .thenByDescending { it.lastEpisodeAt },
                )
                .take(30)
                .map { it.item },
        )
    }

    private fun parseItem(a: JSONObject): AnimesFhdSource.AnimeItem? {
        val id = a.optString("id")
        if (id.isBlank()) return null
        val titles = a.optJSONObject("titles")
        fun cleanCandidate(raw: String?): String? {
            val v = raw?.trim() ?: return null
            return v.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        }
        val allTitles = mutableListOf<String>()
        titles?.let { t ->
            for (k in listOf("BR", "US", "JP")) {
                cleanCandidate(t.optString(k))?.let { v -> if (v !in allTitles) allTitles += v }
            }
            for (k in t.keys()) {
                cleanCandidate(t.optString(k))?.let { v -> if (v !in allTitles) allTitles += v }
            }
        }
        val title = allTitles.firstOrNull() ?: return null
        val yearStr = a.optString("published_at").substringBefore("-")
        val audios = a.optString("audio").split("&").map { it.trim().lowercase() }
            .filter { it == "dublado" || it == "legendado" }
        return AnimesFhdSource.AnimeItem(
            id = 0,
            title = title,
            coverUrl = a.optString("poster_src").ifBlank { null },
            category = "",
            year = yearStr.toIntOrNull() ?: 0,
            audios = audios,
            description = a.optString("description").ifBlank {
                a.optString("synopsis")
            }.trim(),
            sourceId = name,
            animeUrl = "$siteBase/anime/$id",
            altTitles = allTitles,
        )
    }

    /**
     * Sinopse PT-BR do endpoint do anime (`data.hero.synopsis`). A busca não devolve
     * descrição — é aqui que ela mora. Devolve "" se ausente/vazia.
     */
    fun heroSynopsis(animeUrl: String): String {
        val id = idFromUrl(animeUrl)
        if (id.isBlank()) return ""
        return runCatching {
            val obj = getJson("$apiBase/anime/${URLEncoder.encode(id, "UTF-8")}?v=3")
            obj.optJSONObject("data")?.optJSONObject("hero")?.optString("synopsis")?.trim().orEmpty()
        }.getOrDefault("")
    }

    fun episodes(animeUrl: String): List<AnimesFhdSource.EpisodeItem> {
        val id = idFromUrl(animeUrl)
        if (id.isBlank()) throw AnimesFhdSource.SourceException("AnimeFire: anime sem id.")
        val obj = getJson("$apiBase/anime/${URLEncoder.encode(id, "UTF-8")}&v=3".replace("&v=", "?v="))
        val data = obj.optJSONObject("data") ?: throw AnimesFhdSource.SourceException("AnimeFire: resposta sem dados.")
        val arr = data.optJSONArray("episodes") ?: return emptyList()
        // first_episode_number por temporada -> número na ordem da série inteira.
        val firstBySeason = mutableMapOf<Int, Int>()
        data.optJSONArray("seasons")?.let { ss ->
            for (i in 0 until ss.length()) {
                val s = ss.getJSONObject(i)
                val first = s.optInt("first_episode_number")
                if (first > 0) firstBySeason[s.optInt("number")] = first
            }
        }
        val seasons = mutableListOf<Int>()
        val numbers = mutableListOf<Int>()
        val raw = mutableListOf<Triple<String, String, Int>>() // id, title, season
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            val eid = e.optString("id")
            if (eid.isBlank()) continue
            raw += Triple(eid, e.optString("title"), e.optInt("season"))
            seasons += e.optInt("season")
            numbers += e.optInt("number")
        }
        val global = numbers.mapIndexed { idx, n ->
            val f = firstBySeason[seasons[idx]]
            if (f != null) f + n - 1 else n
        }
        val unique = global.toSet().size == global.size
        return raw.mapIndexed { idx, (eid, title, _) ->
            val num = if (unique) global[idx] else idx + 1
            AnimesFhdSource.EpisodeItem(
                id = 0,
                number = num.toDouble(),
                title = title,
                aired = "",
                sourceId = name,
                episodeUrl = "$siteBase/episode/$eid",
                animeUrl = "$siteBase/anime/$id",
            )
        }
    }

    fun streamOptions(episodeUrl: String): List<StreamOption> {
        val id = idFromUrl(episodeUrl)
        if (id.isBlank()) throw AnimesFhdSource.SourceException("AnimeFire: episódio sem id.")
        val obj = getJson("$apiBase/episode/${URLEncoder.encode(id, "UTF-8")}?v=3")
        val data = obj.optJSONObject("data") ?: throw AnimesFhdSource.SourceException("AnimeFire: episódio sem streams.")
        val streams = data.optJSONArray("streams") ?: JSONArrayEmpty
        val tracks = mutableListOf<JSONObject>()
        for (i in 0 until streams.length()) {
            val s = streams.getJSONObject(i)
            if (s.optBoolean("is_offline")) continue
            if (s.optString("url").isBlank()) continue
            tracks += s
        }
        // Dublado primeiro (mesma preferência do Go para o público BR).
        val ordered = tracks.filter { it.optString("audio").equals("dublado", true) } +
            tracks.filterNot { it.optString("audio").equals("dublado", true) }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(
            ordered.size.coerceIn(1, 4),
        )
        val probeResults = try {
            ordered.map { s ->
                pool.submit<ProbeOutcome> {
                    val rawUrl = s.optString("url")
                    val audio = s.optString("audio").lowercase()
                    val label = when (audio) {
                        "dublado" -> "Dublado"
                        "legendado" -> "Legendado"
                        else -> audio.ifBlank { "Áudio" }
                    }
                    fun fallbackOption(checkedUrl: String) = StreamOption(
                        sourceId = name, sourceLabel = label, mediaKind = "HLS",
                        url = checkedUrl, referer = "$siteBase/", userAgent = userAgent,
                        origin = siteBase, audioLang = if (audio == "dublado") "por" else "",
                        isHls = true,
                    )
                    var checkedUrl: String? = null
                    try {
                        val checked = UrlPolicy.requireAllowedHttps(
                            rawUrl,
                            allowedHosts = null,
                            resolveDns = true,
                        ).toString()
                        checkedUrl = checked
                        val playlist = fetchText(
                            checked,
                            siteBase,
                            extra = mapOf("Accept" to "*/*"),
                            timeoutMs = 8_000,
                        )
                        if (!playlist.trimStart().startsWith("#EXTM3U")) {
                            return@submit ProbeOutcome(
                                emptyList(),
                                null,
                                AnimesFhdSource.SourceException("a playlist da trilha $audio não respondeu"),
                            )
                        }
                        val variants = parseVariants(playlist, checked)
                        val options = if (variants.isEmpty()) {
                            listOf(fallbackOption(checked))
                        } else {
                            variants.map { v ->
                                StreamOption(
                                    sourceId = name, sourceLabel = label, mediaKind = "HLS",
                                    url = v.second, referer = "$siteBase/", userAgent = userAgent,
                                    origin = siteBase, audioLang = if (audio == "dublado") "por" else "",
                                    width = v.first.first, height = v.first.second, isHls = false,
                                )
                            }
                        }
                        ProbeOutcome(options, null, null)
                    } catch (e: Exception) {
                        if (e is InterruptedException) throw e
                        val fallback = checkedUrl
                            ?.takeIf { isTransientProbeFailure(e) }
                            ?.let { fallbackOption(it) }
                        ProbeOutcome(emptyList(), fallback, e)
                    }
                }
            }.map { it.get() }
        } finally {
            pool.shutdown()
        }
        val out = mutableListOf<StreamOption>()
        var lastErr: Exception? = null
        var fallback: StreamOption? = null
        probeResults.forEach { result ->
            out += result.options
            if (result.error != null) lastErr = result.error
            if (fallback == null && result.fallback != null) fallback = result.fallback
        }
        if (out.isEmpty()) {
            if (fallback != null) return listOf(fallback)
            throw AnimesFhdSource.SourceException(
                "AnimeFire: este episódio está indisponível (sem arquivo no servidor)." +
                    (lastErr?.message?.let { " $it" } ?: ""),
            )
        }
        return out
    }

    private data class ProbeOutcome(
        val options: List<StreamOption>,
        val fallback: StreamOption?,
        val error: Exception?,
    )

    /**
     * Falha transitória do probe: erro de rede/timeout ou HTTP 5xx. Erros de
     * conteúdo (404/410, 4xx em geral) e respostas não-HLS não geram fallback.
     */
    private fun isTransientProbeFailure(e: Exception): Boolean {
        if (e !is IOException) return false
        val msg = e.message.orEmpty()
        if (!msg.startsWith("HTTP ")) return true
        val code = msg.removePrefix("HTTP ").substringBefore(' ').toIntOrNull() ?: return false
        return code in 500..599
    }

    internal fun parseVariants(playlist: String, baseUrl: String): List<Pair<Pair<Int, Int>, String>> {
        val lines = playlist.lines()
        val out = mutableListOf<Pair<Pair<Int, Int>, String>>()
        val resRe = Regex("""RESOLUTION=(\d+)x(\d+)""")
        for (i in lines.indices) {
            val m = resRe.find(lines[i]) ?: continue
            val uri = lines.getOrNull(i + 1)?.trim().orEmpty()
            if (uri.isEmpty() || uri.startsWith("#")) continue
            val w = m.groupValues[1].toIntOrNull() ?: continue
            val h = m.groupValues[2].toIntOrNull() ?: continue
            val resolved = URL(URL(baseUrl), uri).toString()
            if (!UrlPolicy.isAllowedHttps(resolved, resolveDns = false)) continue
            out += (w to h) to resolved
        }
        return out
    }

    private val JSONArrayEmpty = org.json.JSONArray()

    private fun idFromUrl(raw: String): String =
        raw.trim().trimEnd('/').substringAfterLast('/')

    private fun getJson(target: String): JSONObject {
        var attempt = 0
        while (true) {
            try {
                val body = fetchText(
                    target,
                    siteBase,
                    jsonHeaders = true,
                    allowedHosts = UrlPolicy.ANIME_FIRE_HOSTS,
                )
                return try {
                    JSONObject(body)
                } catch (e: Exception) {
                    throw AnimesFhdSource.SourceException(
                        "A AnimeFire não respondeu com dados (API pode ter mudado de endereço).",
                    )
                }
            } catch (e: IOException) {
                val msg = e.message.orEmpty()
                if (msg.startsWith("HTTP 404")) {
                    throw AnimesFhdSource.SourceException("Anime não encontrado na AnimeFire (HTTP 404).")
                }
                if (msg.startsWith("HTTP 403") || msg.startsWith("HTTP 429")) {
                    throw AnimesFhdSource.SourceException("AnimeFire recusou a requisição temporariamente ($msg).")
                }
                if (attempt >= 2) {
                    val detail = if (msg.startsWith("HTTP ")) " ($msg)" else ""
                    throw AnimesFhdSource.SourceException("Sem conexão com a AnimeFire$detail. Verifique a internet e tente de novo.")
                }
                attempt++
                Thread.sleep(150)
            }
        }
    }

    internal fun fetchText(
        target: String,
        referer: String,
        jsonHeaders: Boolean = false,
        extra: Map<String, String> = emptyMap(),
        timeoutMs: Int = 12_000,
        allowedHosts: Set<String>? = null,
    ): String {
        val conn = UrlPolicy.openHttpsConnection(
            rawUrl = target,
            allowedHosts = allowedHosts,
            resolveDns = true,
            connectTimeoutMs = timeoutMs,
            readTimeoutMs = timeoutMs,
        ) { conn ->
            conn.setRequestProperty("User-Agent", userAgent)
            conn.setRequestProperty("Accept-Language", acceptLanguage)
            conn.setRequestProperty("Referer", referer)
            conn.setRequestProperty("Origin", siteBase)
            if (jsonHeaders) conn.setRequestProperty("Accept", "application/json")
            extra.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code em ${runCatching { URL(target).host }.getOrNull()}")
            }
            return conn.inputStream.use {
                UrlPolicy.readTextLimited(it, UrlPolicy.MAX_TEXT_RESPONSE_BYTES)
            }
        } finally {
            conn.disconnect()
        }
    }
}
