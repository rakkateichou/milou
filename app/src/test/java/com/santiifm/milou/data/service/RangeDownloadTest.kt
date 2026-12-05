package com.santiifm.milou.data.service

import com.santiifm.milou.util.FileSizeUtils
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.Collections
import kotlin.random.Random

/**
 * HTTP downloads that continue where they stopped (PS Vita PKGs are 0.5-5.3 GB), and the checks a finished one has to
 * pass. Upstream's client sent no Range header and threw on anything but a 200 ("HTTP Error after redirect: 206"), so
 * every attempt, Retry and restart began at the first byte, and nothing checked what arrived.
 *
 * Against a real HTTP server on a local port (the JDK's), through the app's own [DownloadHttpClient].
 */
class RangeDownloadTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val body = Random(7).nextBytes(100_000)
    private val server = FileServer(body)

    @After
    fun stopServer() = server.close()

    private val part by lazy { File(tmp.root, "http_data/key/Game (USA).pkg").also { it.parentFile!!.mkdirs() } }

    /** The (offset, total) each response body was copied with. */
    private val copies = mutableListOf<Pair<Long, Long>>()
    private val copier = RangeDownload.Copier { input, output, offset, total ->
        copies += offset to total
        input.copyTo(output)
    }

    private fun rangeDownload() = RangeDownload(DownloadHttpClient()::createConnection, log = {})

    private suspend fun fetch(expected: RangeDownload.Expected = RangeDownload.Expected(body.size.toLong())) =
        rangeDownload().fetch(server.url, part, expected, copier)

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    // --- resuming ---

    @Test
    fun `a part continues from its last byte, and the 206 is appended`() = runTest {
        part.writeBytes(body.copyOf(40_000))

        fetch()

        assertEquals(listOf<String?>("bytes=40000-"), server.requests)
        assertEquals("only the rest was sent", 60_000L, server.bytesSent)
        assertEquals(listOf(40_000L to 100_000L), copies)
        assertArrayEquals(body, part.readBytes())
    }

    @Test
    fun `a 200 to a Range request starts the file again instead of appending`() = runTest {
        server.ranges = FileServer.Ranges.IGNORED
        part.writeBytes(Random(1).nextBytes(40_000)) // not the file's first bytes

        fetch()

        assertEquals(listOf<String?>("bytes=40000-"), server.requests)
        assertEquals(listOf(0L to 100_000L), copies)
        assertArrayEquals(body, part.readBytes())
    }

    @Test
    fun `a 416 for a whole part checks it without downloading it again`() = runTest {
        part.writeBytes(body)

        fetch(RangeDownload.Expected(body.size.toLong(), sha256(body)))

        assertEquals(listOf<String?>("bytes=100000-"), server.requests)
        assertTrue(copies.isEmpty())
        assertArrayEquals(body, part.readBytes())
    }

    @Test
    fun `a 416 for a part longer than the file starts it again`() = runTest {
        part.writeBytes(body + ByteArray(10))

        fetch()

        assertEquals(listOf("bytes=100010-", null), server.requests)
        assertArrayEquals(body, part.readBytes())
    }

    @Test
    fun `a 206 from another byte than asked for starts the file again`() = runTest {
        server.ranges = FileServer.Ranges.WRONG_START
        part.writeBytes(body.copyOf(40_000))

        fetch()

        assertEquals(listOf("bytes=40000-", null), server.requests)
        assertArrayEquals(body, part.readBytes())
    }

    @Test
    fun `a dropped connection keeps what arrived, and the next attempt asks for the rest`() = runTest {
        server.cuts += 30_000

        fetch()

        assertEquals(listOf(null, "bytes=30000-"), server.requests)
        assertEquals(listOf(0L to 100_000L, 30_000L to 100_000L), copies)
        assertArrayEquals(body, part.readBytes())
    }

    @Test
    fun `attempts that get further don't count against the limit`() = runTest {
        repeat(4) { server.cuts += 10_000 }

        fetch()

        assertEquals(listOf(null, "bytes=10000-", "bytes=20000-", "bytes=30000-", "bytes=40000-"), server.requests)
        assertArrayEquals(body, part.readBytes())
    }

    @Test
    fun `three attempts in a row that get no further fail, and the part stays for Retry`() = runTest {
        server.failWith = 503
        part.writeBytes(body.copyOf(40_000))

        val error = runCatching { fetch() }.exceptionOrNull()

        assertTrue(error?.message.orEmpty(), error?.message.orEmpty().contains("503"))
        assertEquals(RangeDownload.ATTEMPTS, server.requests.size)
        assertEquals(40_000L, part.length())
    }

    @Test
    fun `a stopped download keeps its part`() = runTest {
        val stopping = RangeDownload.Copier { input, output, _, _ ->
            val buffer = ByteArray(30_000)
            var read = 0
            while (read < buffer.size) read += input.read(buffer, read, buffer.size - read).also { check(it > 0) }
            output.write(buffer)
            throw CancellationException("Stopped")
        }

        val error = runCatching {
            rangeDownload().fetch(server.url, part, RangeDownload.Expected(body.size.toLong()), stopping)
        }.exceptionOrNull()

        assertTrue(error.toString(), error is CancellationException)
        assertEquals(1, server.requests.size)
        assertEquals(30_000L, part.length())
    }

    // --- the read loop (DownloadService.streamWithProgress) ---

    @Test
    fun `a stop mid-stream ends the read loop with a cancellation, never a normal return`() = runTest {
        val output = ByteArrayOutputStream()
        var chunks = 0
        var completed = false

        val error = runCatching {
            copyUntilStopped(body.inputStream(), output, ByteArray(10_000), isStopped = { chunks >= 3 }) { chunks++ }
            // As the caller goes on after a normal return: install, or mark the file COMPLETED and unzip it.
            completed = true
        }.exceptionOrNull()

        assertTrue(error.toString(), error is CancellationException)
        assertFalse("the half file is never taken for the whole", completed)
        assertArrayEquals("nothing after the Stop is written", body.copyOf(30_000), output.toByteArray())
    }

    @Test
    fun `a download that isn't stopped is copied to its end`() = runTest {
        val output = ByteArrayOutputStream()
        val chunks = mutableListOf<Int>()

        copyUntilStopped(body.inputStream(), output, ByteArray(30_000), isStopped = { false }) { chunks += it }

        assertArrayEquals(body, output.toByteArray())
        assertEquals(listOf(30_000, 30_000, 30_000, 10_000), chunks)
    }

    // --- checks ---

    @Test
    fun `a server file of another size than the catalog's fails before downloading, isn't retried, and the part stays`() = runTest {
        part.writeBytes(body.copyOf(40_000))

        val error = runCatching { fetch(RangeDownload.Expected(body.size + 4_096L)) }.exceptionOrNull()

        assertTrue(error.toString(), error is RangeDownload.CheckFailed)
        assertEquals(1, server.requests.size)
        assertTrue("nothing was copied", copies.isEmpty())
        assertArrayEquals("the answer never touched the part", body.copyOf(40_000), part.readBytes())
    }

    @Test
    fun `a page sent with a 200 for the rest of a part leaves the part, and the next attempt asks for the rest again`() = runTest {
        part.writeBytes(body.copyOf(40_000))
        server.page = "<html>Log in to the hotel Wi-Fi</html>".toByteArray()

        val error = runCatching { fetch() }.exceptionOrNull()

        assertTrue(error.toString(), error is IOException && error !is RangeDownload.CheckFailed)
        assertEquals("tried again, as a dropped connection is", RangeDownload.ATTEMPTS, server.requests.size)
        assertTrue("nothing was copied", copies.isEmpty())
        assertArrayEquals(body.copyOf(40_000), part.readBytes())

        server.page = null // a Retry on another network
        server.requests.clear()
        fetch()
        assertEquals(listOf<String?>("bytes=40000-"), server.requests)
        assertArrayEquals(body, part.readBytes())
    }

    @Test
    fun `a page of unknown size for the rest of a part doesn't replace the part`() = runTest {
        part.writeBytes(body.copyOf(40_000))
        server.page = "<html>Log in to the hotel Wi-Fi</html>".toByteArray()
        server.chunked = true

        val error = runCatching { fetch() }.exceptionOrNull()

        assertTrue(error.toString(), error is RangeDownload.CheckFailed)
        assertEquals(1, server.requests.size)
        assertArrayEquals(body.copyOf(40_000), part.readBytes())
        assertEquals("nothing is left beside it", listOf(part.name), part.parentFile!!.list()!!.toList())
    }

    @Test
    fun `the whole file of unknown size for the rest of a part replaces it`() = runTest {
        server.ranges = FileServer.Ranges.IGNORED
        server.chunked = true
        part.writeBytes(Random(1).nextBytes(40_000)) // not the file's first bytes

        fetch()

        assertEquals(listOf(0L to -1L), copies)
        assertArrayEquals(body, part.readBytes())
        assertEquals(listOf(part.name), part.parentFile!!.list()!!.toList())
    }

    @Test
    fun `a download of another size than the catalog's fails after it, isn't retried, and is deleted`() = runTest {
        server.chunked = true // no Content-Length: only the finished file tells

        val error = runCatching { fetch(RangeDownload.Expected(body.size + 4_096L)) }.exceptionOrNull()

        assertTrue(error.toString(), error is RangeDownload.CheckFailed)
        assertEquals(listOf(0L to -1L), copies)
        assertEquals(1, server.requests.size)
        assertFalse(part.exists())
    }

    @Test
    fun `a SHA-256 mismatch fails, isn't retried, and the download is deleted`() = runTest {
        val error = runCatching { fetch(RangeDownload.Expected(body.size.toLong(), sha256(body + byteArrayOf(1)))) }.exceptionOrNull()

        assertTrue(error.toString(), error is RangeDownload.CheckFailed)
        assertEquals(1, server.requests.size)
        assertFalse(part.exists())
    }

    @Test
    fun `a matching SHA-256 passes, in either case`() = runTest {
        fetch(RangeDownload.Expected(body.size.toLong(), sha256(body).uppercase()))

        assertArrayEquals(body, part.readBytes())
    }

    @Test
    fun `a catalog size is matched to the byte, or as closely as a directory listing showed it`() {
        val listed = { shown: String -> FileSizeUtils.parseFileSize(shown) }

        assertTrue(RangeDownload.matchesCatalog(756_090_272, 756_090_272)) // a PS Vita PKG, exact
        assertFalse(RangeDownload.matchesCatalog(756_090_271, 756_090_272))
        assertTrue(RangeDownload.matchesCatalog(681_900_000, listed("650.3 MiB")))
        assertTrue(RangeDownload.matchesCatalog(9_933, listed("9.7 KiB")))
        assertTrue(RangeDownload.matchesCatalog(1_234_567_890, listed("1.23 GB")))
        assertTrue(RangeDownload.matchesCatalog(1_500_000, listed("1.4 MiB"))) // a listing that rounds up or down
        assertFalse(RangeDownload.matchesCatalog(1_600_000, listed("1.4 MiB")))
        assertFalse("an error page", RangeDownload.matchesCatalog(5_000, listed("650.3 MiB")))
        assertFalse("another version", RangeDownload.matchesCatalog(690_000_000, listed("650.3 MiB")))
        assertFalse("30 KB is never \"100 KB\", nor \"0.1 MB\" rounded up", RangeDownload.matchesCatalog(30_000, 100_000))
        assertTrue("the catalog doesn't know", RangeDownload.matchesCatalog(5_000, 0))
    }

    @Test
    fun `a listed size under 10 is matched to its first decimal, even when it reads as a whole number`() {
        val listed = { shown: String -> FileSizeUtils.parseFileSize(shown) }
        val mib = 1L shl 20

        assertEquals(mib / 10.0, RangeDownload.listedStep(listed("1.0 MiB")), 0.001)
        assertFalse("an error page", RangeDownload.matchesCatalog(5_000, listed("1.0 MiB")))
        assertFalse("an error page", RangeDownload.matchesCatalog(5_000, listed("1.0 GiB")))
        assertFalse("an error page", RangeDownload.matchesCatalog(5_000, listed("1 GB")))
        assertFalse("another file", RangeDownload.matchesCatalog(listed("2.1 MiB"), listed("3.0 MiB")))
        assertTrue("the file, as the listing rounded it", RangeDownload.matchesCatalog(1_100_000, listed("1.0 MiB")))
        assertTrue(RangeDownload.matchesCatalog(3_100_000, listed("3.0 MiB")))
        assertTrue("10 and over a whole number is what was shown", RangeDownload.matchesCatalog(650 * mib + mib / 2, listed("650 MiB")))
    }

    @Test
    fun `Content-Range headers`() {
        assertEquals(RangeDownload.ContentRange(100, 200), RangeDownload.ContentRange.parse("bytes 100-199/200"))
        assertEquals(RangeDownload.ContentRange(100, null), RangeDownload.ContentRange.parse("bytes 100-199/*"))
        assertEquals(RangeDownload.ContentRange(null, 200), RangeDownload.ContentRange.parse("bytes */200"))
        assertEquals(null, RangeDownload.ContentRange.parse(null))
        assertEquals(null, RangeDownload.ContentRange.parse("items 1-2/3"))
    }

    // --- where parts wait ---

    private val partials by lazy { HttpPartials(File(tmp.root, "http_data")) }
    private val linkA = "https://example.org/a/Game%20(USA).zip"
    private val linkB = "https://example.org/b/Game%20(USA).zip"

    private fun File.touch() = apply { parentFile!!.mkdirs(); writeBytes(ByteArray(10)) }

    @Test
    fun `parts are kept per link, so one console's file isn't continued from another's of the same name`() {
        assertEquals(partials.of(linkA, "Game (USA).zip"), partials.of(linkA, "Game (USA).zip"))
        assertNotEquals(partials.of(linkA, "Game (USA).zip"), partials.of(linkB, "Game (USA).zip"))
        assertEquals("Game_ (USA).zip", partials.of(linkA, "Game? (USA).zip").name)
    }

    @Test
    fun `prune deletes the parts no listed download owns, and older versions' leftovers`() {
        val a = partials.of(linkA, "Game (USA).zip").touch()
        val b = partials.of(linkB, "Game (USA).zip").touch()
        val leftover = File(tmp.root, "http_data/Old Game (USA).zip").touch()

        partials.prune { listOf(linkA) }

        assertTrue(a.exists())
        assertFalse(b.exists())
        assertFalse(b.parentFile!!.exists())
        assertFalse(leftover.exists())
    }

    @Test
    fun `prune leaves a download started while it ran`() {
        val a = partials.of(linkA, "Game (USA).zip").touch()
        lateinit var started: File

        partials.prune {
            started = partials.of(linkB, "Game (USA).zip").touch() // after the folder was read, before the list
            listOf(linkA)
        }

        assertTrue(a.exists())
        assertTrue(started.exists())
    }

    @Test
    fun `delete removes a download's part`() {
        val a = partials.of(linkA, "Game (USA).zip").touch()

        partials.delete(linkA)

        assertFalse(a.exists())
        assertFalse(a.parentFile!!.exists())
    }

    @Test
    fun `what a part already has isn't counted again in the space a download needs`() {
        val gb = 1L shl 30
        val spare = 64L shl 20
        assertEquals(gb + spare, HttpPartials.spaceNeeded(5 * gb, archive = false, have = 4 * gb))
        assertEquals(gb + 5 * gb + spare, HttpPartials.spaceNeeded(5 * gb, archive = true, have = 4 * gb))
        assertEquals(5 * gb + spare, HttpPartials.spaceNeeded(5 * gb, archive = false, have = 0))
    }
}

