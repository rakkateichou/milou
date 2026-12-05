package com.santiifm.milou.core.torrent

/**
 * Milou r: the metadata of torrents whose handle was let go, by magnet. A torrent leaves the session when its last
 * download finishes (that also deletes its part file); with its metadata remembered, the next download from it adds
 * the torrent straight away instead of waiting for the metadata from peers again (up to 20 s, or a timeout).
 *
 * The least recently used goes first once more than [capacity] torrents are remembered (a ROM set's metadata is up to
 * a few MB).
 */
class TorrentMetadataMemory<T : Any>(private val capacity: Int = 8) {
    private val entries = object : LinkedHashMap<String, T>(capacity + 1, 1f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>): Boolean = size > capacity
    }

    @Synchronized
    fun remember(key: String, metadata: T) {
        entries[key] = metadata
    }

    @Synchronized
    fun recall(key: String): T? = entries[key]
}
