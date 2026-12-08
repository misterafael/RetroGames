package com.retrogames

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

class CorePackageDownloaderTest {
    @Test
    fun acceptsOnlyHttpsUrlsOnExplicitlyAllowedHosts() {
        val hosts = setOf("packages.example.org")
        assertTrue(CorePackageDownloader.isAllowedDownloadUrl(
            URL("https://packages.example.org/core.zip"), hosts
        ))
        assertFalse(CorePackageDownloader.isAllowedDownloadUrl(
            URL("https://other.example.org/core.zip"), hosts
        ))
        assertFalse(CorePackageDownloader.isAllowedDownloadUrl(
            URL("http://packages.example.org/core.zip"), hosts
        ))
        assertFalse(CorePackageDownloader.isAllowedDownloadUrl(
            URL("https://user@packages.example.org/core.zip"), hosts
        ))
        assertFalse(CorePackageDownloader.isAllowedDownloadUrl(
            URL("https://packages.example.org:8443/core.zip"), hosts
        ))
        assertFalse(CorePackageDownloader.isAllowedDownloadUrl(
            URL("https://packages.example.org/core.zip"), emptySet()
        ))
    }
}
