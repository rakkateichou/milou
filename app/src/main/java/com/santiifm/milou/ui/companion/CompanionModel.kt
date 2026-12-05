package com.santiifm.milou.ui.companion

import android.view.Display
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.service.DownloadKey
import com.santiifm.milou.data.service.key
import com.santiifm.milou.ui.navigation.NavRoutes
import com.santiifm.milou.ui.screens.browse.BROWSE_HINT
import com.santiifm.milou.ui.screens.browse.SEARCH_HINT
import com.santiifm.milou.util.FileSizeFormat
import java.util.Locale

/*
 * Milou r: the second-screen companion's rules, as plain functions (no Android objects, so they're tested on the
 * JVM). The Display constants below are compile-time constants.
 */

/** A display as [pickCompanionDisplay] sees it. [flags] and [state] are Display's. */
data class CandidateDisplay(val id: Int, val flags: Int, val state: Int)

/**
 * Display.FLAG_TRUSTED (hidden API): the system's own displays. Wi-Fi casts and displays apps make don't have it,
 * and on Android 10 nothing does, so the companion never shows there.
 */
const val FLAG_TRUSTED = 1 shl 7

/**
 * The display the companion goes on: a trusted presentation display that is on and isn't Milou r's own (on the
 * Thor, the bottom screen, display 4). The lowest id when there are several; null when there is none.
 */
fun pickCompanionDisplay(displays: List<CandidateDisplay>, ownDisplayId: Int): Int? =
    displays.filter {
        it.flags and Display.FLAG_PRESENTATION != 0 &&
            it.flags and Display.FLAG_PRIVATE == 0 &&
            it.flags and FLAG_TRUSTED != 0 &&
            it.state != Display.STATE_OFF &&
            it.id != ownDisplayId
    }.minOfOrNull { it.id }

/** The page on top, as the companion's header names it. */
enum class CompanionPage(val title: String) {
    BROWSE("Browse"), DETAILS("Game"), DOWNLOADS("Downloads"), SOURCES("Sources"), SETTINGS("Settings"), ABOUT("About"),
}

/** [route] is the destination's route pattern (`details/{id}` for a game's page); null before the first page. */
fun pageOf(route: String?): CompanionPage = when (route) {
    null, NavRoutes.Home.route -> CompanionPage.BROWSE
    NavRoutes.Details.route -> CompanionPage.DETAILS
    NavRoutes.Downloads.route -> CompanionPage.DOWNLOADS
    NavRoutes.Sources.route -> CompanionPage.SOURCES
    NavRoutes.Settings.route -> CompanionPage.SETTINGS
    NavRoutes.Contact.route -> CompanionPage.ABOUT
    else -> CompanionPage.BROWSE
}

/** The controller's way around the page on top, for the band at the bottom of the companion. */
fun legendFor(page: CompanionPage, searchFocused: Boolean, filtersOpen: Boolean): String = when (page) {
    CompanionPage.BROWSE -> when {
        searchFocused -> SEARCH_HINT // B in the field goes to the results even with the filters open
        filtersOpen -> "A toggle · B or X closes filters"
        else -> BROWSE_HINT
    }
    CompanionPage.DETAILS -> "A choose · B back to results"
    else -> "A choose · B back"
}

/** What a game's main hold button does. */
enum class GameAction(val label: String) {
    DOWNLOAD("Hold to download & install"),
    DOWNLOAD_AGAIN("Hold to download again"),
    CANCEL("Hold to stop"),
    RETRY("Hold to retry"),
    /** Copying into the library: nothing to do but wait. */
    BUSY("Installing…"),
}

fun gameAction(inLibrary: Boolean, download: DownloadItemModel?): GameAction = when (download?.status) {
    null -> if (inLibrary) GameAction.DOWNLOAD_AGAIN else GameAction.DOWNLOAD
    DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.UNZIPPING -> GameAction.CANCEL
    DownloadStatus.COPYING -> GameAction.BUSY
    DownloadStatus.FAILED, DownloadStatus.STOPPED -> GameAction.RETRY
    DownloadStatus.COMPLETED -> GameAction.DOWNLOAD_AGAIN
}

/** Whether [action] still fits the download's state now (a hold takes 600 ms; the download may have moved on). */
fun stillApplies(action: GameAction, download: DownloadItemModel?): Boolean = when (action) {
    GameAction.DOWNLOAD, GameAction.DOWNLOAD_AGAIN -> download == null || download.status == DownloadStatus.COMPLETED
    GameAction.CANCEL -> download?.status == DownloadStatus.QUEUED || download?.status == DownloadStatus.DOWNLOADING ||
        download?.status == DownloadStatus.UNZIPPING
    GameAction.RETRY -> download?.status == DownloadStatus.FAILED || download?.status == DownloadStatus.STOPPED
    GameAction.BUSY -> false
}

