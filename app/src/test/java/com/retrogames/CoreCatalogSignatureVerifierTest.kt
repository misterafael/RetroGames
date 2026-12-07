package com.retrogames

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreCatalogSignatureVerifierTest {
    @Test
    fun verifiesRfc8032Ed25519KnownAnswerVector() {
        val publicKey = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val signature = hex(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
        )

        assertTrue(CoreCatalogSignatureVerifier.verifyEd25519(publicKey, byteArrayOf(), signature))
    }

    @Test
    fun rejectsModifiedPayloadAndMalformedKeyOrSignature() {
        val publicKey = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val signature = hex(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
        )

        assertFalse(CoreCatalogSignatureVerifier.verifyEd25519(publicKey, "alterado".toByteArray(), signature))
        assertFalse(CoreCatalogSignatureVerifier.verifyEd25519(byteArrayOf(1), byteArrayOf(), signature))
        assertFalse(CoreCatalogSignatureVerifier.verifyEd25519(publicKey, byteArrayOf(), byteArrayOf(1)))
    }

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
        val invalid = SignedCoreCatalogEnvelope(
            payload = "catalog".toByteArray(),
            signatureBase64 = "invalid",
            keyId = "official",
            catalogVersion = 0L,
            expiresAtEpochSeconds = 2_000L
        )
        assertFalse(CoreCatalogSignatureVerifier.verifyEnvelope(invalid, nowEpochSeconds = 1_000L))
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

    private fun hex(value: String): ByteArray =
        value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
