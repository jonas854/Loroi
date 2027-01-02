package com.jonas.goanime

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Episódios marcados manualmente (sem durationMs real) entram nas horas com 24 min. */
const val ESTIMATED_EPISODE_DURATION_MS = 24L * 60L * 1000L

data class CompletedSeasonEntry(
    val source: String,
    val animeKey: String,
    val variantKey: String,
    val title: String,
    val animeUrl: String,
    val coverUrl: String?,
    val seasonLabel: String,
    val watchedEpisodes: Int,
    val lastEpisodeNumber: String,
    val updatedAtEpochMs: Long,
)

data class CompletedAnimeGroup(
    val source: String,
    val animeKey: String,
    val title: String,
    val coverUrl: String?,
    val animeUrl: String,
    val seasons: List<CompletedSeasonEntry>,
    val registeredSeasons: Int,
    val completedSeasons: Int,
    val fullyCompleted: Boolean,
)

data class CompletosStats(
    val completedAnimes: Int,
    val completedSeasons: Int,
    val watchedEpisodes: Int,
    val episodesWithDuration: Int,
    val estimatedEpisodes: Int,
    val totalWatchedDurationMs: Long,
    val completedAnimeGroups: List<CompletedAnimeGroup>,
    val completedSeasonsList: List<CompletedSeasonEntry>,
)

/**
 * Estatísticas derivadas das tabelas Room existentes, sem migração de schema.
 *
 * Horas assistidas: soma de `durationMs` das linhas `episode_progress` com
 * `isWatched = 1` e `durationMs > 0`; cada linha assistida sem duração salva
 * (marcação manual/legado) entra com [ESTIMATED_EPISODE_DURATION_MS] (24 min)
 * e é contabilizada separadamente em [CompletosStats.estimatedEpisodes].
 *
 * Completas: linhas de `anime_progress` com `isCompleted = 1` (uma por
 * temporada/versão/variantKey). Um anime entra em "animes completos" quando
 * todas as temporadas/versões registradas no Room para ele estão concluídas.
 */
fun buildCompletosStats(
    animeProgress: List<AnimeProgressEntity>,
    episodeProgress: List<EpisodeProgressEntity>,
): CompletosStats {
    val watchedRows = episodeProgress.filter { it.isWatched }
    var totalDurationMs = 0L
    var episodesWithDuration = 0
    var estimatedEpisodes = 0
    for (row in watchedRows) {
        if (row.durationMs > 0L) {
            totalDurationMs += row.durationMs
            episodesWithDuration++
        } else {
            totalDurationMs += ESTIMATED_EPISODE_DURATION_MS
            estimatedEpisodes++
        }
    }

    val watchedCountsByVariant = watchedRows
        .groupBy { Triple(it.source, it.animeKey, it.variantKey) }
        .mapValues { (_, rows) -> rows.map { it.episodeNumber }.distinct().size }

    val groups = animeProgress
        .groupBy { it.source to it.animeKey }
        .mapNotNull { (key, rows) ->
            val completedRows = rows.filter { it.isCompleted }
            if (completedRows.isEmpty()) return@mapNotNull null
            val orderedCompleted = completedRows.sortedByDescending { it.updatedAtEpochMs }
            val seasons = orderedCompleted.mapIndexed { index, row ->
                CompletedSeasonEntry(
                    source = row.source,
                    animeKey = row.animeKey,
                    variantKey = row.variantKey,
                    title = row.title.ifBlank { row.animeUrl },
                    animeUrl = row.animeUrl,
                    coverUrl = row.coverUrl,
                    seasonLabel = seasonLabelFor(row, index, orderedCompleted.size),
                    watchedEpisodes = watchedCountsByVariant[
                        Triple(row.source, row.animeKey, row.variantKey),
                    ] ?: 0,
                    lastEpisodeNumber = row.lastEpisodeNumber,
                    updatedAtEpochMs = row.updatedAtEpochMs,
                )
            }
            CompletedAnimeGroup(
                source = key.first,
                animeKey = key.second,
                title = rows.firstOrNull { it.title.isNotBlank() }?.title
                    ?: rows.firstOrNull()?.animeUrl.orEmpty(),
                coverUrl = rows.firstNotNullOfOrNull { it.coverUrl },
                animeUrl = rows.firstOrNull()?.animeUrl.orEmpty(),
                seasons = seasons,
                registeredSeasons = rows.size,
                completedSeasons = completedRows.size,
                fullyCompleted = rows.isNotEmpty() && rows.all { it.isCompleted },
            )
        }
        .sortedByDescending { group ->
            group.seasons.maxOfOrNull { it.updatedAtEpochMs } ?: 0L
        }

    val completedSeasons = groups.flatMap { it.seasons }
        .sortedByDescending { it.updatedAtEpochMs }

    return CompletosStats(
        completedAnimes = groups.count { it.fullyCompleted },
        completedSeasons = completedSeasons.size,
        watchedEpisodes = watchedRows.size,
        episodesWithDuration = episodesWithDuration,
        estimatedEpisodes = estimatedEpisodes,
        totalWatchedDurationMs = totalDurationMs,
        completedAnimeGroups = groups,
        completedSeasonsList = completedSeasons,
    )
}