/** A file over HTTP on a local port, answering Range requests the way it is told to. */
private class FileServer(private val body: ByteArray) : AutoCloseable {
    enum class Ranges { HONOURED, IGNORED, WRONG_START }

    @Volatile var ranges = Ranges.HONOURED
    @Volatile var chunked = false
    /** Every request is answered with this status. */
    @Volatile var failWith: Int? = null
    /** Every request is answered with a 200 and this body (a captive portal's page), with its length unless [chunked]. */
    @Volatile var page: ByteArray? = null
    /** A response is cut after this many body bytes, one entry per response while there are any. */
    val cuts: MutableList<Int> = Collections.synchronizedList(ArrayList())
    /** The Range header of each request, null when it had none. */
    val requests: MutableList<String?> = Collections.synchronizedList(ArrayList())
    @Volatile var bytesSent = 0L

    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/file") { exchange -> answer(exchange) }
        start()
    }

    val url get() = "http://127.0.0.1:${server.address.port}/file"

    private fun answer(exchange: HttpExchange) {
        val range = exchange.requestHeaders.getFirst("Range")
        requests += range
        failWith?.let { exchange.sendResponseHeaders(it, -1); exchange.close(); return }
        page?.let {
            exchange.sendResponseHeaders(200, if (chunked) 0 else it.size.toLong())
            exchange.responseBody.write(it)
            exchange.close()
            return
        }

        val from = range?.let { Regex("""bytes=(\d+)-""").matchEntire(it)?.groupValues?.get(1)?.toInt() }
        val start = when {
            from == null || ranges == Ranges.IGNORED -> null
            ranges == Ranges.WRONG_START -> 0
            from >= body.size -> {
                exchange.responseHeaders.add("Content-Range", "bytes */${body.size}")
                exchange.sendResponseHeaders(416, -1)
                exchange.close()
                return
            }
            else -> from
        }
        if (start != null) exchange.responseHeaders.add("Content-Range", "bytes $start-${body.size - 1}/${body.size}")
        val offset = start ?: 0
        val length = body.size - offset
        exchange.sendResponseHeaders(if (start != null) 206 else 200, if (chunked) 0 else length.toLong())
        val send = synchronized(cuts) { if (cuts.isEmpty()) length else minOf(length, cuts.removeAt(0)) }
        // Counted before the client can have the bytes: it returns once it has them, without waiting for this handler.
        bytesSent += send
        exchange.responseBody.write(body, offset, send)
        exchange.responseBody.flush()
        // Thrown out of the handler, an IOException makes the server drop the connection: the rest never comes.
        if (send < length) throw IOException("cut after $send bytes")
        exchange.close()
    }

    override fun close() = server.stop(0)
}
