package com.achooluv.nikonlink.data

/**
 * Where downloaded camera media is published in Android's shared storage.
 *
 * MediaStore's RELATIVE_PATH only accepts a small set of top-level directories.
 * Presets keep the common choices one tap away; CUSTOM accepts either a full
 * relative path such as "Pictures/Trips/2026" or a folder name, which is placed
 * under Pictures.
 */
enum class DownloadLocation(val key: String, val title: String) {
    PICTURES("pictures", "相册默认"),
    DCIM("dcim", "相机胶卷"),
    DOWNLOADS("downloads", "下载目录"),
    CUSTOM("custom", "自定义");

    fun imagePath(customPath: String): String = when (this) {
        PICTURES -> "Pictures/NikonLink"
        DCIM -> "DCIM/NikonLink"
        DOWNLOADS -> "Downloads/NikonLink"
        CUSTOM -> normalizeMediaFolder(customPath) ?: DEFAULT_CUSTOM_PATH
    }

    fun videoPath(customPath: String): String = when (this) {
        PICTURES -> "Movies/NikonLink"
        CUSTOM -> normalizeMediaFolder(customPath) ?: "Movies/NikonLink"
        else -> imagePath(customPath)
    }

    fun summary(customPath: String): String = when (this) {
        PICTURES -> "Pictures/NikonLink · Movies/NikonLink"
        DCIM -> "DCIM/NikonLink"
        DOWNLOADS -> "Downloads/NikonLink"
        CUSTOM -> normalizeMediaFolder(customPath) ?: "未设置（暂用 Pictures / Movies）"
    }

    companion object {
        const val DEFAULT_CUSTOM_PATH = "Pictures/NikonLink"

        fun from(value: String?): DownloadLocation =
            entries.firstOrNull { it.key == value } ?: PICTURES
    }
}

private val MEDIA_ROOTS = mapOf(
    "pictures" to "Pictures",
    "dcim" to "DCIM",
    "downloads" to "Downloads",
    "movies" to "Movies",
)

private val INVALID_FOLDER_CHARS = setOf(':', '*', '?', '"', '<', '>', '|')

/**
 * Normalizes a user-entered MediaStore relative folder.
 *
 * Accepts "Pictures/Trips", "DCIM/NikonLink", "Downloads/NikonLink" or a bare
 * folder name (placed under Pictures). Rejects traversal and characters that
 * MediaStore / filesystems do not allow. Returns null when nothing usable is
 * present so callers can fall back to a safe default.
 */
internal fun normalizeMediaFolder(raw: String): String? {
    val cleaned = raw.trim().replace('\\', '/').trim('/')
    if (cleaned.isEmpty()) return null
    val parts = cleaned.split('/').map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.isEmpty() || parts.size > 8) return null
    if (parts.any { part ->
            part.length > 64 || part == "." || part == ".." ||
                part.any { it in INVALID_FOLDER_CHARS || it.code < 0x20 }
        }
    ) return null

    val root = MEDIA_ROOTS[parts.first().lowercase()]
    val rest = if (root != null) parts.drop(1) else parts
    if (rest.isEmpty()) return null
    return (listOf(root ?: "Pictures") + rest).joinToString("/")
}
