package com.jonas.goanime

internal data class EpisodeProgressKey(
    val source: String,
    val animeKey: String,
    val episodeNumber: String,
    val variantKey: String,
)

internal fun indexEpisodeProgress(
    rows: List<EpisodeProgressEntity>,
): Map<EpisodeProgressKey, EpisodeProgressEntity> = rows.associateBy { row ->
    EpisodeProgressKey(
        source = row.source,
        animeKey = row.animeKey,
        episodeNumber = row.episodeNumber,
        variantKey = row.variantKey,
    )
}

internal fun findEpisodeProgress(
    index: Map<EpisodeProgressKey, EpisodeProgressEntity>,
    source: String,
    animeKey: String,
    episodeNumber: String,
    variantKey: String,
): EpisodeProgressEntity? = index[
    EpisodeProgressKey(source, animeKey, episodeNumber, variantKey),
] ?: index[EpisodeProgressKey(source, animeKey, episodeNumber, "default")]
