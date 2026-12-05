package com.santiifm.milou.data.library

import android.util.Log
import com.santiifm.milou.core.install.ArchiveEntry
import com.santiifm.milou.core.install.DiscLayout
import com.santiifm.milou.core.install.InstallPlan
import com.santiifm.milou.core.install.InstallPlanner
import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.core.platform.ArchivePolicy
import com.santiifm.milou.core.platform.Platform
import com.santiifm.milou.data.local.dao.BrowseDao
import com.santiifm.milou.data.local.dao.ConsoleDao
import com.santiifm.milou.data.local.dao.LibraryDao
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.InstallEntity
import com.santiifm.milou.data.local.entity.leafName
import com.santiifm.milou.data.repository.SettingsRepository
import com.santiifm.milou.util.FileSizeFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import net.sf.sevenzipjbinding.ExtractAskMode
import net.sf.sevenzipjbinding.ExtractOperationResult
import net.sf.sevenzipjbinding.IArchiveExtractCallback
import net.sf.sevenzipjbinding.IInArchive
import net.sf.sevenzipjbinding.IInStream
import net.sf.sevenzipjbinding.ISeekableStream
import net.sf.sevenzipjbinding.ISequentialOutStream
import net.sf.sevenzipjbinding.PropID
import net.sf.sevenzipjbinding.SevenZip
import net.sf.sevenzipjbinding.SevenZipException
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import javax.inject.Inject
import javax.inject.Singleton

sealed interface InstallOutcome {
    /** Files written, and a short line for the downloads list ("psx/Game (USA)/"). */
    data class Installed(val files: List<File>, val summary: String) : InstallOutcome

    /** A downloaded .m3u: these catalog files are its discs and should be downloaded next. */
    data class QueueDiscs(val discs: List<DownloadableFileEntity>, val summary: String) : InstallOutcome

    data class Failed(val reason: String) : InstallOutcome
}

/**
 * Puts a finished download into the ROM library, the way [InstallPlanner] decides: keeps single-ROM zips where the
 * emulators read zips, extracts the rest, keeps bin/cue sets and multi-disc games in a folder with an .m3u, sends
 * BIOS files to `bios/`. Writes with plain file access (needs "All files access"), each file to a temporary name
 * first so a frontend never sees half a ROM.
 */
