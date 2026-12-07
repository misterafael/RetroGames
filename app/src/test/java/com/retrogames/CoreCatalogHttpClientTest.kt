package com.retrogames

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreCatalogHttpClientTest {
    private val endpoint = "https://catalog.retrogames.example/v1/catalog.json"
    private val hosts = setOf("catalog.retrogames.example")

    @Test
    fun rejectsEndpointBeforeOpeningConnectionWhenHostIsNotAllowed() {
        var opened = false
        val client = CoreCatalogHttpClient(hosts, connectionFactory = {
            opened = true
            FakeConnection(it, 200, "{}")
        })

        assertTrue(client.fetch("https://attacker.example/catalog.json") is CoreCatalogFetchResult.Rejected)
        assertFalse(opened)
    }

    @Test
    fun rejectsRedirectInsteadOfFollowingIt() {
        val client = clientReturning(302, "{}")
        assertTrue(client.fetch(endpoint) is CoreCatalogFetchResult.Rejected)
    }

    @Test
    fun rejectsNonJsonAndMalformedEnvelope() {
        val malformed = """{"payloadBase64":7,"signatureBase64":"AA==","keyId":"unknown","catalogVersion":1,"expiresAtEpochSeconds":9999999999}"""
        assertTrue(clientReturning(200, "not-json").fetch(endpoint) is CoreCatalogFetchResult.Rejected)
        assertTrue(clientReturning(200, malformed).fetch(endpoint) is CoreCatalogFetchResult.Rejected)
    }

    @Test
    fun rejectsEnvelopeWhenPublisherKeyIsNotPinned() {
        val envelope = """{"payloadBase64":"Y2F0YWxvZw==","signatureBase64":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==","keyId":"unknown","catalogVersion":1,"expiresAtEpochSeconds":4102444800}"""
        assertTrue(clientReturning(200, envelope).fetch(endpoint) is CoreCatalogFetchResult.Rejected)
    }

    @Test
    fun rejectsOversizedEnvelopeFromContentLength() {
        val connection = FakeConnection(URL(endpoint), 200, "{}").apply {
            contentLength = 2L * 1024L * 1024L + 1L
        }
        val client = CoreCatalogHttpClient(hosts, connectionFactory = { connection })
        assertTrue(client.fetch(endpoint) is CoreCatalogFetchResult.Rejected)
    }

    private fun clientReturning(status: Int, body: String): CoreCatalogHttpClient =
        CoreCatalogHttpClient(hosts, connectionFactory = { FakeConnection(it, status, body) })

    private class FakeConnection(
        url: URL,
        private val status: Int,
        body: String
    ) : HttpURLConnection(url) {
        private val bytes = body.toByteArray(Charsets.UTF_8)
        var contentLength: Long = -1L

        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
        override fun getResponseCode(): Int = status
        override fun getHeaderField(name: String?): String? =
            if (name.equals("Content-Length", ignoreCase = true) && contentLength >= 0L) {
                contentLength.toString()
            } else null

        override fun getInputStream(): InputStream = ByteArrayInputStream(bytes)
    }
}
