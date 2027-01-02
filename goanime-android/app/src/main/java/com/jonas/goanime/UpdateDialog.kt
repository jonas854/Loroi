package com.jonas.goanime

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import java.util.Locale

@Composable
fun UpdateDialog(
    release: UpdateChecker.ReleaseInfo?,
    installedVersion: String,
    downloading: Boolean,
    checking: Boolean,
    canInstall: Boolean,
    hasDownloadedApk: Boolean,
    progress: UpdateChecker.DownloadProgress?,
    statusMessage: String?,
    statusIsError: Boolean,
    onDismiss: () -> Unit,
    onPrimary: () -> Unit,
    onCheckAgain: () -> Unit,
) {
    Dialog(onDismissRequest = { if (!downloading && !checking) onDismiss() }) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
            ),
        ) {
            Column(modifier = Modifier.padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "↑",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Atualização do Maou",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            "Versão atual v$installedVersion",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!downloading && !checking) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.semantics { contentDescription = "Fechar atualização" },
                            contentPadding = ButtonDefaults.TextButtonContentPadding,
                        ) {
                            Text(
                                "×",
                                fontSize = 22.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                if (release != null) {
                    UpdateAvailableContent(
                        release = release,
                        downloading = downloading,
                        checking = checking,
                        canInstall = canInstall,
                        hasDownloadedApk = hasDownloadedApk,
                        progress = progress,
                        statusMessage = statusMessage,
                        statusIsError = statusIsError,
                        onPrimary = onPrimary,
                        onDismiss = onDismiss,
                        onCheckAgain = onCheckAgain,
                    )
                } else {
                    Text(
                        "Verifique se há uma versão mais recente publicada no GitHub.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AnimatedStatusBlock(statusMessage, statusIsError)
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onPrimary,
                        enabled = !checking,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        if (checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Buscando atualização...")
                        } else {
                            Text("Verificar atualização", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    TextButton(
                        onClick = onDismiss,
                        enabled = !checking,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Agora não")
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateAvailableContent(
    release: UpdateChecker.ReleaseInfo,
    downloading: Boolean,
    checking: Boolean,
    canInstall: Boolean,
    hasDownloadedApk: Boolean,
    progress: UpdateChecker.DownloadProgress?,
    statusMessage: String?,
    statusIsError: Boolean,
    onPrimary: () -> Unit,
    onDismiss: () -> Unit,
    onCheckAgain: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Text(
                release.tagName,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            "Nova versão disponível",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    val sizeBytes = (release.apkSize ?: progress?.totalBytes)?.takeIf { it > 0L }
    if (sizeBytes != null) {
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Tamanho do APK",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    formatBytes(sizeBytes),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }

    val notes = release.releaseNotes
    if (!notes.isNullOrBlank()) {
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    "Novidades",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    notes,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (downloading) {
        Spacer(Modifier.height(16.dp))
        DownloadProgressBlock(progress)
    } else if (hasDownloadedApk) {
        Spacer(Modifier.height(16.dp))
        LinearProgressIndicator(
            progress = { 1f },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }

    if (!canInstall && (hasDownloadedApk || !downloading)) {
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                if (hasDownloadedApk) {
                    "Falta permitir \"instalar apps desconhecidos\" para o Maou nas configurações do Android."
                } else {
                    "O Android vai pedir permissão para instalar apps desconhecidos antes de abrir o instalador."
                },
                modifier = Modifier.padding(12.dp),
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    AnimatedStatusBlock(statusMessage, statusIsError)

    Spacer(Modifier.height(18.dp))
    val primaryLabel = when {
        downloading -> "Baixando..."
        checking -> "Verificando..."
        hasDownloadedApk -> if (canInstall) "Instalar atualização" else "Permitir instalação"
        else -> "Baixar atualização"
    }
    Button(
        onClick = onPrimary,
        enabled = !downloading && !checking,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        if (downloading || checking) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(primaryLabel, fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDismiss, enabled = !downloading && !checking) {
            Text("Agora não")
        }
        TextButton(onClick = onCheckAgain, enabled = !downloading && !checking) {
            Text("Verificar novamente")
        }
    }
}

@Composable
private fun DownloadProgressBlock(progress: UpdateChecker.DownloadProgress?) {
    val downloaded = progress?.downloadedBytes ?: 0L
    val total = progress?.totalBytes?.takeIf { it > 0L }
    val fraction = if (total != null) {
        (downloaded.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val percent = if (total != null) (fraction * 100).toInt() else null
    val barModifier = Modifier
        .fillMaxWidth()
        .height(8.dp)
        .clip(RoundedCornerShape(4.dp))
    if (total != null) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = barModifier,
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    } else {
        LinearProgressIndicator(
            modifier = barModifier,
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val left = buildString {
            if (percent != null) append("$percent% • ")
            if (total != null) {
                append("${formatBytes(downloaded)} / ${formatBytes(total)}")
            } else {
                append(formatBytes(downloaded))
            }
        }
        Text(
            left,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val speed = progress?.speedBytesPerSec ?: 0L
        if (speed > 0L) {
            Text(
                "${formatBytes(speed)}/s",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun AnimatedStatusBlock(message: String?, isError: Boolean) {
    var visibleMessage by remember { mutableStateOf(message) }
    var visibleError by remember { mutableStateOf(isError) }

    LaunchedEffect(message, isError) {
        if (message != null) {
            visibleMessage = message
            visibleError = isError
        }
    }

    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        visibleMessage?.let { status ->
            Column {
                Spacer(Modifier.height(12.dp))
                StatusBlock(status, visibleError)
            }
        }
    }
}

@Composable
private fun StatusBlock(message: String, isError: Boolean) {
    val colors = MaterialTheme.colorScheme
    val container = if (isError) colors.error.copy(alpha = 0.12f)
    else colors.primaryContainer.copy(alpha = 0.55f)
    val content = if (isError) colors.error else colors.onSurface
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = container,
        modifier = Modifier.fillMaxWidth().semantics {
            liveRegion = LiveRegionMode.Polite
        },
    ) {
        Text(
            message,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = content,
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale("pt", "BR"), "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale("pt", "BR"), "%.1f MB", mb)
    return String.format(Locale("pt", "BR"), "%.2f GB", mb / 1024.0)
}
