package dev.mjahome

import java.io.File
import java.util.Locale

/**
 * Disk-space rules for the app catalog.
 *
 * Catalog entries carry a human label such as "≈ 900 MB". A fresh install needs that much free
 * space plus room for the copies an installer stages while it works (uv's wheel cache, image
 * layers, unpacked archives), and checking that up front keeps a full phone from failing deep
 * inside a script with a bare "No space left on device" after a long download.
 */
object AppsCore {
    private val SIZE = Regex("""(\d+(?:[.,]\d+)?)\s*(B|KB|MB|GB|TB)""", RegexOption.IGNORE_CASE)
    private val UNITS = mapOf("B" to 0, "KB" to 1, "MB" to 2, "GB" to 3, "TB" to 4)

    /** Parses a catalog size label like "≈ 900 MB" into bytes; null when it has no size. */
    fun sizeBytes(label: String?): Long? {
        val match = SIZE.find(label ?: return null) ?: return null
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val shift = UNITS[match.groupValues[2].uppercase()] ?: return null
        return (value * (1L shl (10 * shift))).toLong()
    }

    /**
     * Free space a fresh install needs. The catalog label is the settled size; installers
     * briefly hold a second copy of what they download, so ask for a fifth more (or 128 MB on
     * small apps, where the fixed overhead of packages and temporary files dominates).
     */
    fun neededFreeBytes(sizeBytes: Long): Long = sizeBytes + maxOf(sizeBytes / 5, 128L shl 20)

    /** The message shown when an install is refused for lack of space. */
    fun notEnoughSpace(name: String, neededBytes: Long, freeBytes: Long): String =
        "$name needs about ${formatBytes(neededBytes)} free to install, but only " +
            "${formatBytes(freeBytes)} is available. Free up space on the phone, then try again."

    /**
     * Bytes an installer frees by deleting [dir] before writing the new copy. A failed attempt
     * leaves a partial venv that the next run removes, so it counts as available space.
     */
    fun directoryBytes(dir: File): Long =
        if (!dir.isDirectory) 0L
        else dir.walkTopDown()
            .onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }
            .filter { it.isFile }
            .sumOf { it.length() }

    /** Compact byte sizes for logs, e.g. "1.1 GB" or "753 MB". */
    fun formatBytes(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.ROOT, "%.1f GB", bytes / 1073741824.0)
        bytes >= 1L shl 20 -> "${bytes shr 20} MB"
        bytes >= 1L shl 10 -> "${bytes shr 10} KB"
        else -> "$bytes B"
    }
}
