package com.santiifm.milou.data.service

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** A file over HTTP on a local port, answering Range requests the way it is told to. */
internal class FileServer(private val body: ByteArray) : AutoCloseable {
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
    /**
     * A response with more than this many body bytes sends them, then waits for [proceed] before the rest: a read on
     * the other end blocks meanwhile, as on a stalled connection. [stalled] is released when one gets there.
     */
    @Volatile var stallAfter: Int? = null
    val proceed = Semaphore(0)
    val stalled = Semaphore(0)

    // A thread per request, so a stalled response doesn't hold up the next request.
    private val threads = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/file") { exchange -> answer(exchange) }
        executor = threads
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
        val stallAt = stallAfter?.takeIf { it < send }
        if (stallAt != null) {
            exchange.responseBody.write(body, offset, stallAt)
            exchange.responseBody.flush()
            stalled.release()
            if (!proceed.tryAcquire(30, TimeUnit.SECONDS)) throw IOException("never told to go on")
            exchange.responseBody.write(body, offset + stallAt, send - stallAt)
        } else {
            exchange.responseBody.write(body, offset, send)
        }
        exchange.responseBody.flush()
        // Thrown out of the handler, an IOException makes the server drop the connection: the rest never comes.
        if (send < length) throw IOException("cut after $send bytes")
        exchange.close()
    }

    override fun close() {
        proceed.release(Int.MAX_VALUE / 2)
        server.stop(0)
        threads.shutdownNow()
    }
}
