package com.achooluv.nikonlink.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadLocationTest {

    @Test
    fun normalizesSafeMediaStoreFolders() {
        assertEquals("Pictures/NikonLink", normalizeMediaFolder("Pictures/NikonLink"))
        assertEquals("Pictures/NikonLink", normalizeMediaFolder(" Pictures\\NikonLink/ "))
        assertEquals("Pictures/Trips/2026", normalizeMediaFolder("pictures/Trips/2026"))
        assertEquals("Pictures/My Album", normalizeMediaFolder("My Album"))
        assertEquals("DCIM/NikonLink", normalizeMediaFolder("DCIM/NikonLink"))
        assertEquals("Downloads/NikonLink", normalizeMediaFolder("downloads/NikonLink"))
    }

    @Test
    fun rejectsTraversalEmptyAndInvalidSegments() {
        assertNull(normalizeMediaFolder(""))
        assertNull(normalizeMediaFolder("   "))
        assertNull(normalizeMediaFolder("Pictures"))
        assertNull(normalizeMediaFolder("../secret"))
        assertNull(normalizeMediaFolder("Pictures/../secret"))
        assertNull(normalizeMediaFolder("Pictures/bad:name"))
        assertNull(normalizeMediaFolder("Pictures/" + "x".repeat(65)))
    }

    @Test
    fun presetsResolveToStableMediaStorePaths() {
        assertEquals("Pictures/NikonLink", DownloadLocation.PICTURES.imagePath(""))
        assertEquals("Movies/NikonLink", DownloadLocation.PICTURES.videoPath(""))
        assertEquals("DCIM/NikonLink", DownloadLocation.DCIM.imagePath(""))
        assertEquals("DCIM/NikonLink", DownloadLocation.DCIM.videoPath(""))
        assertEquals("Downloads/NikonLink", DownloadLocation.DOWNLOADS.videoPath(""))
        assertEquals("Pictures/Trips", DownloadLocation.CUSTOM.imagePath("Trips/"))
        assertEquals("Pictures/NikonLink", DownloadLocation.CUSTOM.imagePath("../bad"))
        assertEquals("Movies/NikonLink", DownloadLocation.CUSTOM.videoPath("../bad"))
        assertEquals(DownloadLocation.CUSTOM, DownloadLocation.from(DownloadLocation.CUSTOM.key))
        assertEquals(DownloadLocation.PICTURES, DownloadLocation.from("unknown"))
    }
}
