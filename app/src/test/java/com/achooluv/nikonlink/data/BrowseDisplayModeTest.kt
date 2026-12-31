package com.achooluv.nikonlink.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseDisplayModeTest {
    @Test
    fun parsesStoredKeyAndFallsBackToGrid() {
        assertEquals(BrowseDisplayMode.LIST, BrowseDisplayMode.from(BrowseDisplayMode.LIST.key))
        assertEquals(BrowseDisplayMode.CAROUSEL, BrowseDisplayMode.from("carousel"))
        assertEquals(BrowseDisplayMode.DEFAULT, BrowseDisplayMode.from("unknown"))
        assertEquals(BrowseDisplayMode.DEFAULT, BrowseDisplayMode.from(null))
    }
}
