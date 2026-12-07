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

    @Test
    fun rejectsExpiredEnvelopeBeforeSignatureVerification() {
        val envelope = SignedCoreCatalogEnvelope(
            payload = "catalog".toByteArray(),
            signatureBase64 = "invalid",
            keyId = "official",
            catalogVersion = 1L,
            expiresAtEpochSeconds = 999L
        )
        assertFalse(CoreCatalogSignatureVerifier.verifyEnvelope(envelope, nowEpochSeconds = 1_000L))
    }

    @Test
    fun rejectsInvalidEnvelopeMetadata() {
        val expired = SignedCoreCatalogEnvelope(
            payload = "catalog".toByteArray(),
            signatureBase64 = "invalid",
            keyId = "official",
            catalogVersion = 0L,
            expiresAtEpochSeconds = 2_000L
        )
        assertFalse(CoreCatalogSignatureVerifier.verifyEnvelope(expired, nowEpochSeconds = 1_000L))
    }

    @Test
    fun rejectsEnvelopeWhenPublisherKeyIsNotConfigured() {
        val envelope = SignedCoreCatalogEnvelope(
            payload = "catalog".toByteArray(),
            signatureBase64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==",
            keyId = "official",
            catalogVersion = 1L,
            expiresAtEpochSeconds = 2_000L
        )
        assertFalse(CoreCatalogSignatureVerifier.verifyEnvelope(envelope, nowEpochSeconds = 1_000L))
    }
}
