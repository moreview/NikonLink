package com.achooluv.nikonlink.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseSortTest {
    private data class Item(val name: String, val time: Long?)

    private val items = listOf(
        Item("DSC_0010.JPG", 20L),
        Item("DSC_0002.JPG", null),
        Item("DSC_0001.JPG", 10L),
    )

    @Test
    fun parsesStoredKeyAndFallsBackToNewest() {
        assertEquals(BrowseSort.NAME_ASC, BrowseSort.from(BrowseSort.NAME_ASC.key))
        assertEquals(BrowseSort.DEFAULT, BrowseSort.from("unknown"))
        assertEquals(BrowseSort.DEFAULT, BrowseSort.from(null))
    }

    @Test
    fun sortsByTimeNewestAndOldestWithMissingLast() {
        assertEquals(
            listOf("DSC_0010.JPG", "DSC_0001.JPG", "DSC_0002.JPG"),
            BrowseSort.NEWEST_FIRST.sort(items, { it.time }, { it.name }).map { it.name },
        )
        assertEquals(
            listOf("DSC_0001.JPG", "DSC_0010.JPG", "DSC_0002.JPG"),
            BrowseSort.OLDEST_FIRST.sort(items, { it.time }, { it.name }).map { it.name },
        )
    }

    @Test
    fun sortsByFileNameInBothDirections() {
        assertEquals(
            listOf("DSC_0001.JPG", "DSC_0002.JPG", "DSC_0010.JPG"),
            BrowseSort.NAME_ASC.sort(items, { it.time }, { it.name }).map { it.name },
        )
        assertEquals(
            listOf("DSC_0010.JPG", "DSC_0002.JPG", "DSC_0001.JPG"),
            BrowseSort.NAME_DESC.sort(items, { it.time }, { it.name }).map { it.name },
        )
    }
}
