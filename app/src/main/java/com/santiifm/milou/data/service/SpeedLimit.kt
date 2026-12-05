package com.santiifm.milou.data.service

import kotlin.math.roundToLong

/**
 * Milou r: the "Limit download speed" setting (`SettingsRepository.limitSpeed`) for what downloads. Settings shows and
 * stores it in KB/s (its slider goes from 1 to 1000; at 0 it stores infinity); infinity, 0 or less is no limit.
 */
object SpeedLimit {
    /**
     * libtorrent's `download_rate_limit` for the setting [kbs]: bytes per second (KB = 1024 bytes, as the app's
     * speeds and sizes count), 0 for no limit. The limit is the whole session's, shared by every torrent.
     */
    fun torrentBytesPerSecond(kbs: Float): Int =
        if (!kbs.isFinite() || kbs <= 0f) 0
        else (kbs.toDouble() * 1024).roundToLong().coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()

    /**
     * The limit DownloadSpeedController holds an HTTP download to for the setting [kbs]: MB/s (1 MB = 1024 KB), as its
     * measured speed is; infinity for no limit. DownloadService used to give it the setting as it is, in KB/s, so it
     * only slowed a download that went faster than 272 MB/s when Settings said 272 KB/s: never.
     */
    fun httpMbPerSecond(kbs: Float): Float =
        if (!kbs.isFinite() || kbs <= 0f) Float.POSITIVE_INFINITY else kbs / 1024f
}
