package com.santiifm.milou.data.local.entity

import com.santiifm.milou.core.naming.RomInfo
import com.santiifm.milou.core.naming.RomName

/** The parsed-name columns of a catalog file, from its file name. */
fun DownloadableFileEntity.withRomInfo(contentType: String? = null): DownloadableFileEntity {
    val info = RomName.parse(leafName)
    return copy(
        name = info.baseName,
        fileExtension = fileExtension.ifEmpty { info.extension },
        title = info.title,
        displayTitle = info.displayTitle,
        nameKey = info.nameKey,
        regions = joinBars(info.regions),
        languages = joinBars(info.languages),
        flags = info.flags,
        disc = info.disc,
        regionRank = info.regionRank,
        contentType = contentType ?: this.contentType,
    )
}

fun joinBars(values: List<String>): String = if (values.isEmpty()) "" else values.joinToString("|", "|", "|")

fun splitBars(value: String): List<String> = value.split('|').filter { it.isNotEmpty() }

val DownloadableFileEntity.romInfo: RomInfo get() = RomName.parse(leafName)

/**
 * The file's own name: torrent entries store it as is; HTTP sources store the URL-encoded link, which is decoded.
 */
val DownloadableFileEntity.leafName: String
    get() = leafNameOf(fileName, torrentMagnet != null || downloadUrl.startsWith("magnet:"))

fun leafNameOf(fileName: String, isTorrent: Boolean): String {
    val leaf = fileName.substringAfterLast('/')
    if (isTorrent || !leaf.contains('%')) return leaf
    return try {
        java.net.URLDecoder.decode(leaf.replace("+", "%2B"), "UTF-8")
    } catch (_: Exception) {
        leaf
    }
}
