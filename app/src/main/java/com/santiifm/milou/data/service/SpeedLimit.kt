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
}
