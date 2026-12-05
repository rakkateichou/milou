package com.santiifm.milou.data.model

import com.santiifm.milou.R

enum class DownloadStatus {
    DOWNLOADING,
    COPYING,
    UNZIPPING,
    COMPLETED,
    FAILED,
    STOPPED,
    // Milou r: waiting for its turn (a free download slot, then a short start delay); see DownloadQueue.
    QUEUED
}

data class StatusAssets(
    val currentStatusIcon: Int,
    val availableStatusIcons: IntArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as StatusAssets

        if (currentStatusIcon != other.currentStatusIcon) return false
        if (!availableStatusIcons.contentEquals(other.availableStatusIcons)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = currentStatusIcon
        result = 31 * result + availableStatusIcons.contentHashCode()
        return result
    }
}

data class DownloadItemModel(
    val name: String,
    val fileName: String,
    val downloadSpeed: Float, // MB/s
    val progress: Float, // 0f..1f
    val fileSize: Long, // bytes
    val downloadedBytes: Long = 0L, // bytes downloaded so far
    val status: DownloadStatus,
    // Milou r: where it was installed, or why it failed.
    val message: String? = null,
    val consoleId: String = "",
    // Milou r: with consoleId and fileName, which download this is (see DownloadKey), and its place in line while
    // QUEUED (1 starts next; 0 otherwise).
    val source: String = "GAME",
    val queuePosition: Int = 0,
)
fun DownloadItemModel.getStatusAssets(): StatusAssets = when (status) {
    // Milou r: a queued download shows as one that hasn't started yet, as it did before it had its own status.
    DownloadStatus.QUEUED,
    DownloadStatus.DOWNLOADING ->
        StatusAssets(
            currentStatusIcon = R.drawable.ic_arrow_down,
            availableStatusIcons = intArrayOf(
                R.drawable.ic_stop
            )
        )
    DownloadStatus.COPYING ->
        StatusAssets(
            currentStatusIcon = R.drawable.ic_folder,
            availableStatusIcons = intArrayOf()
        )
    DownloadStatus.UNZIPPING ->
        StatusAssets(
            currentStatusIcon = R.drawable.ic_extract,
            availableStatusIcons = intArrayOf(
                R.drawable.ic_stop
            )
        )
    DownloadStatus.COMPLETED ->
        StatusAssets(
            currentStatusIcon = R.drawable.ic_arrow_up,
            availableStatusIcons = intArrayOf(
                R.drawable.ic_retry,
                R.drawable.ic_trash
            )
        )
    DownloadStatus.FAILED ->
        StatusAssets(
            currentStatusIcon = R.drawable.ic_error,
            availableStatusIcons = intArrayOf(
                R.drawable.ic_retry,
                R.drawable.ic_trash
            )
        )
    DownloadStatus.STOPPED ->
        StatusAssets(
            currentStatusIcon = R.drawable.ic_stop,
            availableStatusIcons = intArrayOf(
                R.drawable.ic_retry,
                R.drawable.ic_trash
            )
        )
}