enum class StatusTone { NORMAL, BUSY, GOOD, ERROR, MUTED }

/**
 * A game's state in one line, worded as on its page on top. [detail] goes after [text] and is shortened in the
 * middle when it doesn't fit (a library path). [progress] is set while busy.
 */
data class StatusLine(
    val text: String,
    val detail: String? = null,
    val tone: StatusTone = StatusTone.NORMAL,
    val progress: Float? = null,
)

/**
 * [firstPath]: the game's first file in the library, relative to the library root's parent ("ROMs/gba/..."), when
 * known. [addedOutside]: in the library, but Milou r didn't put it there.
 */
fun statusLine(download: DownloadItemModel?, inLibrary: Boolean, firstPath: String?, addedOutside: Boolean): StatusLine {
    if (download != null) {
        when (download.status) {
            // A queued download reads as one at 0 %, as before it had its own status: the old screens get no new wording.
            DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING ->
                return StatusLine(downloadingText(download), tone = StatusTone.BUSY, progress = download.progress)
            DownloadStatus.UNZIPPING -> return StatusLine("Extracting…", tone = StatusTone.BUSY, progress = download.progress)
            DownloadStatus.COPYING -> return StatusLine("Installing…", tone = StatusTone.BUSY, progress = download.progress)
            DownloadStatus.FAILED -> return StatusLine("Failed: ${download.message ?: "unknown error"}", tone = StatusTone.ERROR)
            DownloadStatus.STOPPED -> return StatusLine("Stopped", tone = StatusTone.MUTED)
            DownloadStatus.COMPLETED -> download.message?.let { return StatusLine(it, tone = StatusTone.GOOD) }
        }
    }
    return if (inLibrary) {
        StatusLine("✓ In your library", detail = if (addedOutside) "Added outside Milou r" else firstPath, tone = StatusTone.GOOD)
    } else {
        StatusLine("Not in your library", tone = StatusTone.MUTED)
    }
}

/** A download in a queue list, where there's no game to be "in the library". */
fun queueStatusLine(item: DownloadItemModel): StatusLine =
    if (item.status == DownloadStatus.COMPLETED) StatusLine(item.message ?: "Done", tone = StatusTone.GOOD)
    else statusLine(item, inLibrary = false, firstPath = null, addedOutside = false)

/** "62% · 3.1 MB/s": a download's state in a few characters, for the compact strips. */
fun shortStatus(item: DownloadItemModel): String {
    val percent = "${(item.progress * 100).toInt()}%"
    return when (item.status) {
        DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> "$percent · ${formatSpeed(item.downloadSpeed)}"
        DownloadStatus.UNZIPPING -> "Extracting $percent"
        DownloadStatus.COPYING -> "Installing $percent"
        DownloadStatus.FAILED -> "Failed"
        DownloadStatus.STOPPED -> "Stopped"
        DownloadStatus.COMPLETED -> "Done"
    }
}

/** "Downloading 62% · 3.4 MB/s · 41 of 66 MB" (the part after the speed when the size is known). */
private fun downloadingText(d: DownloadItemModel): String {
    val base = "Downloading ${(d.progress * 100).toInt()}% · ${formatSpeed(d.downloadSpeed)}"
    return if (d.fileSize > 0 && d.downloadedBytes > 0) "$base · ${bytesOf(d.downloadedBytes, d.fileSize)}" else base
}

fun formatSpeed(mbPerSecond: Float): String = String.format(Locale.US, "%.1f MB/s", mbPerSecond)

/** "41 of 66 MB", or "820 KB of 1.2 GB" when the units differ. */
fun bytesOf(done: Long, total: Long): String {
    val a = FileSizeFormat.format(done)
    val b = FileSizeFormat.format(total)
    val unit = b.substringAfterLast(' ')
    return if (a.substringAfterLast(' ') == unit) "${a.substringBeforeLast(' ')} of $b" else "$a of $b"
}

/** Downloading, extracting or copying: what the downloads badge counts. A queued download isn't active yet. */
fun isActive(status: DownloadStatus) =
    status == DownloadStatus.DOWNLOADING || status == DownloadStatus.UNZIPPING || status == DownloadStatus.COPYING

/** Active or waiting its turn: shown with a progress bar. */
fun isBusy(status: DownloadStatus) = isActive(status) || status == DownloadStatus.QUEUED

/** The number on the downloads badge. */
fun activeCount(list: List<DownloadItemModel>) = list.count { isActive(it.status) }

