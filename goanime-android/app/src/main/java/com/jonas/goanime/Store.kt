package com.jonas.goanime

import android.content.Context
import com.jonas.goanime.source.AnimeFireSource
import com.jonas.goanime.source.Sources
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Persistência local (sem login/servidor), em JSON dentro do app:
 * `filesDir/favorites.json` e `filesDir/watching.json`.
 * É exatamente o formato que a aba Backups vai exportar/restaurar na Etapa 5.
 */
object Store {
    private const val FAVORITES_FILE = "favorites.json"
    private const val WATCHING_FILE = "watching.json"

    @Synchronized
    fun loadFavorites(context: Context): List<Favorite> {
        val file = File(context.filesDir, FAVORITES_FILE)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            normalizeFavorites(List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Favorite(
                    source = o.optString("source"),
                    title = o.optString("title"),
                    animeUrl = o.optString("animeUrl"),
                    coverUrl = o.optString("coverUrl").ifBlank { null },
                    addedAtEpochMs = o.optLong("addedAtEpochMs"),
                )
            })
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveFavorites(context: Context, favorites: List<Favorite>) {
        val arr = JSONArray()
        normalizeFavorites(favorites).forEach { f ->
            arr.put(
                JSONObject()
                    .put("source", f.source)
                    .put("title", f.title)
                    .put("animeUrl", f.animeUrl)
                    .put("coverUrl", f.coverUrl ?: "")
                    .put("addedAtEpochMs", f.addedAtEpochMs),
            )
        }
        File(context.filesDir, FAVORITES_FILE).writeText(arr.toString())
    }

    @Synchronized
    fun loadWatching(context: Context): List<WatchProgress> {
        val file = File(context.filesDir, WATCHING_FILE)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                WatchProgress(
                    source = o.optString("source"),
                    title = o.optString("title"),
                    animeUrl = o.optString("animeUrl"),
                    episodeNumber = o.optString("episodeNumber"),
                    episodeUrl = o.optString("episodeUrl"),
                    coverUrl = o.optString("coverUrl").ifBlank { null },
                    positionMs = o.optLong("positionMs"),
                    durationMs = o.optLong("durationMs"),
                    updatedAtEpochMs = o.optLong("updatedAtEpochMs"),
                    watchedEpisodeUrls = o.optJSONArray("watchedEpisodeUrls")?.let { watched ->
                        List(watched.length()) { index -> watched.optString(index) }.filter { it.isNotBlank() }
                    } ?: emptyList(),
                    variantKey = o.optString("variantKey"),
                )
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveWatching(context: Context, watching: List<WatchProgress>) {
        val arr = JSONArray()
        watching.forEach { w ->
            arr.put(
                JSONObject()
                    .put("source", w.source)
                    .put("title", w.title)
                    .put("animeUrl", w.animeUrl)
                    .put("episodeNumber", w.episodeNumber)
                    .put("episodeUrl", w.episodeUrl)
                    .put("coverUrl", w.coverUrl ?: "")
                    .put("positionMs", w.positionMs)
                    .put("durationMs", w.durationMs)
                    .put("updatedAtEpochMs", w.updatedAtEpochMs)
                    .put("watchedEpisodeUrls", JSONArray().also { watched ->
                        w.watchedEpisodeUrls.distinct().forEach { watched.put(it) }
                    })
                    .put("variantKey", w.variantKey),
            )
        }
        File(context.filesDir, WATCHING_FILE).writeText(arr.toString())
    }

    // ---------- Backups (Etapa 5): JSON único com favoritos + continuar assistindo ----------

    class BackupException(message: String) : Exception(message)

    private fun favoritesToJson(favorites: List<Favorite>): JSONArray {
        val arr = JSONArray()
        favorites.forEach { f ->
            arr.put(
                JSONObject()
                    .put("source", f.source)
                    .put("title", f.title)
                    .put("animeUrl", f.animeUrl)
                    .put("coverUrl", f.coverUrl ?: "")
                    .put("addedAtEpochMs", f.addedAtEpochMs),
            )
        }
        return arr
    }

    private fun watchingToJson(watching: List<WatchProgress>): JSONArray {
        val arr = JSONArray()
        watching.forEach { w ->
            arr.put(
                JSONObject()
                    .put("source", w.source)
                    .put("title", w.title)
                    .put("animeUrl", w.animeUrl)
                    .put("episodeNumber", w.episodeNumber)
                    .put("episodeUrl", w.episodeUrl)
                    .put("coverUrl", w.coverUrl ?: "")
                    .put("positionMs", w.positionMs)
                    .put("durationMs", w.durationMs)
                    .put("updatedAtEpochMs", w.updatedAtEpochMs)
                    .put("watchedEpisodeUrls", JSONArray().also { watched ->
                        w.watchedEpisodeUrls.distinct().forEach { watched.put(it) }
                    })
                    .put("variantKey", w.variantKey),
            )
        }
        return arr
    }

    private fun normalizedSource(sourceRaw: String, animeUrl: String): String {
        val source = sourceRaw.trim()
        return if (animeUrl.contains("animefire.one/anime/") &&
            source != AnimeFireSource.name
        ) {
            AnimeFireSource.name
        } else {
            source
        }
    }

    private fun requireValidSource(source: String): String {
        if (source !in Sources.ids) {
            throw BackupException("Backup contém uma fonte desconhecida.")
        }
        return source
    }

    private fun requireSourceUrl(source: String, urlRaw: String): String {
        val hosts = UrlPolicy.hostsForSource(source)
            ?: throw BackupException("Backup contém uma fonte desconhecida.")
        val url = urlRaw.trim()
        if (!UrlPolicy.isAllowedHttps(url, hosts, resolveDns = false)) {
            throw BackupException("Backup contém uma URL de fonte inválida ou insegura.")
        }
        return url
    }

    private fun sanitizeCoverUrl(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isBlank()) return null
        return value.takeIf {
            UrlPolicy.isAllowedHttps(it, allowedHosts = null, resolveDns = false)
        }
    }

