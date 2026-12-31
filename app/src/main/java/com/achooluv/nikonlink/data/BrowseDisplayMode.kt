package com.achooluv.nikonlink.data

/** Persisted layout used by both camera and phone libraries in Browse. */
enum class BrowseDisplayMode(val key: String, val label: String) {
    CAROUSEL("carousel", "单图轮播"),
    GRID("grid", "网格"),
    LIST("list", "列表");

    companion object {
        val DEFAULT = GRID

        fun from(key: String?): BrowseDisplayMode =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
