package com.santiifm.milou.core.covers

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * libretro-thumbnails keeps many box arts as git symlinks, and raw.githubusercontent.com serves those as a short text
 * file with the target's path: Daxter, Final Fantasy VII, Crash Bandicoot... got text instead of a cover.
 */
class LibretroSymlinkInterceptorTest {
    private val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2, 3)
    private val base = "https://raw.githubusercontent.com/libretro-thumbnails/Sony_-_PlayStation_Portable/master"

    /** Stands in for the network: answers from [files] (url -> body, type) and remembers what was asked. */
    private class FakeServer(private val files: Map<String, Pair<ByteArray, String>>) : Interceptor {
        val asked = mutableListOf<String>()
        override fun intercept(chain: Interceptor.Chain): Response {
            val url = chain.request().url.toString()
            asked += url
            val file = files[url]
            return Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(if (file != null) 200 else 404)
                .message(if (file != null) "OK" else "Not Found")
                .body((file?.first ?: "404: Not Found".toByteArray()).toResponseBody((file?.second ?: "text/plain").toMediaType()))
                .build()
        }
    }

    private fun load(url: String, server: FakeServer): Pair<Int, ByteArray> {
        val client = CoverHttp.client().newBuilder().addInterceptor(server).build()
        client.newCall(Request.Builder().url(url).build()).execute().use { return it.code to it.body!!.bytes() }
    }

    private fun link(target: String) = target.toByteArray() to "text/plain; charset=utf-8"
    private fun image() = png to "image/png"

    @Test
    fun `a symlinked box art loads the image it points to`() {
        val server = FakeServer(mapOf(
            // The app asks with URLEncoder's escapes (LibretroThumbnails.encode).
            "$base/Named_Boxarts/Daxter%20(USA)%20(En%2CFr%2CDe%2CEs%2CIt).png" to link("Daxter (USA).png"),
            "$base/Named_Boxarts/Daxter%20(USA).png" to image(),
        ))
        val (code, body) = load("$base/Named_Boxarts/Daxter%20(USA)%20(En%2CFr%2CDe%2CEs%2CIt).png", server)
        assertEquals(200, code)
        assertArrayEquals(png, body)
        assertEquals(2, server.asked.size)
    }

    @Test
    fun `an image is loaded once, untouched`() {
        val server = FakeServer(mapOf("$base/Named_Boxarts/LocoRoco%20(USA).png" to image()))
        val (code, body) = load("$base/Named_Boxarts/LocoRoco%20(USA).png", server)
        assertEquals(200, code)
        assertArrayEquals(png, body)
        assertEquals(1, server.asked.size)
    }

    @Test
    fun `a link into another folder and a link to a link are followed`() {
        val server = FakeServer(mapOf(
            "$base/Named_Snaps/A%20(USA).png" to link("../Named_Titles/B (USA).png"),
            "$base/Named_Titles/B%20(USA).png" to link("C, The (USA, Europe).png"),
            "$base/Named_Titles/C,%20The%20(USA,%20Europe).png" to image(),
        ))
        val (code, body) = load("$base/Named_Snaps/A%20(USA).png", server)
        assertEquals(200, code)
        assertArrayEquals(png, body)
    }

    @Test
    fun `names with characters URLs reserve still point to the right file`() {
        val server = FakeServer(mapOf(
            "$base/Named_Boxarts/X.png" to link("Ys I & II #1 (Japan) 100%.png"),
            "$base/Named_Boxarts/Ys%20I%20&%20II%20%231%20(Japan)%20100%25.png" to image(),
        ))
        assertArrayEquals(png, load("$base/Named_Boxarts/X.png", server).second)
    }

    @Test
    fun `a missing box art stays missing`() {
        val server = FakeServer(emptyMap())
        assertEquals(404, load("$base/Named_Boxarts/Nothing%20(USA).png", server).first)
        assertEquals(1, server.asked.size)
    }

    @Test
    fun `links that loop stop after a few hops`() {
        val server = FakeServer(mapOf(
            "$base/Named_Boxarts/A.png" to link("B.png"),
            "$base/Named_Boxarts/B.png" to link("A.png"),
        ))
        load("$base/Named_Boxarts/A.png", server)
        assertEquals(1 + LibretroSymlinkInterceptor.MAX_HOPS, server.asked.size)
    }

    @Test
    fun `text from other hosts isn't taken for a link`() {
        val url = "https://example.com/covers/A.png"
        val server = FakeServer(mapOf(url to link("B.png")))
        load(url, server)
        assertEquals(listOf(url), server.asked)
    }
}