    private fun sanitizeWatchedUrls(raw: JSONArray?, source: String): List<String> {
        val hosts = UrlPolicy.hostsForSource(source) ?: return emptyList()
        if (raw == null) return emptyList()
        return List(raw.length()) { index -> raw.optString(index).trim() }
            .filter { it.isNotBlank() }
            .filter { UrlPolicy.isAllowedHttps(it, hosts, resolveDns = false) }
    }

    private fun sanitizeVariantKey(raw: String?): String {
        val value = raw?.trim().orEmpty()
        return when {
            value.startsWith("af:") -> value.takeIf {
                UrlPolicy.isAllowedHttps(
                    it.removePrefix("af:"),
                    UrlPolicy.ANIME_FIRE_HOSTS,
                    resolveDns = false,
                )
            }.orEmpty()
            value.startsWith("ad:") -> value.takeIf {
                UrlPolicy.isAllowedHttps(
                    it.removePrefix("ad:"),
                    UrlPolicy.ANIMES_DIGITAL_HOSTS,
                    resolveDns = false,
                )
            }.orEmpty()
            value.startsWith("fhd:") -> value.takeIf {
                it.removePrefix("fhd:").toLongOrNull() != null
            }.orEmpty()
            value == "default" -> value
            else -> ""
        }
    }

