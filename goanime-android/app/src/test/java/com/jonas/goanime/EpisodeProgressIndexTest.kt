package com.jonas.goanime

import com.jonas.goanime.source.AnimesFhdSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class EpisodeProgressIndexTest {
    @Test
    fun exactVariantTakesPrecedenceOverDefault() {
        val defaultRow = progress(variantKey = "default", isWatched = false)
        val exactRow = progress(variantKey = "season-2", isWatched = true)
        val index = indexEpisodeProgress(listOf(defaultRow, exactRow))

        val result = findEpisodeProgress(
            index = index,
            source = "AnimeFire",
            animeKey = "anime-1",
            episodeNumber = "3",
            variantKey = "season-2",
        )

        assertSame(exactRow, result)
    }

    @Test
    fun defaultVariantIsFallbackWhenExactVariantIsMissing() {
        val defaultRow = progress(variantKey = "default", isWatched = true)
        val index = indexEpisodeProgress(listOf(defaultRow))

        val result = findEpisodeProgress(
            index = index,
            source = "AnimeFire",
            animeKey = "anime-1",
            episodeNumber = "3",
            variantKey = "season-2",
        )

        assertSame(defaultRow, result)
    }

    @Test
    fun missingProgressReturnsNull() {
        val index = indexEpisodeProgress(emptyList())

        val result = findEpisodeProgress(
            index = index,
            source = "AnimeFire",
            animeKey = "anime-1",
            episodeNumber = "3",
            variantKey = "season-2",
        )

        assertNull(result)
    }

    @Test
    fun episodeKeyUsesStableEpisodeIdentity() {
        val episode = episode(number = 2.0, url = "episode-two")
        val otherEpisode = episode(number = 3.0, url = "episode-three")

        assertEquals(
            "${episode.sourceId}|episode-two|2|${episode.id}",
            episodeItemKey(episode, fallbackSource = "fallback-source"),
        )
        org.junit.Assert.assertNotEquals(
            episodeItemKey(episode, fallbackSource = "fallback-source"),
            episodeItemKey(otherEpisode, fallbackSource = "fallback-source"),
        )
    }

    @Test
    fun episodeReferencesPreserveSourceOrder() {
        val episodes = listOf(
            episode(number = 3.0, url = "three"),
            episode(number = 1.0, url = "one"),
        )

        assertEquals(
            listOf(EpisodeRef("3", "three"), EpisodeRef("1", "one")),
            buildEpisodeRefs(episodes),
        )
    }

    @Test
    fun previousEpisodeReferencesExcludeCurrentAndFollowingAndDeduplicateUrls() {
        val episodes = listOf(
            episode(number = 3.0, url = "three"),
            episode(number = 1.0, url = "one"),
            episode(number = 2.0, url = "two"),
            episode(number = 2.5, url = "two"),
            episode(number = 4.0, url = "four"),
        )

        assertEquals(
            listOf(EpisodeRef("1", "one"), EpisodeRef("2", "two")),
            previousEpisodeRefs(episodes, currentNumber = 3.0),
        )
    }

    private fun episode(number: Double, url: String) = AnimesFhdSource.EpisodeItem(
        id = number.toLong(),
        number = number,
        title = "Episode $number",
        aired = "",
        episodeUrl = url,
    )

    private fun progress(variantKey: String, isWatched: Boolean) = EpisodeProgressEntity(
        source = "AnimeFire",
        animeKey = "anime-1",
        episodeNumber = "3",
        variantKey = variantKey,
        episodeUrl = "episode-$variantKey",
        isWatched = isWatched,
    )
}
