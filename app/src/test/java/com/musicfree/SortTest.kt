package com.musicfree

import org.junit.Assert.assertEquals
import org.junit.Test

/** Run: ./gradlew testDebugUnitTest */
class SortTest {
    private val songs = listOf(
        Song(1, "zapato", "Beret", null, 200_000, dateAdded = 100),
        Song(2, "Álvaro", "Mio", "B", 100_000, dateAdded = 300),
        Song(3, "beso", "Ana", "A", 300_000, dateAdded = 200),
    )
    private fun ids(list: List<Song>) = list.map { it.id }

    @Test fun recentNewestFirst() = assertEquals(listOf(2L, 3L, 1L), ids(songs.sortSongs(SortBy.RECENT, descending = true)))
    @Test fun recentOldestFirst() = assertEquals(listOf(1L, 3L, 2L), ids(songs.sortSongs(SortBy.RECENT, descending = false)))
    @Test fun titleIgnoresAccentsAndCase() = assertEquals(listOf(2L, 3L, 1L), ids(songs.sortSongs(SortBy.TITLE, descending = false)))
    @Test fun titleZtoA() = assertEquals(listOf(1L, 3L, 2L), ids(songs.sortSongs(SortBy.TITLE, descending = true)))
    @Test fun byArtist() = assertEquals(listOf(3L, 1L, 2L), ids(songs.sortSongs(SortBy.ARTIST, descending = false)))
    @Test fun byDuration() = assertEquals(listOf(2L, 1L, 3L), ids(songs.sortSongs(SortBy.DURATION, descending = false)))
    @Test fun customKeepsOrReversesPlaylistOrder() {
        assertEquals(listOf(1L, 2L, 3L), ids(songs.sortSongs(SortBy.CUSTOM, descending = false)))
        assertEquals(listOf(3L, 2L, 1L), ids(songs.sortSongs(SortBy.CUSTOM, descending = true)))
    }
    @Test fun groupsAlphabeticalWhenSortingByText() =
        assertEquals(listOf("Ana", "Beret", "Mio"), songs.sortSongs(SortBy.TITLE, false).groupSorted(SortBy.TITLE, false) { it.artist }.keys.toList())
    @Test fun groupsNewestFirstWhenSortingByDate() =
        assertEquals(listOf("Mio", "Ana", "Beret"), songs.sortSongs(SortBy.RECENT, true).groupSorted(SortBy.RECENT, true) { it.artist }.keys.toList())
}
