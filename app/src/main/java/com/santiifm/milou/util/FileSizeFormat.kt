package com.santiifm.milou.util

import java.util.Locale

/** Milou r: "1.4 GB", "820 MB", "96 KB". */
object FileSizeFormat {
    fun format(bytes: Long): String {
        val b = bytes.coerceAtLeast(0)
        return when {
            b >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", b / (1L shl 30).toDouble())
            b >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", b / (1L shl 20).toDouble())
            b >= 1L shl 10 -> String.format(Locale.US, "%.0f KB", b / (1L shl 10).toDouble())
            else -> "$b B"
        }
    }
}
