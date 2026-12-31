package com.jonas.goanime.source

import android.util.Base64
import com.jonas.goanime.UrlPolicy
import org.jsoup.Jsoup
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

/**
 * Porte (busca/episódios/player 1) do cliente Go `providers/animesdigital`:
 * WordPress HTML via Jsoup, player `api.anivideo.net` (/cdn/ ou videohls.php),
 * probe da playlist e Referer do host de vídeo propagado ao player externo.
 * Player 2 (Blogger) NÃO portado: sem arquivo no player 1, a fonte falha
 * com mensagem clara em vez de fingir que toca.
 */
object AnimesDigitalSource {
    const val name = "AnimesDigital"
    const val base = "https://animesdigital.org"
    private const val userAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:109.0) Gecko/20100101 Firefox/121.0"
    private const val acceptLanguage = "pt-BR,pt;q=0.8,en-US;q=0.5,en;q=0.3"
    const val playerReferer = "https://api.anivideo.net/"

    private val dubbedSuffix = Regex("""(?i)\s*(?:[-–—]\s*)?dublado\s*$""")
    private val episodeNum = Regex("""(?i)(?:epis[oó]dio|ep\.?)\D*(\d+(?:\.\d+)?)""")
    private val pageNum = Regex("""/page/(\d+)/?""")
    private val playerFile = Regex("""\bfile\s*:\s*"([^"]+)"""")

    data class Variants(val subtitled: String, val dubbed: String)

    fun parseVariants(rawUrl: String): Variants {
        val (clean, fragment) = rawUrl.split("#", limit = 2).let {
            it[0] to (it.getOrNull(1) ?: "")
        }
        var dubEncoded = ""
        var dubbedOnly = false
        if (fragment.isNotEmpty()) {
            fragment.split("&").forEach { pair ->
                val (k, v) = pair.split("=", limit = 2).let { it[0] to (it.getOrNull(1) ?: "") }
                when (URLDecoder(k)) {
                    "goanime-dub" -> dubEncoded = URLDecoder(v)
                    "goanime-dublado-only" -> dubbedOnly = URLDecoder(v) == "1"
                }
            }
        }
        if (dubbedOnly) return Variants("", clean)
        if (dubEncoded.isNotEmpty()) {
            val decoded = runCatching {
                val padded = dubEncoded + "=".repeat((4 - dubEncoded.length % 4) % 4)
                String(Base64.decode(padded, Base64.URL_SAFE), Charsets.UTF_8)
            }.getOrNull()
            if (decoded != null) return Variants(clean, decoded)
        }
        return if (isDubbed(clean, "")) Variants("", clean) else Variants(clean, "")
    }

    private fun URLDecoder(s: String): String =
        runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun mergeVariantUrls(subtitled: String, dubbed: String): String {
        if (subtitled.isBlank()) return dubbed
        if (dubbed.isBlank()) return subtitled
        val enc = Base64.encodeToString(dubbed.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP)
            .trimEnd('=')
        return "$subtitled#goanime-dub=${URLEncoder.encode(enc, "UTF-8")}"
    }

    private fun markDubbedOnly(url: String): String = "$url#goanime-dublado-only=1"

    private fun isDubbed(url: String, title: String): Boolean =
        dubbedSuffix.containsMatchIn(title.trim()) || url.lowercase().contains("-dublado")

    fun search(query: String): List<AnimesFhdSource.AnimeItem> {
        val q = query.replace("-", " ").replace("_", " ").split(Regex("\\s+"))
            .filter { it.isNotEmpty() }.joinToString(" ")
        if (q.isEmpty()) return emptyList()
        // Busca paginada no site (/pesquisa/<slug>/page/N/): a série pode estar além da 1ª página.
        val searchSlug = URLEncoder.encode(q.replace(" ", ""), "UTF-8")
        val docs = mutableListOf(
            Jsoup.parse(fetch("$base/pesquisa/$searchSlug/"), base),
        )
        val maxPage = docs.first().select("a[href]")
            .mapNotNull { pageNum.find(it.absUrl("href"))?.groupValues?.get(1)?.toIntOrNull() }
            .filter { it in 2..10 }.maxOrNull() ?: 1
        for (page in 2..maxPage) {
            val pretty = runCatching {
                fetch("$base/pesquisa/$searchSlug/page/$page/")
            }.getOrNull() ?: continue
            docs += Jsoup.parse(pretty, base)
        }
        data class Group(val title: String, var sub: AnimesFhdSource.AnimeItem?, var dub: AnimesFhdSource.AnimeItem?)
        val groups = LinkedHashMap<String, Group>()
        val seenUrls = mutableSetOf<String>()
        for (a in docs.flatMap { it.select("a[href]") }) {
            val hrefAbs = a.absUrl("href")
            if (!hrefAbs.contains("/anime/") || hrefAbs.isBlank()) continue
            if (!UrlPolicy.isAllowedHttps(hrefAbs, UrlPolicy.ANIMES_DIGITAL_HOSTS, resolveDns = false)) continue
            if (!seenUrls.add(hrefAbs)) continue
            var title = a.selectFirst(".title_anime")?.text()?.trim().orEmpty()
            if (title.isEmpty()) {
                title = a.attr("title").trim()
                    .removePrefix("Assistir ").substringBefore(" Online").trim()
            }
            if (title.isEmpty()) continue
            val img = a.selectFirst("img")
            val cover = listOf("src", "data-src", "data-lazy-src")
                .firstNotNullOfOrNull { img?.attr(it)?.takeIf { v -> v.isNotBlank() } }
                ?.let { raw ->
                    runCatching {
                        UrlPolicy.requireAllowedHttps(
                            URL(URL(base), raw).toString(),
                            resolveDns = false,
                        ).toString()
                    }.getOrNull()
                }
            val anime = AnimesFhdSource.AnimeItem(
                id = 0, title = title, coverUrl = cover, category = "", year = 0, audios = emptyList(),
                sourceId = name, animeUrl = hrefAbs,
            )
            val baseTitle = title.replace(dubbedSuffix, "").trim()
            val key = baseTitle.lowercase().split(Regex("\\s+")).joinToString(" ")
            val g = groups.getOrPut(key) { Group(baseTitle, null, null) }
            if (isDubbed(hrefAbs, title)) g.dub = anime else g.sub = anime
        }
        return groups.values.mapNotNull { g ->
            val sub = g.sub
            val dub = g.dub
            when {
                sub != null && dub != null -> sub.copy(
                    title = g.title,
                    animeUrl = mergeVariantUrls(sub.animeUrl, dub.animeUrl),
                    dubUrl = dub.animeUrl,
                )
                sub != null -> sub
                dub != null -> dub.copy(animeUrl = markDubbedOnly(dub.animeUrl))
                else -> null
            }
        }
    }

    fun versionsAndEpisodes(animeUrl: String): Pair<List<AnimesFhdSource.Version>, List<AnimesFhdSource.EpisodeItem>> {
        val variants = parseVariants(animeUrl)
        val versions = mutableListOf<AnimesFhdSource.Version>()
        if (variants.subtitled.isNotBlank()) {
            versions += AnimesFhdSource.Version(0, "Legendado", "Legendado", 1, "ad:${variants.subtitled}")
        }
        if (variants.dubbed.isNotBlank()) {
            versions += AnimesFhdSource.Version(0, "Dublado", "Dublado", 1, "ad:${variants.dubbed}")
        }
        val target = variants.subtitled.ifBlank { variants.dubbed }
        if (target.isBlank()) throw AnimesFhdSource.SourceException("AnimesDigital: anime sem página válida.")
        return versions to episodesOfPage(target)
    }

    private data class FetchedPage(val html: String, val finalUrl: String)

    private fun allowedDigitalUrl(url: String): Boolean =
        UrlPolicy.isAllowedHttps(url, UrlPolicy.ANIMES_DIGITAL_HOSTS, resolveDns = false)

    private fun titleSlug(title: String): String {
        val normalized = Normalizer.normalize(title.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val b = StringBuilder()
        var dash = false
        for (ch in normalized) {
            when {
                ch in 'a'..'z' || ch in '0'..'9' -> {
                    if (dash && b.isNotEmpty()) b.append('-')
                    dash = false
                    b.append(ch)
                }
                Character.getType(ch) == Character.NON_SPACING_MARK.toInt() -> Unit
                else -> dash = true
            }
        }
        return b.toString()
    }

    fun episodesOfPage(targetUrl: String): List<AnimesFhdSource.EpisodeItem> {
        fun parsePage(html: String): List<Pair<Double, String>> {
            val doc = Jsoup.parse(html, base)
            val seen = mutableSetOf<String>()
            val out = mutableListOf<Pair<Double, String>>()
            for (a in doc.select("a[href]")) {
                val href = a.absUrl("href")
                if (!href.contains("/video/")) continue
                if (!UrlPolicy.isAllowedHttps(href, UrlPolicy.ANIMES_DIGITAL_HOSTS, resolveDns = false)) continue
                if (!seen.add(href)) continue
                // O número vem do título do card (title_anime/alt/title do img),
                // não do texto do link — ex.: "Naruto Clássico OVA Episódio 227".
                val text = listOf(
                    a.selectFirst(".title_anime")?.text().orEmpty(),
                    a.selectFirst("img")?.attr("title").orEmpty(),
                    a.selectFirst("img")?.attr("alt").orEmpty(),
                    a.text(),
                ).joinToString(" ").replace(Regex("\\s+"), " ")
                val m = episodeNum.find(text) ?: continue
                val value = m.groupValues[1].toDoubleOrNull() ?: continue
                out += value to href
            }
            return out
        }
        fun pageInfo(html: String): Pair<Int, String?> {
            val doc = Jsoup.parse(html, base)
            var max = 1
            var root: String? = null
            for (a in doc.select("a[href]")) {
                val href = a.absUrl("href")
                val m = pageNum.find(href) ?: continue
                val p = m.groupValues[1].toIntOrNull() ?: continue
                if (p !in 1..200) continue
                if (p > max) max = p
                if (root == null) root = pageNum.replace(href, "/").trimEnd('/')
            }
            return max to root
        }
        fun oldSlugRoot(first: FetchedPage, root: String): String {
            val doc = Jsoup.parse(first.html, base)
            val slug = titleSlug(doc.selectFirst("h1")?.text().orEmpty())
            if (slug.isBlank()) return root
            val candidate = "$base/anime/a/$slug"
            if (!allowedDigitalUrl(candidate)) return root
            val page = runCatching { fetchPage(candidate) }.getOrNull() ?: return root
            if (page.finalUrl.trimEnd('/') != first.finalUrl.trimEnd('/')) return root
            return candidate
        }
        fun paginationFormat(first: FetchedPage, root: String, listed: List<String>): (Int) -> String {
            val pretty: (String) -> (Int) -> String = { r -> { page -> "$r/page/$page/" } }
            val prettyProbe = "$root/page/2/"
            if (allowedDigitalUrl(prettyProbe) &&
                runCatching { fetch(prettyProbe) }.isSuccess
            ) {
                return pretty(root)
            }
            val listedSet = listed.toSet()
            val finalBase = first.finalUrl.trimEnd('/')
            if (finalBase.isNotBlank() && !finalBase.contains('?')) {
                val queryProbe = "$finalBase?paged=2"
                if (allowedDigitalUrl(queryProbe)) {
                    val more = runCatching { fetch(queryProbe) }
                        .getOrNull()
                        ?.let(::parsePage)
                        .orEmpty()
                    if (more.any { it.second !in listedSet }) {
                        return { page -> "$finalBase?paged=$page" }
                    }
                }
            }
            return pretty(oldSlugRoot(first, root))
        }
        val first = fetchPage(targetUrl)
        val byUrl = LinkedHashMap<String, Pair<Double, String>>()
        parsePage(first.html).forEach { byUrl[it.second] = it }
        val (maxPage, pageRoot) = pageInfo(first.html)
        if (maxPage > 1) {
            val root = pageRoot?.takeIf { allowedDigitalUrl(it) } ?: targetUrl.trimEnd('/')
            val pageUrl = paginationFormat(first, root, byUrl.values.map { it.second })
            for (page in 2..minOf(maxPage, 25)) {
                val url = pageUrl(page)
                if (!allowedDigitalUrl(url)) continue
                val pageEps = runCatching { fetch(url) }
                    .getOrNull()
                    ?.let(::parsePage)
                    .orEmpty()
                val fresh = pageEps.filter { it.second !in byUrl }
                if (fresh.isEmpty()) break
                fresh.forEach { byUrl[it.second] = it }
            }
        }
        if (byUrl.isEmpty()) {
            throw AnimesFhdSource.SourceException("AnimesDigital: nenhum episódio encontrado nesta página.")
        }
        return byUrl.values.sortedBy { it.first }.map { (num, url) ->
            AnimesFhdSource.EpisodeItem(
                id = 0, number = num, title = "", aired = "",
                sourceId = name, episodeUrl = url, animeUrl = targetUrl,
            )
        }
    }

    fun streamOptions(episodeUrl: String): List<StreamOption> {
        val doc = Jsoup.parse(fetch(episodeUrl), base)
        var playerOne: String? = null
        var cdnPlayer: String? = null
        var alternate: String? = null
        val iframes = doc.select("iframe.metaframe.rptss, iframe.rptss.metaframe")
            .ifEmpty { doc.select("iframe") }
        for (f in iframes) {
            val src = f.absUrl("src")
            if (src.isBlank()) continue
            val u = runCatching {
                UrlPolicy.requireAllowedHttps(src, resolveDns = false)
            }.getOrNull() ?: continue
            when {
                u.host.equals("api.anivideo.net", true) && u.path.contains("videohls.php") -> {
                    val d = u.query?.split("&")?.firstOrNull { it.startsWith("d=") }
                        ?.substring(2)?.let { java.net.URLDecoder.decode(it, "UTF-8") }
                    if (!d.isNullOrBlank() && playerOne == null) {
                        playerOne = runCatching {
                            UrlPolicy.requireAllowedHttps(d, resolveDns = false).toString()
                        }.getOrNull()
                    }
                }
                u.host.equals("api.anivideo.net", true) && u.path.startsWith("/cdn/") -> {
                    if (cdnPlayer == null) cdnPlayer = src
                }
                alternate == null -> alternate = src
            }
        }
        var playlist = playerOne
        var playlistError: String? = null
        if (playlist == null && cdnPlayer != null) {
            try {
                val page = fetch(
                    cdnPlayer,
                    referer = episodeUrl,
                    extra = mapOf(
                        "Sec-Fetch-Dest" to "iframe",
                        "Sec-Fetch-Mode" to "navigate",
                        "Sec-Fetch-Site" to "cross-site",
                    ),
                    allowedHosts = UrlPolicy.ANIMES_DIGITAL_PLAYER_HOSTS,
                )
                val file = playerFile.findAll(page).asSequence()
                    .mapNotNull { m ->
                        m.groupValues.getOrNull(1)?.trim()?.replace("\\/", "/")
                    }
                    .mapNotNull { raw ->
                        runCatching {
                            val checked = UrlPolicy.requireAllowedHttps(
                                raw,
                                allowedHosts = null,
                                resolveDns = true,
                            ).toString()
                            if (isPlaylistPath(checked)) checked else null
                        }.getOrNull()
                    }
                    .firstOrNull()
                if (file != null) {
                    playlist = file
                } else {
                    playlistError = "a página do player 1 não informou a playlist"
                }
            } catch (e: Exception) {
                playlistError = e.message
            }
        }
        if (playlist == null) {
            throw AnimesFhdSource.SourceException(
                "AnimesDigital: player 1 indisponível para este episódio" +
                    (if (alternate != null) " (player 2/Blogger ainda não é suportado no app)" else "") +
                    (playlistError?.let { " — $it" } ?: ""),
            )
        }
        // Probe: playlist precisa responder #EXTM3U (com Referer do host de vídeo).
        val text = try {
            fetch(playlist, referer = playerReferer, allowedHosts = null)
        } catch (e: Exception) {
            throw AnimesFhdSource.SourceException(
                "AnimesDigital: o servidor de vídeo não respondeu para este episódio. " +
                    "Tente outro episódio ou outra fonte.",
            )
        }
        if (!text.trimStart().startsWith("#EXTM3U")) {
            throw AnimesFhdSource.SourceException("AnimesDigital: o link do vídeo não é uma playlist válida (expirado?).")
        }
        try {
            probeFirstSegment(playlist, text)
        } catch (e: Exception) {
            if (e is InterruptedException) throw e
            throw AnimesFhdSource.SourceException(
                "AnimesDigital: o servidor de vídeo não respondeu para este episódio. " +
                    "Tente outro episódio ou outra fonte.",
            )
        }
        val variants = AnimeFireSource.parseVariants(text, playlist)
        return if (variants.isEmpty()) {
            listOf(
                StreamOption(
                    sourceId = name, sourceLabel = "Player 1", mediaKind = "HLS",
                    url = playlist, referer = playerReferer, userAgent = userAgent, isHls = true,
                ),
            )
        } else {
            variants.map { (dims, uri) ->
                StreamOption(
                    sourceId = name, sourceLabel = "Player 1", mediaKind = "HLS",
                    url = uri, referer = playerReferer, userAgent = userAgent,
                    width = dims.first, height = dims.second, isHls = false,
                )
            }
        }
    }

    private fun isPlaylistPath(raw: String): Boolean =
        runCatching { URL(raw).path.lowercase(Locale.ROOT).endsWith(".m3u8") }.getOrDefault(false)

    private fun firstNonCommentUri(playlistUrl: String, playlistText: String): String? {
        for (line in playlistText.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            return URL(URL(playlistUrl), trimmed).toString()
        }
        return null
    }

    private fun probeFirstSegment(playlistUrl: String, playlistText: String) {
        var candidate = firstNonCommentUri(playlistUrl, playlistText)
            ?: throw IOException("playlist sem vídeo")
        if (isPlaylistPath(candidate)) {
            val variantUrl = UrlPolicy.requireAllowedHttps(
                candidate,
                allowedHosts = null,
                resolveDns = true,
            ).toString()
            val variantText = fetch(variantUrl, referer = playerReferer, allowedHosts = null)
            candidate = firstNonCommentUri(variantUrl, variantText)
                ?: throw IOException("variant sem vídeo")
        }
        val segmentUrl = UrlPolicy.requireAllowedHttps(
            candidate,
            allowedHosts = null,
            resolveDns = true,
        ).toString()
        val conn = UrlPolicy.openHttpsConnection(
            rawUrl = segmentUrl,
            allowedHosts = null,
            resolveDns = true,
            connectTimeoutMs = 8_000,
            readTimeoutMs = 8_000,
        ) { conn ->
            conn.setRequestProperty("User-Agent", userAgent)
            conn.setRequestProperty("Accept-Language", acceptLanguage)
            conn.setRequestProperty("Referer", playerReferer)
            conn.setRequestProperty("Accept", "*/*")
            conn.setRequestProperty("Range", "bytes=0-0")
        }
        try {
            val code = conn.responseCode
            if (code != 200 && code != 206) {
                throw IOException("HTTP $code no segmento")
            }
            runCatching {
                conn.inputStream.use { it.read() }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetch(
        target: String,
        referer: String = "$base/",
        extra: Map<String, String> = emptyMap(),
        allowedHosts: Set<String>? = UrlPolicy.ANIMES_DIGITAL_HOSTS,
    ): String = fetchPage(target, referer, extra, allowedHosts).html

    private fun fetchPage(
        target: String,
        referer: String = "$base/",
        extra: Map<String, String> = emptyMap(),
        allowedHosts: Set<String>? = UrlPolicy.ANIMES_DIGITAL_HOSTS,
    ): FetchedPage {
        var attempt = 0
        while (true) {
            try {
                val conn = UrlPolicy.openHttpsConnection(
                    rawUrl = target,
                    allowedHosts = allowedHosts,
                    resolveDns = true,
                    connectTimeoutMs = 12_000,
                    readTimeoutMs = 20_000,
                ) { conn ->
                    conn.setRequestProperty("User-Agent", userAgent)
                    conn.setRequestProperty("Accept-Language", acceptLanguage)
                    conn.setRequestProperty("Referer", referer)
                    extra.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        throw IOException("HTTP $code")
                    }
                    val body = conn.inputStream.use {
                        UrlPolicy.readTextLimited(it, UrlPolicy.MAX_TEXT_RESPONSE_BYTES)
                    }
                    if (body.trimStart().startsWith("<") && body.contains("challenge", true) &&
                        body.contains("cloudflare", true)
                    ) {
                        throw AnimesFhdSource.SourceException(
                            "A AnimesDigital mostrou bloqueio anti-bot (Cloudflare). Tente mais tarde ou outra fonte.",
                        )
                    }
                    return FetchedPage(body, conn.url?.toString() ?: target)
                } finally {
                    conn.disconnect()
                }
            } catch (e: IOException) {
                if (attempt >= 2) {
                    throw AnimesFhdSource.SourceException("Sem conexão com a AnimesDigital. Verifique a internet e tente de novo.")
                }
                attempt++
                Thread.sleep(200)
            }
        }
    }
}