    private fun parseFavorites(arr: JSONArray): List<Favorite> =
        normalizeFavorites(List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val animeUrl = o.optString("animeUrl").trim()
            val source = requireValidSource(
                normalizedSource(o.optString("source"), animeUrl),
            )
            val title = o.optString("title").trim()
            if (title.isBlank()) {
                throw BackupException("Backup contém favorito sem título.")
            }
            Favorite(
                source = source,
                title = title,
                animeUrl = requireSourceUrl(source, animeUrl),
                coverUrl = sanitizeCoverUrl(o.optString("coverUrl")),
                addedAtEpochMs = o.optLong("addedAtEpochMs"),
            )
        })

    /**
     * Favoritos antigos do AnimeFire foram gravados como AnimesFHD. A URL é a
     * identidade usada pela busca, então normalizamos a fonte e deduplicamos
     * antes de entregar os dados ao Compose.
     */
    private fun normalizeFavorites(favorites: List<Favorite>): List<Favorite> =
        favorites
            .filter { it.animeUrl.isNotBlank() && it.title.isNotBlank() }
            .map { favorite ->
                if (favorite.animeUrl.contains("animefire.one/anime/") &&
                    favorite.source != AnimeFireSource.name
                ) {
                    favorite.copy(source = AnimeFireSource.name)
                } else {
                    favorite
                }
            }
            .distinctBy { it.animeUrl }

    private fun parseWatching(arr: JSONArray): List<WatchProgress> =
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val animeUrl = o.optString("animeUrl").trim()
            val source = requireValidSource(
                normalizedSource(o.optString("source"), animeUrl),
            )
            val title = o.optString("title").trim()
            if (title.isBlank()) {
                throw BackupException("Backup contém item em andamento sem título.")
            }
            WatchProgress(
                source = source,
                title = title,
                animeUrl = requireSourceUrl(source, animeUrl),
                episodeNumber = o.optString("episodeNumber"),
                episodeUrl = requireSourceUrl(source, o.optString("episodeUrl")),
                coverUrl = sanitizeCoverUrl(o.optString("coverUrl")),
                positionMs = o.optLong("positionMs"),
                durationMs = o.optLong("durationMs"),
                updatedAtEpochMs = o.optLong("updatedAtEpochMs"),
                watchedEpisodeUrls = sanitizeWatchedUrls(
                    o.optJSONArray("watchedEpisodeUrls"),
                    source,
                ),
                variantKey = sanitizeVariantKey(o.optString("variantKey")),
            )
        }

    fun backupToJson(data: BackupData): String =
        JSONObject()
            .put("app", "Maou")
            .put("version", data.version)
            .put("exportedAtEpochMs", data.exportedAtEpochMs)
            .put("favorites", favoritesToJson(data.favorites))
            .put("watching", watchingToJson(data.watching))
            .toString(2)

    /** Lê um backup com limite de tamanho para evitar consumo excessivo de memória. */
    fun readBackupText(input: InputStream): String {
        return try {
            UrlPolicy.readTextLimited(input, UrlPolicy.MAX_BACKUP_BYTES)
        } catch (e: IOException) {
            throw BackupException("Backup inválido ou maior que o limite de 5 MB.")
        }
    }

    fun readBackupFile(file: File): String {
        if (file.length() > UrlPolicy.MAX_BACKUP_BYTES) {
            throw BackupException("Backup inválido ou maior que o limite de 5 MB.")
        }
        return file.inputStream().use { readBackupText(it) }
    }

    /** Valida e lê um backup. Erro vira mensagem amigável, nunca crash. */
    fun parseBackup(text: String): BackupData {
        if (text.length > UrlPolicy.MAX_BACKUP_BYTES) {
            throw BackupException("Backup inválido ou maior que o limite de 5 MB.")
        }
        val obj = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw BackupException("Este arquivo não é um backup válido do Maou.")
        }
        val version = obj.optInt("version", 1)
        if (version > 1) {
            throw BackupException(
                "Backup de uma versão mais nova do app (v$version). Atualize o app para restaurar.",
            )
        }
        val favArr = obj.optJSONArray("favorites")
        val watchArr = obj.optJSONArray("watching")
        if (favArr == null && watchArr == null) {
            throw BackupException("Backup sem favoritos nem lista de animes. Arquivo inválido?")
        }
        return try {
            BackupData(
                version = version,
                exportedAtEpochMs = obj.optLong("exportedAtEpochMs"),
                favorites = favArr?.let { parseFavorites(it) } ?: emptyList(),
                watching = watchArr?.let { parseWatching(it) } ?: emptyList(),
            )
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            throw BackupException("Este arquivo não é um backup válido do Maou.")
        }
    }

    fun backupsDir(context: Context): File =
        File(context.filesDir, "backups").apply { mkdirs() }

    /** Backups internos, mais recentes primeiro. */
    fun listInternalBackups(context: Context): List<File> =
        backupsDir(context).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun writeInternalBackup(context: Context, data: BackupData): File {
        val stamp = java.text.SimpleDateFormat(
            "yyyyMMdd-HHmmssSSS", java.util.Locale.US,
        ).format(java.util.Date(data.exportedAtEpochMs))
        val file = File(backupsDir(context), "maou-backup-$stamp.json")
        file.writeText(backupToJson(data))
        return file
    }

    fun backupFileLabel(file: File): String {
        val fmt = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale("pt", "BR"))
        val kb = file.length()
        val size = if (kb < 1024) "$kb B" else "${kb / 1024} KB"
        return "${fmt.format(java.util.Date(file.lastModified()))} • $size"
    }

    /** `https://animesfhd.net/serie/123` -> 123; `.../episod/456` -> 456. */
    fun idFromUrl(url: String): Long? {
        val last = url.trimEnd('/').substringAfterLast('/')
        return last.toLongOrNull()
    }

    fun formatPosition(ms: Long): String {
        val totalSec = (ms / 1000).toInt()
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun formatDateTime(epochMs: Long): String {
        if (epochMs <= 0) return ""
        val fmt = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale("pt", "BR"))
        return fmt.format(java.util.Date(epochMs))
    }
}
