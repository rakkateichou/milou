package com.santiifm.milou.data.service

import android.util.Log
import com.santiifm.milou.core.install.InstallPlanner
import com.santiifm.milou.util.Constants
import com.santiifm.milou.util.FileSizeFormat
import com.santiifm.milou.util.FileSizeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.pow

/**
 * Milou r: HTTP downloads that continue where they stopped, and the checks a finished one has to pass. Built for
 * PS Vita PKGs (0.5-5.3 GB from a CDN that answers Range requests); every HTTP download in library mode goes through
 * it. Upstream's client took nothing but a 200, and every attempt started from the first byte.
 *
 * The file grows in a part file ([HttpPartials]) that stays between attempts, after Stop and across a restart, so the
 * next run asks only for the rest (`Range: bytes=N-`):
 * - 206 from byte N: the rest is appended;
 * - 200 (the server ignores ranges): the whole file replaces the part, once it is clear the answer is the file. A 200
 *   of another size is something else (a captive portal's login page, an error page sent with a 200): the part stays
 *   and the attempt failed. A 200 of unknown size goes to a file beside the part, and replaces it only if it is the
 *   catalog's size;
 * - 416: the part is already whole (it is the server's size), or it can't be continued and starts again.
 *
 * A body that ends before the size the server gave is a dropped connection: the next attempt continues it. A finished
 * file must match the catalog's size ([matchesCatalog]) and, when the catalog has one, its SHA-256. One that doesn't is
 * deleted, and the download fails with [CheckFailed], which isn't retried: the same server would send the same file. A
 * server whose file is another size fails the same way before anything is downloaded; a part it can't have touched
 * stays.
 *
 * [open] connects with `Range` from the given byte (none from 0) and returns the connection with its response code
 * read: 200, or 206 or 416 to a Range request ([DownloadHttpClient.createConnection]); anything else throws.
 */
