package com.jonas.goanime

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

object UpdateChecker {
    private const val TAG = "MaouUpdate"
    private const val REPO_OWNER = "jonas854"
    private const val REPO_NAME = "Maou"
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"

    const val CHECK_COOLDOWN_MS = 3L * 24L * 60L * 60L * 1000L
    const val INSTALL_STATUS_ACTION = "com.jonas.goanime.action.INSTALL_RESULT"
    private const val MAX_RELEASE_JSON_BYTES = 1024 * 1024
    private const val MAX_RELEASE_NOTES_CHARS = 1200
    private const val APK_NAME_REGEX = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}\\.apk$"

    private const val PREFS_NAME = "loroi_updates"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val KEY_LAST_SEEN_VERSION = "last_seen_version"
    private const val KEY_LATEST_TAG = "latest_tag"
    private const val KEY_APK_URL = "apk_url"
    private const val KEY_APK_NAME = "apk_name"
    private const val KEY_APK_DIGEST = "apk_digest"
    private const val KEY_APK_SIZE = "apk_size"
    private const val KEY_APK_REASON = "apk_unavailable_reason"
    private const val KEY_HTML_URL = "html_url"
    private const val KEY_RELEASE_NOTES = "release_notes"
    private const val KEY_INSTALL_STATUS = "install_status"
    private const val KEY_INSTALL_STATUS_ERROR = "install_status_error"

    data class InstallStatus(val message: String, val isError: Boolean)

    private val _installStatusEvents = MutableSharedFlow<InstallStatus>(extraBufferCapacity = 1)
    val installStatusEvents: SharedFlow<InstallStatus> get() = _installStatusEvents

    data class ReleaseInfo(
        val tagName: String,
        val version: String,
        val apkUrl: String?,
        val apkName: String?,
        val htmlUrl: String?,
        val apkDigest: String? = null,
        val apkUnavailableReason: String? = null,
        val apkSize: Long? = null,
        val releaseNotes: String? = null,
    )

    data class DownloadProgress(
        val downloadedBytes: Long,
        val totalBytes: Long?,
        val speedBytesPerSec: Long,
    )

    sealed class CheckResult {
        data class UpdateAvailable(val release: ReleaseInfo) : CheckResult()
        data class UpToDate(val currentVersion: String) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    sealed class DownloadResult {
        data class Ready(val file: File) : DownloadResult()
        data class Error(val message: String) : DownloadResult()
    }

    sealed class InstallResult {
        data object Success : InstallResult()
        data object PermissionRequired : InstallResult()
        data class Error(val message: String) : InstallResult()
    }

    fun installedVersionName(context: Context): String =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "0.0.0"

    fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V")

    fun isNewerVersion(remote: String, installed: String): Boolean {
        val rParts = normalizeVersion(remote)
            .split(".", "-")
            .mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
        val iParts = normalizeVersion(installed)
            .split(".", "-")
            .mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
        val maxLen = maxOf(rParts.size, iParts.size)
        for (idx in 0 until maxLen) {
            val r = rParts.getOrElse(idx) { 0 }
            val i = iParts.getOrElse(idx) { 0 }
            if (r != i) return r > i
        }
        return false
    }

    fun shouldAutoCheck(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        return System.currentTimeMillis() - lastCheck >= CHECK_COOLDOWN_MS
    }

    fun loadCachedAvailableUpdate(context: Context): ReleaseInfo? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val version = prefs.getString(KEY_LAST_SEEN_VERSION, null) ?: return null
        val tag = prefs.getString(KEY_LATEST_TAG, null) ?: "v$version"
        val installed = installedVersionName(context)
        if (!isNewerVersion(version, installed)) return null
        val rawUrl = prefs.getString(KEY_APK_URL, null)?.takeIf { it.isNotBlank() }
        val rawName = prefs.getString(KEY_APK_NAME, null)?.takeIf { it.isNotBlank() }
        val digest = normalizeDigest(prefs.getString(KEY_APK_DIGEST, null))
        val safeUrl = rawUrl?.takeIf {
            UrlPolicy.isAllowedHttps(it, UrlPolicy.GITHUB_DOWNLOAD_HOSTS, resolveDns = false)
        }
        val safeName = rawName?.takeIf { isSafeApkName(it) }
        val installable = safeUrl != null && safeName != null && digest != null
        val cachedReason = prefs.getString(KEY_APK_REASON, null)?.takeIf { it.isNotBlank() }
        val reason = when {
            installable -> null
            rawUrl != null && digest == null ->
                "Atualização em cache sem hash SHA-256 verificável; busque novamente."
            else -> cachedReason ?: if (rawUrl == null) null
            else "A atualização em cache não pôde ser verificada; busque novamente."
        }
        val cachedSize = prefs.getLong(KEY_APK_SIZE, 0L).takeIf { it > 0L }
        return ReleaseInfo(
            tagName = tag,
            version = version,
            apkUrl = if (installable) safeUrl else null,
            apkName = if (installable) safeName else null,
            htmlUrl = sanitizeReleasePage(prefs.getString(KEY_HTML_URL, null)),
            apkDigest = if (installable) digest else null,
            apkUnavailableReason = reason,
            apkSize = cachedSize,
            releaseNotes = sanitizeReleaseNotes(prefs.getString(KEY_RELEASE_NOTES, null)),
        )
    }

    fun checkLatestRelease(context: Context, force: Boolean): CheckResult {
        val installed = installedVersionName(context)
        if (!force && !shouldAutoCheck(context)) {
            val cached = loadCachedAvailableUpdate(context)
            return if (cached != null) CheckResult.UpdateAvailable(cached) else CheckResult.UpToDate(installed)
        }

        return try {
            val conn = UrlPolicy.openHttpsConnection(
                rawUrl = LATEST_RELEASE_API,
                allowedHosts = UrlPolicy.GITHUB_API_HOSTS,
                resolveDns = true,
                connectTimeoutMs = 10_000,
                readTimeoutMs = 15_000,
            ) { conn ->
                conn.requestMethod = "GET"
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("User-Agent", "Maou-Android/$installed")
            }
            val body = try {
                val code = conn.responseCode
                if (code == 404) {
                    Log.i(TAG, "Nenhuma release publicada encontrada (HTTP 404).")
                    recordCheckTimestamp(context)
                    return CheckResult.Error("Nenhuma release encontrada no GitHub.")
                }
                if (code !in 200..299) {
                    Log.w(TAG, "GitHub Releases retornou HTTP $code")
                    return CheckResult.Error("Erro ao consultar GitHub (HTTP $code).")
                }
                conn.inputStream.use {
                    UrlPolicy.readTextLimited(it, MAX_RELEASE_JSON_BYTES)
                }
            } finally {
                conn.disconnect()
            }

            val json = JSONObject(body)
            val tagName = json.optString("tag_name").trim()
            if (tagName.isBlank()) {
                return CheckResult.Error("Release sem tag_name válido.")
            }
            val version = normalizeVersion(tagName)
            val htmlUrl = sanitizeReleasePage(json.optString("html_url"))
            val releaseNotes = sanitizeReleaseNotes(json.optString("body"))

            var apkUrl: String? = null
            var apkName: String? = null
            var apkDigest: String? = null
            var apkSize: Long? = null
            var apkUnavailableReason: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name").trim()
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    val url = asset.optString("browser_download_url").trim()
                    if (url.isBlank()) continue
                    if (!isSafeApkName(name)) {
                        apkUnavailableReason =
                            "A release contém um nome de APK inválido; download automático bloqueado."
                        continue
                    }
                    if (!UrlPolicy.isAllowedHttps(url, UrlPolicy.GITHUB_DOWNLOAD_HOSTS, resolveDns = false)) {
                        apkUnavailableReason =
                            "A release aponta para uma origem de download não permitida."
                        continue
                    }
                    val digest = normalizeDigest(asset.optString("digest"))
                    if (digest == null) {
                        apkUnavailableReason =
                            "A release não informa o hash SHA-256 do APK; download automático bloqueado."
                        continue
                    }
                    apkName = name
                    apkUrl = url
                    apkDigest = digest
                    apkSize = asset.optLong("size", 0L).takeIf { it in 1..UrlPolicy.MAX_UPDATE_APK_BYTES }
                    apkUnavailableReason = null
                    break
                }
            }

            val release = ReleaseInfo(
                tagName = tagName,
                version = version,
                apkUrl = apkUrl,
                apkName = apkName,
                htmlUrl = htmlUrl,
                apkDigest = apkDigest,
                apkUnavailableReason = apkUnavailableReason,
                apkSize = apkSize,
                releaseNotes = releaseNotes,
            )

            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis())
                .putString(KEY_LAST_SEEN_VERSION, version)
                .putString(KEY_LATEST_TAG, tagName)
                .putString(KEY_APK_URL, apkUrl ?: "")
                .putString(KEY_APK_NAME, apkName ?: "")
                .putString(KEY_APK_DIGEST, apkDigest ?: "")
                .putLong(KEY_APK_SIZE, apkSize ?: 0L)
                .putString(KEY_APK_REASON, apkUnavailableReason ?: "")
                .putString(KEY_HTML_URL, htmlUrl ?: "")
                .putString(KEY_RELEASE_NOTES, releaseNotes ?: "")
                .apply()

            if (isNewerVersion(version, installed)) {
                CheckResult.UpdateAvailable(release)
            } else {
                CheckResult.UpToDate(installed)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Falha ao verificar atualizações: ${e.javaClass.simpleName}")
            CheckResult.Error("Falha de rede ao verificar atualizações.")
        }
    }

    private fun recordCheckTimestamp(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis())
            .apply()
    }

    /**
     * Baixa o APK para armazenamento interno com nome fixo, valida o SHA-256
     * informado pela release e confere pacote/assinatura antes de liberar a instalação.
     */
    fun downloadUpdate(
        context: Context,
        release: ReleaseInfo,
        onProgress: ((DownloadProgress) -> Unit)? = null,
    ): DownloadResult {
        val rawUrl = release.apkUrl?.trim().orEmpty()
        val expectedDigest = normalizeDigest(release.apkDigest)
        if (rawUrl.isBlank()) {
            return DownloadResult.Error(
                release.apkUnavailableReason ?: "Atualização sem link de download verificado.",
            )
        }
        if (expectedDigest == null) {
            return DownloadResult.Error(
                "Atualização sem hash SHA-256 verificável; download automático bloqueado.",
            )
        }
        val updatesDir = File(context.filesDir, "updates").apply { mkdirs() }
        val tempFile = File(updatesDir, "update.apk.part")
        val finalFile = File(updatesDir, "update.apk")
        tempFile.delete()
        finalFile.delete()

        return try {
            val conn = UrlPolicy.openHttpsConnection(
                rawUrl = rawUrl,
                allowedHosts = UrlPolicy.GITHUB_DOWNLOAD_HOSTS,
                resolveDns = true,
                connectTimeoutMs = 15_000,
                readTimeoutMs = 30_000,
            ) { conn ->
                conn.setRequestProperty("User-Agent", "Maou-Android/${installedVersionName(context)}")
                conn.setRequestProperty("Accept", "application/octet-stream")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    return DownloadResult.Error("Download da atualização falhou (HTTP $code).")
                }
                val declared = conn.contentLengthLong
                if (declared > UrlPolicy.MAX_UPDATE_APK_BYTES) {
                    return DownloadResult.Error("APK de atualização maior que o limite permitido.")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                val totalBytes = when {
                    declared > 0L -> declared
                    (release.apkSize ?: 0L) > 0L -> release.apkSize
                    else -> null
                }
                val startedNs = System.nanoTime()
                var lastReportNs = 0L
                var total = 0L
                fun reportProgress(force: Boolean) {
                    val callback = onProgress ?: return
                    val now = System.nanoTime()
                    if (!force && now - lastReportNs < 180_000_000L) return
                    lastReportNs = now
                    val elapsedSec = ((now - startedNs) / 1_000_000_000.0).coerceAtLeast(0.001)
                    val speed = (total / elapsedSec).toLong().coerceAtLeast(0L)
                    runCatching {
                        callback(DownloadProgress(total, totalBytes, speed))
                    }
                }
                reportProgress(force = true)
                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > UrlPolicy.MAX_UPDATE_APK_BYTES) {
                                tempFile.delete()
                                return DownloadResult.Error(
                                    "APK de atualização maior que o limite permitido.",
                                )
                            }
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            reportProgress(force = false)
                        }
                        output.fd.sync()
                    }
                }
                reportProgress(force = true)
                val actualDigest = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualDigest.equals(expectedDigest, ignoreCase = true)) {
                    tempFile.delete()
                    return DownloadResult.Error(
                        "Hash SHA-256 do APK não confere; atualização descartada.",
                    )
                }
                if (!verifyApk(context, tempFile)) {
                    tempFile.delete()
                    return DownloadResult.Error(
                        "APK baixado não corresponde ao pacote ou à assinatura deste app.",
                    )
                }
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }
                DownloadResult.Ready(finalFile)
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            tempFile.delete()
            Log.e(TAG, "Falha no download da atualização: ${e.javaClass.simpleName}")
            DownloadResult.Error("Não foi possível baixar ou verificar a atualização.")
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return context.packageManager.canRequestPackageInstalls()
    }

    /**
     * Instala por PackageInstaller depois de reverificar hash de pacote/assinatura.
     * Retorna PermissionRequired quando o usuário ainda não liberou "instalar apps
     * desconhecidos" para o Maou, para a UI abrir a tela de configuração correta.
     */
    fun installVerifiedApk(context: Context, file: File): InstallResult {
        if (!file.isFile || file.length() <= 0L) {
            return InstallResult.Error("O APK baixado está vazio ou ausente. Baixe novamente.")
        }
        if (file.length() > UrlPolicy.MAX_UPDATE_APK_BYTES) {
            return InstallResult.Error("APK de atualização maior que o limite permitido.")
        }
        if (!canRequestPackageInstalls(context)) {
            return InstallResult.PermissionRequired
        }
        if (!verifyApk(context, file)) {
            return InstallResult.Error(
                "O APK baixado não corresponde ao pacote ou à assinatura deste app.",
            )
        }
        return try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL,
            ).apply {
                setSize(file.length())
            }
            val sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)
            try {
                FileInputStream(file).use { input ->
                    val output = session.openWrite("base.apk", 0, file.length())
                    try {
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                        }
                        session.fsync(output)
                    } finally {
                        output.close()
                    }
                }
                val intent = Intent(context, UpdateInstallReceiver::class.java)
                    .setAction(INSTALL_STATUS_ACTION)
                val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE
                } else {
                    0
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag,
                )
                session.commit(pendingIntent.intentSender)
                InstallResult.Success
            } catch (e: Exception) {
                runCatching { installer.abandonSession(sessionId) }
                throw e
            } finally {
                runCatching { session.close() }
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Sem permissão para instalar atualização: ${e.javaClass.simpleName}")
            if (!canRequestPackageInstalls(context)) {
                InstallResult.PermissionRequired
            } else {
                InstallResult.Error("O Android bloqueou a instalação de apps desconhecidos.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao instalar atualização: ${e.javaClass.simpleName}")
            InstallResult.Error("Não foi possível abrir o instalador do Android. Tente novamente.")
        }
    }

    internal fun recordInstallStatus(
        context: Context,
        message: String,
        isError: Boolean = false,
    ) {
        val status = InstallStatus(message, isError)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_INSTALL_STATUS, status.message)
            .putBoolean(KEY_INSTALL_STATUS_ERROR, status.isError)
            .apply()
        _installStatusEvents.tryEmit(status)
    }

    /** Lê e limpa o último resultado enviado pelo instalador do sistema. */
    fun consumeInstallStatus(context: Context): InstallStatus? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val message = prefs.getString(KEY_INSTALL_STATUS, null)?.takeIf { it.isNotBlank() }
            ?: return null
        val status = InstallStatus(
            message = message,
            isError = prefs.getBoolean(KEY_INSTALL_STATUS_ERROR, false),
        )
        prefs.edit()
            .remove(KEY_INSTALL_STATUS)
            .remove(KEY_INSTALL_STATUS_ERROR)
            .apply()
        return status
    }

    private fun verifyApk(context: Context, file: File): Boolean {
        if (!file.isFile || file.length() <= 0L ||
            file.length() > UrlPolicy.MAX_UPDATE_APK_BYTES
        ) {
            return false
        }
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val installed = runCatching {
            pm.getPackageInfo(context.packageName, flags)
        }.getOrNull() ?: return false
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
        if (archive.packageName != context.packageName) return false
        val installedSigners = signerDigests(installed) ?: return false
        val archiveSigners = signerDigests(archive) ?: return false
        return installedSigners.isNotEmpty() && installedSigners == archiveSigners
    }

    private fun signerDigests(info: PackageInfo): Set<String>? {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return null
            signing.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        if (signatures.isNullOrEmpty()) return null
        return signatures.map { UrlPolicy.sha256Hex(it.toByteArray()) }.toSet()
    }

    private fun isSafeApkName(name: String): Boolean {
        if (name.contains("..") || name.contains('/') || name.contains('\\')) return false
        return Regex(APK_NAME_REGEX, RegexOption.IGNORE_CASE).matches(name)
    }

    private fun normalizeDigest(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        val match = Regex("^(?:sha256:)?([0-9a-fA-F]{64})$").matchEntire(value) ?: return null
        return match.groupValues[1].lowercase()
    }

    private fun sanitizeReleasePage(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isBlank()) return null
        return value.takeIf {
            UrlPolicy.isAllowedHttps(it, allowedHosts = setOf("github.com"), resolveDns = false)
        }
    }

    private fun sanitizeReleaseNotes(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isBlank()) return null
        val cleaned = value.lineSequence()
            .map { line ->
                line.trim()
                    .removePrefix("- ")
                    .replace("**", "")
                    .replace("`", "")
                    .trim()
            }
            .filter { it.isNotEmpty() }
            .take(6)
            .joinToString("\n")
        return cleaned.take(MAX_RELEASE_NOTES_CHARS).takeIf { it.isNotBlank() }
    }
}
