package com.retrogames

import org.junit.Assert.assertFalse
import org.junit.Test

class CoreCatalogSignatureVerifierTest {
    @Test
    fun rejectsCatalogWhenNoPublisherKeyIsPinned() {
        assertFalse(
            CoreCatalogSignatureVerifier.verify(
                payload = """{"catalogVersion":1}""".toByteArray(),
                signatureBase64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==",
                keyId = "official"
            )
        )
    }

    @Test
    fun rejectsEmptyOrMalformedSignatureInput() {
        assertFalse(CoreCatalogSignatureVerifier.verify(byteArrayOf(), "bad", "official"))
        assertFalse(CoreCatalogSignatureVerifier.verify("catalog".toByteArray(), "bad", "official"))
        assertFalse(CoreCatalogSignatureVerifier.verify("catalog".toByteArray(), "signature", ""))
    }
}