class RangeDownload(
    private val open: (url: String, from: Long) -> HttpURLConnection,
    private val attempts: Int = ATTEMPTS,
    private val retryDelayMs: Long = RETRY_DELAY_MS,
    private val log: (String) -> Unit = { Log.w(TAG, it) },
) {
    /**
     * What the finished file must be. [size]: the catalog's size in bytes, 0 when it has none; exact, or as a
     * directory listing rounded it (see [matchesCatalog]). [sha256]: hex, when the catalog has one.
     */
    data class Expected(val size: Long, val sha256: String? = null)

    /** Writes a response body into the part. [offset]: the bytes already in it; [total]: the whole file's size, or -1. */
    fun interface Copier {
        suspend fun copy(input: InputStream, output: OutputStream, offset: Long, total: Long)
    }

    /**
     * The download isn't the catalog's file; downloading it again wouldn't help. What was downloaded has been deleted (a
     * part from earlier attempts that the answer didn't touch stays, for a Retry).
     */
    class CheckFailed(message: String) : Exception(message)

    /**
     * Downloads [url] into [part], continuing what is already there, and returns [part] once it passes the checks.
     * Throws [CheckFailed] (the part is deleted), a cancellation (Stop: the part stays), or the last error after
     * [attempts] attempts in a row that didn't get the part any further (the part stays, for Retry). An attempt that
     * got further doesn't count: a 5 GB file over a connection that drops now and then still finishes.
     */
    suspend fun fetch(url: String, part: File, expected: Expected, copier: Copier): File {
        part.parentFile?.mkdirs()
        var furthest = part.length()
        var failures = 0
        while (true) {
            try {
                attempt(url, part, expected, copier)
                verify(part, expected)
                return part
            } catch (e: CancellationException) {
                throw e
            } catch (e: CheckFailed) {
                throw e
            } catch (e: Exception) {
                val reached = part.length()
                if (reached > furthest) {
                    furthest = reached
                    failures = 0
                }
                if (++failures >= attempts) throw e
                log("${part.name}: attempt failed at $reached bytes ($failures in a row without getting further): ${e.message}")
                delay(retryDelayMs * failures)
            }
        }
    }

    private suspend fun attempt(url: String, part: File, expected: Expected, copier: Copier) {
        val have = part.length()
        val connection = open(url, have)
        try {
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val total = connection.contentLengthLong
                    if (have == 0L || (total >= 0 && matchesCatalog(total, expected.size))) {
                        receive(connection, part, append = false, offset = 0, total, expected, copier)
                    } else if (total >= 0) {
                        // Not an answer to the range, and not the file: the part stays, and this attempt failed.
                        throw IOException("Not the file: ${FileSizeFormat.format(total)} came back for the rest of it")
                    } else {
                        replace(connection, part, expected, copier)
                    }
                    return
                }
                HttpURLConnection.HTTP_PARTIAL -> {
                    val range = ContentRange.parse(connection.getHeaderField("Content-Range"))
                    if (have > 0 && range?.start == have) {
                        receive(connection, part, append = true, offset = have, range.total ?: -1, expected, copier)
                        return
                    }
                    log("${part.name}: starting again, asked for byte $have and got ${range ?: "no Content-Range"}")
                }
                HTTP_RANGE_NOT_SATISFIABLE -> {
                    val total = ContentRange.parse(connection.getHeaderField("Content-Range"))?.total
                    // Already whole (the checks decide), or longer than the file: it can't be continued.
                    if (have > 0 && (total == have || (total == null && have == expected.size))) return
                    log("${part.name}: starting again, the part has $have bytes and the file ${total ?: "?"}")
                }
                else -> throw IOException("HTTP $code")
            }
        } finally {
            connection.disconnect()
        }
        if (have == 0L) throw IOException("A range answer to a request without a range")
        part.delete()
        attempt(url, part, expected, copier) // from byte 0: a request without a range, answered with a 200
    }

    private suspend fun receive(
        connection: HttpURLConnection,
        into: File,
        append: Boolean,
        offset: Long,
        total: Long,
        expected: Expected,
        copier: Copier,
    ) {
        // Before downloading what can't be right: an error page, another version of the file. The answer hasn't
        // touched the part yet, so it stays as it is.
        if (total >= 0 && !matchesCatalog(total, expected.size)) {
            throw CheckFailed("Wrong file: the server's is ${FileSizeFormat.format(total)}, the catalog says ${FileSizeFormat.format(expected.size)}.")
        }
        connection.inputStream.use { input ->
            BufferedOutputStream(FileOutputStream(into, append), BUFFER_SIZE).use { output ->
                copier.copy(input, output, offset, total)
            }
        }
        // Short of what the server said: the connection ended early (some clients just see the end of the stream).
        val got = into.length()
        if (total >= 0 && got < total) {
            throw IOException("The connection closed at ${FileSizeFormat.format(got)} of ${FileSizeFormat.format(total)}")
        }
    }

    /**
     * A 200 of unknown size to a request for the rest of [part]: the whole file again, or a page. It goes to a file
     * beside the part and replaces it only if it is the catalog's size.
     */
    private suspend fun replace(connection: HttpURLConnection, part: File, expected: Expected, copier: Copier) {
        val replacement = File(part.path + ".new")
        try {
            receive(connection, replacement, append = false, offset = 0, total = -1, expected, copier)
            val size = replacement.length()
            if (!matchesCatalog(size, expected.size)) {
                throw CheckFailed("Wrong size: got ${FileSizeFormat.format(size)}, the catalog says ${FileSizeFormat.format(expected.size)}. It was deleted; what was downloaded before stays.")
            }
            Files.move(replacement.toPath(), part.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            replacement.delete()
        }
    }

    private suspend fun verify(part: File, expected: Expected) {
        val size = part.length()
        if (!matchesCatalog(size, expected.size)) {
            part.delete()
            throw CheckFailed("Wrong size: got ${FileSizeFormat.format(size)}, the catalog says ${FileSizeFormat.format(expected.size)}. The download was deleted.")
        }
        val sha256 = expected.sha256?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (!sha256Of(part).equals(sha256, ignoreCase = true)) {
            part.delete()
            throw CheckFailed("The download's SHA-256 isn't the catalog's. It was deleted.")
        }
    }

    /** A `Content-Range` header: `bytes 100-199/200`, `bytes 100-199/*` or `bytes */200`. */
    internal data class ContentRange(val start: Long?, val total: Long?) {
        companion object {
            private val PATTERN = Regex("""bytes\s+(?:(\d+)-\d+|\*)/(\d+|\*)""", RegexOption.IGNORE_CASE)

            fun parse(header: String?): ContentRange? {
                val match = PATTERN.matchEntire(header?.trim() ?: return null) ?: return null
                return ContentRange(match.groupValues[1].toLongOrNull(), match.groupValues[2].toLongOrNull())
            }
        }
    }

    companion object {
        private const val TAG = "RangeDownload"

        /** Attempts in a row that don't get the part further before a download fails (upstream made 3 in all). */
        const val ATTEMPTS = 3

        /** The wait before the next attempt, times the failures in a row (upstream's 2 s, 4 s). */
        const val RETRY_DELAY_MS = 2000L

        const val HTTP_RANGE_NOT_SATISFIABLE = 416

        private const val BUFFER_SIZE = 64 * 1024

        /** The answers a Range request may get besides 200. */
        fun isRangeAnswer(code: Int) = code == HttpURLConnection.HTTP_PARTIAL || code == HTTP_RANGE_NOT_SATISFIABLE

        /** The units a directory listing shows sizes in, as FileSizeUtils reads them. */
        private val UNITS = listOf(
            "KB" to Constants.KILOBYTE, "KiB" to Constants.KIBIBYTE,
            "MB" to Constants.MEGABYTE, "MiB" to Constants.MEBIBYTE,
            "GB" to Constants.GIGABYTE, "GiB" to Constants.GIBIBYTE,
            "TB" to Constants.TERABYTE, "TiB" to Constants.TEBIBYTE,
        )
        /**
         * Whether a file of [actual] bytes is the catalog's [listed] size. Directory listings show rounded sizes
         * ("650.3 MiB", "9.7 KiB", "1.23 GB"), which the scraper read back into bytes ([FileSizeUtils.parseFileSize]);
         * such a size matches within the last digit shown, whichever way the listing rounded. Any other size (PS
         * Vita's list has exact ones) matches to the byte. Either way an error page or another file doesn't.
         * [listed] 0: the catalog doesn't know.
         *
         * The bytes don't tell "1.0 MiB" from "1 MiB", and a whole unit would let anything from 1 byte to 2 MiB pass.
         * Listings show sizes under 10 with a decimal, so such a size is taken to have one.
         */
        fun matchesCatalog(actual: Long, listed: Long): Boolean =
            listed <= 0 || abs(actual - listed) < listedStep(listed)

        /**
         * The last digit of [listed] as a listing shows it: a number from 1 to 1023 with at most 3 decimals (at least
         * one below 10) and a unit, which gives back exactly [listed]. The coarsest such reading, or 1 byte if there is
         * none.
         */
        internal fun listedStep(listed: Long): Double {
            var step = 1.0
            for ((unit, bytes) in UNITS) {
                val number = BigDecimal.valueOf(listed).divide(BigDecimal.valueOf(bytes), 12, RoundingMode.HALF_UP)
                if (number < BigDecimal.ONE || number >= BigDecimal.valueOf(1024)) continue
                val decimals = (0..3).firstOrNull { d ->
                    FileSizeUtils.parseFileSize("${number.setScale(d, RoundingMode.HALF_UP).toPlainString()} $unit") == listed
                } ?: continue
                val shown = if (number < BigDecimal.TEN) maxOf(decimals, 1) else decimals
                step = maxOf(step, bytes / 10.0.pow(shown))
            }
            return step
        }

        internal suspend fun sha256Of(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1 shl 20)
            file.inputStream().use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive() // Stop works while a 5 GB file is hashed
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * Milou r: the read loop of an HTTP download. Copies [input] to [output] through [buffer] and runs [onChunk] after each
 * chunk is written (progress, speed). After each read it asks [isStopped]; a stopped download ends with a
 * [CancellationException], never a normal return. Upstream's loop returned, and its path into the download folder then
 * marked the half file COMPLETED (and unzipped it); a resumed download would have checked a half part.
 */
suspend fun copyUntilStopped(
    input: InputStream,
    output: OutputStream,
    buffer: ByteArray,
    isStopped: suspend () -> Boolean,
    onChunk: suspend (bytesRead: Int) -> Unit,
) {
    while (true) {
        val read = input.read(buffer)
        if (read == -1) return
        if (isStopped()) throw CancellationException("Stopped")
        output.write(buffer, 0, read)
        onChunk(read)
    }
}

/**
 * Milou r: where unfinished HTTP downloads wait, `http_data/<link key>/<file name>`. One folder per link, so a part is
 * only ever continued from the link it came from: two consoles' files of one name, or a link that changed, don't
 * share it. A part stays while its download is in the list (a stopped or failed one too, for Retry, also across a
 * restart) and goes when it has been installed, fails its checks or leaves the list; [prune] clears what no listed
 * download owns.
 *
 * Whatever needs the finished file after DownloadService.installIntoLibrary returns must take it out of here first:
 * performHttpDownloadToLibrary deletes the part right after the install, whether it succeeded or not (a Stop that came
 * before the install wrote anything keeps it for Retry), and the next restoreQueue prunes it once the download has
 * left the list (a finished one leaves the saved queue). The folder is in `cacheDir`, which Android may also clear when
 * storage runs low. An install deferred to later (the PS Vita "ready to install" queue, #26) moves the PKG to
 * `filesDir` before installIntoLibrary returns.
 */
class HttpPartials(private val dir: File) {

    /** The part file of the download of [url], named after the file ([fileName], the catalog's leaf name). */
    fun of(url: String, fileName: String): File = File(folderOf(url), InstallPlanner.safeName(fileName))

    fun delete(url: String) {
        folderOf(url).deleteRecursively()
    }

    /**
     * Deletes every part (and any older version's leftover file) that isn't one of [listedUrls]' downloads. The
     * folder is read before the list, so a download started in between isn't touched.
     */
    fun prune(listedUrls: () -> Collection<String>) {
        val present = dir.listFiles() ?: return
        val keep = listedUrls().mapTo(HashSet(), ::keyOf)
        present.filter { it.name !in keep }.forEach { it.deleteRecursively() }
    }

    private fun folderOf(url: String) = File(dir, keyOf(url))

    companion object {
        fun keyOf(url: String): String =
            MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

        /**
         * The cache space a download still needs: the file, again for an archive's contents, and 64 MB to spare. What
         * an unfinished download already has ([have]) isn't needed twice.
         */
        fun spaceNeeded(fileSize: Long, archive: Boolean, have: Long): Long =
            (fileSize - have).coerceAtLeast(0) + (if (archive) fileSize else 0L) + (64L shl 20)
    }
}
