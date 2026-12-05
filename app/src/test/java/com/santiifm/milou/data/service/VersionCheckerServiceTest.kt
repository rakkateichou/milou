package com.santiifm.milou.data.service

import android.content.pm.ApplicationInfo
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.CacheRequest
import java.net.CacheResponse
import java.net.ResponseCache
import java.net.SecureCacheResponse
import java.net.URI
import java.net.URLConnection
import java.security.Principal
import java.security.cert.Certificate

/**
 * The update check compares the app's versionName with the fork's latest release. The dev build
 * (`com.santiifm.milou.dev`) is versioned "1.0.5-r" without a release number, so every release looks newer to it and
 * it would show "Update available!" at every start, next to a release that is up to date.
 *
 * Requests are answered from a [ResponseCache] (an empty release list), so nothing goes to GitHub and the test sees
 * whether the service asked.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VersionCheckerServiceTest {
    private val context = RuntimeEnvironment.getApplication()
    private val asked = mutableListOf<URI>()
    private val previous: ResponseCache? = ResponseCache.getDefault()

    @Before
    fun answerFromTheCache() {
        ResponseCache.setDefault(object : ResponseCache() {
            override fun get(uri: URI, method: String, headers: Map<String, List<String>>): CacheResponse {
                asked += uri
                return NoReleases
            }

            override fun put(uri: URI, connection: URLConnection): CacheRequest? = null
        })
    }

    @After
    fun restoreTheCache() = ResponseCache.setDefault(previous)

    @Test
    fun `the dev build doesn't check for updates`() {
        assertEquals("the unit tests run the debug build", "com.santiifm.milou.dev", context.packageName)

        runBlocking { VersionCheckerService(Gson()).checkForUpdates(context) }

        assertEquals(emptyList<URI>(), asked)
    }

    @Test
    fun `a release build asks for the fork's latest release`() {
        context.applicationInfo.flags = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()

        runBlocking { VersionCheckerService(Gson()).checkForUpdates(context) }

        assertEquals(listOf(URI("https://api.github.com/repos/rakkateichou/milou/releases")), asked)
    }

    /** GitHub's answer when the repository has no releases: 200 and an empty list. */
    private object NoReleases : SecureCacheResponse() {
        override fun getHeaders(): Map<String?, List<String>> = mapOf(
            null to listOf("HTTP/1.1 200 OK"),
            "Content-Type" to listOf("application/json"),
        )

        override fun getBody(): InputStream = ByteArrayInputStream("[]".toByteArray())
        override fun getCipherSuite() = "TLS_AES_128_GCM_SHA256"
        override fun getLocalCertificateChain(): List<Certificate>? = null
        override fun getServerCertificateChain(): List<Certificate> = emptyList()
        override fun getPeerPrincipal(): Principal = Principal { "CN=api.github.com" }
        override fun getLocalPrincipal(): Principal? = null
    }
}