@Singleton
class LibraryInstaller @Inject constructor(
    private val locator: LibraryLocator,
    private val settings: SettingsRepository,
    private val libraryDao: LibraryDao,
    private val browseDao: BrowseDao,
    private val consoleDao: ConsoleDao,
    private val scanner: LibraryScanner,
    private val notifier: FrontendNotifier,
) {
    /**
     * Installs [file], downloaded to [source]. A Stop (the caller's cancellation) counts until the install starts
     * writing, and is thrown on as it is: the download was stopped, not failed. From there the copy can't be stopped
     * anyway, so the install runs to its end and the caller learns how it ended. A Stop during the copy used to make it
     * fail with "...was cancelled" when it came to record the files, or discard what it returned: either way the game
     * was in the library with no install row, so Remove couldn't take it out again.
     */
    suspend fun install(
        file: DownloadableFileEntity,
        source: File,
        onProgress: (Float) -> Unit = {},
    ): InstallOutcome {
        val caller = currentCoroutineContext()[Job]
        // NonCancellable on the caller's own dispatcher, and only then IO: coming back to a dispatcher other than the
        // block's is cancellable, and would drop what the install returned once the caller was stopped.
        return withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                try {
                    installInternal(file, source, onProgress, beforeWriting = { caller?.ensureActive() })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.e(TAG, "Install of ${file.fileName} failed: ${e.message}", e)
                    InstallOutcome.Failed(e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    private suspend fun installInternal(
        file: DownloadableFileEntity,
        source: File,
        onProgress: (Float) -> Unit,
        beforeWriting: () -> Unit,
    ): InstallOutcome {
        val root = locator.root()
        val platform = locator.platformFor(file.consoleId)
        val leaf = file.leafName
        val archive = InstallPlanner.isArchive(leaf)

        val listed = if (archive) listArchive(source) else null
        if (archive && listed == null) return InstallOutcome.Failed("Could not open the archive")
        val entries = listed?.map { it.entry }.orEmpty()

        val keepZip = settings.keepZip.first() && platform?.archivePolicy == ArchivePolicy.KEEP_ZIP
        val layout = runCatching { DiscLayout.valueOf(settings.discLayout.first()) }.getOrDefault(DiscLayout.SUBFOLDER)
        val plan = InstallPlanner.plan(platform, leaf, entries, keepZip, layout)
        Log.i(TAG, "Plan for $leaf on ${platform?.id}: $plan")
        beforeWriting()

        val written = ArrayList<File>()
        val base: File
        when (plan) {
            is InstallPlan.Unmapped -> {
                val consoleName = consoleDao.getConsoleById(file.consoleId)?.name ?: file.consoleId
                val dir = locator.fallbackDir(consoleName)
                val target = File(dir, InstallPlanner.safeName(leaf))
                ensureSpace(dir, source.length())
                copyFile(source, target, onProgress)
                written += target
                base = dir
            }

            is InstallPlan.Playlist -> {
                val wanted = InstallPlanner.parseM3u(source.readText()).map { RomName.parse(it).nameKey }.distinct()
                val discs = if (wanted.isEmpty()) emptyList() else browseDao.byNameKeys(file.consoleId, wanted)
                if (discs.isNotEmpty()) {
                    // The discs come next; their install writes this game's playlist (pointing at where they land).
                    return InstallOutcome.QueueDiscs(discs.sortedBy { it.disc }, "Queued ${discs.size} discs")
                }
                val target = File(root, plan.playlistPath)
                copyFile(source, target, onProgress)
                written += target
                base = root
            }

            is InstallPlan.Copy -> {
                val target = File(root, plan.target)
                ensureSpace(target.parentFile ?: root, source.length())
                copyFile(source, target, onProgress)
                written += target
                base = root
            }

            is InstallPlan.Extract -> {
                if (plan.entries.isEmpty()) return InstallOutcome.Failed("Nothing to install in the archive")
                val byPath = listed.orEmpty().associateBy { it.entry.path }
                val targets = plan.entries.mapNotNull { (entryPath, targetPath) ->
                    byPath[entryPath]?.let { it.index to File(root, targetPath) }
                }.toMap()
                val needed = plan.entries.keys.sumOf { byPath[it]?.entry?.size ?: 0L }
                ensureSpace(root, needed)
                written += extract(source, targets, onProgress)
                base = root
            }
        }

        // Multi-disc games: (re)write the playlist that lists every disc installed so far.
        if (platform != null && platform.discBased) {
            val info = RomName.parse(leaf)
            if (info.disc > 0) writePlaylist(root, platform, info.baseName, layout)?.let { written += it }
        }

        libraryDao.putInstall(
            InstallEntity(file.consoleId, file.fileName, written.joinToString("\n") { it.absolutePath }, System.currentTimeMillis())
        )
        scanner.scanConsole(file.consoleId)
        if (platform != null) notifier.libraryChanged(root, listOf(platform.id), written)

        val shown = written.firstOrNull()?.let { describe(base, it, written.size) } ?: ""
        return InstallOutcome.Installed(written, shown)
    }

    /** Removes what Milou r installed for [file] (only files it wrote itself). */
    suspend fun uninstall(file: DownloadableFileEntity): Boolean = withContext(Dispatchers.IO) {
        val install = libraryDao.install(file.consoleId, file.fileName) ?: return@withContext false
        val root = locator.root()
        val platform = locator.platformFor(file.consoleId)
        val paths = install.paths.lines().filter { it.isNotBlank() }.map { File(it) }
        val info = RomName.parse(file.leafName)
        for (f in paths) {
            if (f.extension.equals("m3u", ignoreCase = true) && info.disc > 0) continue
            f.delete()
            // Remove the game folder (<root>/<platform>/<game>/) once it is empty; never a platform folder or bios/.
            f.parentFile?.takeIf { it.parentFile?.parentFile == root && it.listFiles()?.isEmpty() == true }?.delete()
        }
        if (platform != null && platform.discBased && info.disc > 0) {
            val layout = runCatching { DiscLayout.valueOf(settings.discLayout.first()) }.getOrDefault(DiscLayout.SUBFOLDER)
            writePlaylist(root, platform, info.baseName, layout)
        }
        libraryDao.deleteInstall(file.consoleId, file.fileName)
        scanner.scanConsole(file.consoleId)
        if (platform != null) notifier.libraryChanged(root, listOf(platform.id), emptyList())
        true
    }

    /** Writes `<platform>/<Game>.m3u` for the discs of [discBaseName] found in the library, or deletes it when < 2. */
    private fun writePlaylist(root: File, platform: Platform, discBaseName: String, layout: DiscLayout): File? {
        val gameBase = RomName.multiDiscBaseName(discBaseName)
        val platformDir = File(root, platform.id)
        val searchDirs = listOf(platformDir, File(platformDir, InstallPlanner.safeName(gameBase)))
        val candidates = searchDirs.flatMap { dir ->
            dir.listFiles()?.filter { it.isFile && it.extension.lowercase() in LAUNCH_EXTENSIONS }.orEmpty()
        }.map { it.relativeTo(root).invariantSeparatorsPath }
        // One launch file per disc: prefer .cue over .bin-less formats when both exist for a disc.
        val perDisc = candidates.groupBy { RomName.parse(it.substringAfterLast('/')).baseName }
            .mapNotNull { (_, files) -> InstallPlanner.launchFile(files) }
        val update = InstallPlanner.m3uFor(platform, discBaseName, perDisc)
        val m3u = File(root, "${platform.id}/${InstallPlanner.safeName(gameBase)}.m3u")
        if (update == null) {
            if (m3u.exists() && m3u.length() < 64 * 1024) m3u.delete()
            return null
        }
        val target = File(root, update.path)
        writeAtomically(target) { it.write(update.lines.joinToString("\n", postfix = "\n").toByteArray()) }
        Log.i(TAG, "Playlist ${update.path}: ${update.lines}")
        return target
    }

    private fun describe(base: File, first: File, count: Int): String {
        val rel = try { first.relativeTo(base).invariantSeparatorsPath } catch (_: Exception) { first.absolutePath }
        return if (count > 1) rel.substringBeforeLast('/', rel) + "/ ($count files)" else rel
    }

    private fun ensureSpace(dir: File, needed: Long) {
        var existing: File? = dir
        while (existing != null && !existing.exists()) existing = existing.parentFile
        val free = existing?.usableSpace ?: return
        if (needed + MARGIN > free) {
            throw IllegalStateException("Not enough space: needs ${FileSizeFormat.format(needed)}, ${FileSizeFormat.format(free)} free")
        }
    }

    private fun copyFile(source: File, target: File, onProgress: (Float) -> Unit) {
        val total = source.length().coerceAtLeast(1)
        writeAtomically(target) { out ->
            FileInputStream(source).use { input ->
                val buffer = ByteArray(BUFFER)
                var done = 0L
                var lastReport = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    if (done - lastReport > REPORT_EVERY) { onProgress(done.toFloat() / total); lastReport = done }
                }
            }
        }
        onProgress(1f)
    }

    private fun writeAtomically(target: File, write: (OutputStream) -> Unit) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, ".${target.name}.milou-tmp")
        try {
            BufferedOutputStream(FileOutputStream(tmp), BUFFER).use(write)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) throw IllegalStateException("Could not move ${tmp.name} into place")
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private class Listed(val index: Int, val entry: ArchiveEntry)

    private fun listArchive(source: File): List<Listed>? = try {
        withArchive(source) { archive ->
            (0 until archive.numberOfItems).mapNotNull { i ->
                val folder = archive.getProperty(i, PropID.IS_FOLDER) as? Boolean ?: false
                if (folder) return@mapNotNull null
                val path = ((archive.getProperty(i, PropID.PATH) as? String) ?: "file_$i").replace('\\', '/')
                val size = (archive.getProperty(i, PropID.SIZE) as? Long) ?: 0L
                Listed(i, ArchiveEntry(path, size))
            }
        }
    } catch (e: Throwable) {
        Log.e(TAG, "Could not list ${source.name}: ${e.message}")
        null
    }

    /** Extracts the archive items in [targets] (item index -> file). Returns the files written. */
    private fun extract(source: File, targets: Map<Int, File>, onProgress: (Float) -> Unit): List<File> {
        val done = ArrayList<File>()
        val failures = ArrayList<String>()
        withArchive(source) { archive ->
            archive.extract(targets.keys.sorted().toIntArray(), false, object : IArchiveExtractCallback {
                private var out: OutputStream? = null
                private var tmp: File? = null
                private var target: File? = null
                private var total = 1L

                override fun getStream(index: Int, extractAskMode: ExtractAskMode): ISequentialOutStream? {
                    if (extractAskMode != ExtractAskMode.EXTRACT) return null
                    val t = targets[index] ?: return null
                    t.parentFile?.mkdirs()
                    val tf = File(t.parentFile, ".${t.name}.milou-tmp")
                    val stream = BufferedOutputStream(FileOutputStream(tf), BUFFER)
                    out = stream
                    tmp = tf
                    target = t
                    return ISequentialOutStream { data -> stream.write(data); data.size }
                }

                override fun prepareOperation(extractAskMode: ExtractAskMode) {}

                override fun setOperationResult(extractOperationResult: ExtractOperationResult) {
                    try { out?.close() } catch (_: Exception) {}
                    val tf = tmp
                    val t = target
                    if (tf != null && t != null) {
                        if (extractOperationResult == ExtractOperationResult.OK) {
                            if (t.exists()) t.delete()
                            if (tf.renameTo(t)) done += t else failures += t.name
                        } else {
                            failures += "${t.name} ($extractOperationResult)"
                        }
                        if (tf.exists()) tf.delete()
                    }
                    out = null; tmp = null; target = null
                }

                override fun setTotal(total: Long) { this.total = total.coerceAtLeast(1) }
                override fun setCompleted(complete: Long) { onProgress(complete.toFloat() / total) }
            })
        }
        if (failures.isNotEmpty()) {
            done.forEach { it.delete() }
            throw IllegalStateException("Extraction failed: ${failures.joinToString()}")
        }
        return done
    }

    private fun <T> withArchive(source: File, block: (IInArchive) -> T): T =
        FileInputStream(source).use { fis ->
            SevenZip.openInArchive(null, ChannelInStream(fis.channel)).use { archive -> block(archive) }
        }

    /** Lets 7-Zip seek through a file without copying it. */
    private class ChannelInStream(private val channel: FileChannel) : IInStream {
        private val size = channel.size()
        override fun read(data: ByteArray): Int {
            val n = channel.read(ByteBuffer.wrap(data))
            return if (n == -1) 0 else n
        }

        override fun seek(offset: Long, seekOrigin: Int): Long {
            val pos = when (seekOrigin) {
                ISeekableStream.SEEK_SET -> offset
                ISeekableStream.SEEK_CUR -> channel.position() + offset
                ISeekableStream.SEEK_END -> size + offset
                else -> throw SevenZipException("Unknown seek origin: $seekOrigin")
            }
            channel.position(pos)
            return channel.position()
        }

        override fun close() {}
    }

    companion object {
        private const val TAG = "LibraryInstaller"
        private const val BUFFER = 1 shl 20
        private const val REPORT_EVERY = 8L shl 20
        private const val MARGIN = 64L shl 20
        private val LAUNCH_EXTENSIONS = setOf("cue", "chd", "iso", "gdi", "cso", "pbp", "ccd", "mds", "cdi", "rvz", "gcz", "wbfs", "toc")
    }
}
