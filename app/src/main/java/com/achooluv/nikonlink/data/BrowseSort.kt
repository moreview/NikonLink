package com.achooluv.nikonlink.data

import java.util.Locale

/** Persisted ordering rule shared by the Browse page and Settings. */
enum class BrowseSort(val key: String, val label: String) {
    NEWEST_FIRST("newest_first", "时间：新 → 旧"),
    OLDEST_FIRST("oldest_first", "时间：旧 → 新"),
    NAME_ASC("name_asc", "文件名：A → Z"),
    NAME_DESC("name_desc", "文件名：Z → A");

    /** Sorts camera or phone media while keeping missing timestamps at the end. */
    fun <T> sort(
        items: List<T>,
        timeOf: (T) -> Long?,
        nameOf: (T) -> String,
    ): List<T> = when (this) {
        NEWEST_FIRST -> items.sortedWith(
            compareByDescending<T> { timeOf(it) ?: Long.MIN_VALUE }
                .thenBy { nameOf(it).lowercase(Locale.ROOT) },
        )
        OLDEST_FIRST -> items.sortedWith(
            compareBy<T> { timeOf(it) ?: Long.MAX_VALUE }
                .thenBy { nameOf(it).lowercase(Locale.ROOT) },
        )
        NAME_ASC -> items.sortedWith(
            compareBy<T> { nameOf(it).lowercase(Locale.ROOT) }
                .thenByDescending { timeOf(it) ?: Long.MIN_VALUE },
        )
        NAME_DESC -> items.sortedWith(
            compareByDescending<T> { nameOf(it).lowercase(Locale.ROOT) }
                .thenByDescending { timeOf(it) ?: Long.MIN_VALUE },
        )
    }

    companion object {
        val DEFAULT = NEWEST_FIRST

        fun from(key: String?): BrowseSort =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