private val seasonRegex = Regex(
    "(?i)(\\d+\\s*[ªa]?\\s*temporada|temporada\\s*\\d+|season\\s*\\d+)",
)

private fun seasonLabelFor(
    row: AnimeProgressEntity,
    index: Int,
    totalCompletedSeasons: Int,
): String {
    val sourceHint = when {
        row.variantKey.startsWith("af:") -> "AnimeFire"
        row.variantKey.startsWith("ad:") -> "AnimesDigital"
        row.variantKey.startsWith("fhd:") -> "AnimesFHD"
        else -> row.source
    }
    val fromTitle = seasonRegex.find(row.title)?.value?.trim()
    if (!fromTitle.isNullOrBlank()) {
        return "${fromTitle.replaceFirstChar { it.uppercase() }} • $sourceHint"
    }
    return if (totalCompletedSeasons <= 1) {
        "Temporada/versão completa • $sourceHint"
    } else {
        "Temporada/versão ${index + 1} • $sourceHint"
    }
}

private fun formatWatchedHours(ms: Long): String {
    val totalMinutes = ms.coerceAtLeast(0L) / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return "%dh %02dmin".format(hours, minutes)
}

@Composable
fun CompletosScreen(stats: CompletosStats) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xFF5A189A).copy(alpha = 0.6f)),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0D0B12)),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Estatísticas",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatCell(
                            label = "Animes completos",
                            value = stats.completedAnimes.toString(),
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            label = "Temporadas",
                            value = stats.completedSeasons.toString(),
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            label = "Tempo assistido",
                            value = formatWatchedHours(stats.totalWatchedDurationMs),
                            modifier = Modifier.weight(1.2f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "${stats.watchedEpisodes} episódio(s) assistido(s): " +
                            "${stats.episodesWithDuration} com duração real do Room" +
                            if (stats.estimatedEpisodes > 0) {
                                " + ${stats.estimatedEpisodes} sem duração " +
                                    "(estimativa de 24 min cada)."
                            } else {
                                "."
                            },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Regra das horas: soma de durationMs dos episódios marcados como " +
                            "assistidos; sem durationMs salvo, estimativa de 24 min por episódio. " +
                            "Anime completo = todas as temporadas/versões registradas concluídas.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (stats.completedAnimeGroups.isEmpty()) {
            item {
                Text(
                    "Nenhum anime ou temporada completo ainda. Abra um anime na aba " +
                        "Buscar, escolha a temporada/versão e marque os episódios como assistidos.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        } else {
            item {
                Text(
                    "Completos",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            items(
                items = stats.completedAnimeGroups,
                key = { "${it.source}|${it.animeKey}" },
                contentType = { "completed-anime" },
            ) { group ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFF5A189A).copy(alpha = 0.5f)),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0D0B12)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        CoverImage(
                            group.coverUrl,
                            Modifier
                                .size(52.dp, 72.dp)
                                .clip(RoundedCornerShape(9.dp)),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                group.title,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${group.completedSeasons} de ${group.registeredSeasons} " +
                                    "temporada(s)/versão(ões) concluída(s)",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            group.seasons.forEach { season ->
                                val details = buildList {
                                    add("✓ ${season.seasonLabel}")
                                    if (season.watchedEpisodes > 0) {
                                        add("${season.watchedEpisodes} ep.")
                                    }
                                    if (season.lastEpisodeNumber.isNotBlank()) {
                                        add("último ep. ${season.lastEpisodeNumber}")
                                    }
                                    if (season.updatedAtEpochMs > 0L) {
                                        add(Store.formatDateTime(season.updatedAtEpochMs))
                                    }
                                }.joinToString(" • ")
                                Text(
                                    details,
                                    fontSize = 11.sp,
                                    color = Color(0xFFC77DFF),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (group.fullyCompleted) {
                                Color(0xFF2A1640)
                            } else {
                                Color(0xFF241B2E)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (group.fullyCompleted) Color(0xFFC77DFF) else Color(0xFF7A6A8F),
                            ),
                        ) {
                            Text(
                                if (group.fullyCompleted) "Completo" else "Parcial",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (group.fullyCompleted) {
                                    Color(0xFFE0AAFF)
                                } else {
                                    Color(0xFFD8CCEB)
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF171220),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                value,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFC77DFF),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                label,
                fontSize = 10.sp,
                color = Color(0xFFD8CCEB),
                maxLines = 2,
            )
        }
    }
}