/** The Downloads page's figures. */
data class DownloadTotals(
    /** MB/s, over the items downloading. */
    val speed: Float = 0f,
    /** Downloading, extracting or copying (as the badge on top counts). */
    val active: Int = 0,
    /** Waiting their turn. */
    val queued: Int = 0,
    /**
     * Over the active and queued items: bytes downloaded (extracting and copying ones count whole) and their total
     * size. A queued item counts as one at 0 %, as it did when it waited as DOWNLOADING.
     */
    val doneBytes: Long = 0,
    val totalBytes: Long = 0,
    /** Seconds until the downloading and queued items finish at this speed; null when nothing is moving. */
    val etaSeconds: Long? = null,
    val done: Int = 0,
    val failed: Int = 0,
    val stopped: Int = 0,
)

fun downloadTotals(list: List<DownloadItemModel>): DownloadTotals {
    var speed = 0f
    var remaining = 0L
    var doneBytes = 0L
    var totalBytes = 0L
    for (d in list) {
        when (d.status) {
            DownloadStatus.DOWNLOADING -> {
                speed += d.downloadSpeed
                remaining += (d.fileSize - d.downloadedBytes).coerceAtLeast(0)
                doneBytes += if (d.fileSize > 0) d.downloadedBytes.coerceAtMost(d.fileSize) else d.downloadedBytes
                totalBytes += d.fileSize
            }
            DownloadStatus.QUEUED -> {
                remaining += d.fileSize.coerceAtLeast(0)
                totalBytes += d.fileSize
            }
            DownloadStatus.UNZIPPING, DownloadStatus.COPYING -> {
                doneBytes += d.fileSize
                totalBytes += d.fileSize
            }
            else -> {}
        }
    }
    // downloadSpeed is in MiB/s (DownloadSpeedController).
    val eta = if (speed > 0f) (remaining / (speed * 1024f * 1024f)).toLong() else null
    return DownloadTotals(
        speed = speed,
        active = activeCount(list),
        queued = list.count { it.status == DownloadStatus.QUEUED },
        doneBytes = doneBytes,
        totalBytes = totalBytes,
        etaSeconds = eta,
        done = list.count { it.status == DownloadStatus.COMPLETED },
        failed = list.count { it.status == DownloadStatus.FAILED },
        stopped = list.count { it.status == DownloadStatus.STOPPED },
    )
}

/** "—" when nothing is moving; "45 s", "12 min", "2 h 05 min". */
fun formatEta(seconds: Long?): String = when {
    seconds == null -> "—"
    seconds < 60 -> "$seconds s"
    seconds < 3600 -> "${(seconds + 30) / 60} min"
    else -> String.format(Locale.US, "%d h %02d min", seconds / 3600, seconds % 3600 / 60)
}

/** "Free 112 GB · Limit none · 3 at a time". [limitKbs] is the speed limit setting (infinite: none). */
fun storageLine(freeBytes: Long?, limitKbs: Float, concurrent: Int): String {
    val limit = if (limitKbs.isInfinite() || limitKbs <= 0f) "none" else "${limitKbs.toInt()} KB/s"
    return listOfNotNull(freeBytes?.let { "Free ${FileSizeFormat.format(it)}" }, "Limit $limit", "$concurrent at a time")
        .joinToString(" · ")
}

/**
 * The download queue as the companion lists it: active first, then queued ones in their order, failed, stopped, and
 * finished ones newest first. [exclude] leaves one download out (the game already shown above the list).
 */
fun queueOrder(list: List<DownloadItemModel>, exclude: DownloadKey? = null, max: Int = Int.MAX_VALUE): List<DownloadItemModel> {
    val items = list.filter { it.key != exclude }
    fun rank(s: DownloadStatus) = when (s) {
        DownloadStatus.DOWNLOADING, DownloadStatus.UNZIPPING, DownloadStatus.COPYING -> 0
        DownloadStatus.QUEUED -> 1
        DownloadStatus.FAILED -> 2
        DownloadStatus.STOPPED -> 3
        DownloadStatus.COMPLETED -> 4
    }
    // The tracker adds new entries at the end: reversed, the finished ones come newest first.
    val open = items.filter { it.status != DownloadStatus.COMPLETED }
        .sortedWith(compareBy({ rank(it.status) }, { it.queuePosition }))
    val finished = items.filter { it.status == DownloadStatus.COMPLETED }.asReversed()
    return (open + finished).take(max)
}

/** The downloads worth a glance from the Browse page: what's running and what failed. */
fun needsAttention(item: DownloadItemModel) = isBusy(item.status) || item.status == DownloadStatus.FAILED
