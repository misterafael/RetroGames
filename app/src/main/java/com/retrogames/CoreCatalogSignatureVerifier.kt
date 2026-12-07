package com.retrogames

import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.io.ByteArrayOutputStream

/**
 * Fail-closed Ed25519 verifier for signed core-catalog payloads.
 *
 * Trusted public keys are raw 32-byte Ed25519 keys encoded as Base64.
 * The payload must be the exact byte sequence covered by the detached signature.
 * Do not parse and re-serialize JSON before verification.
 */
data class SignedCoreCatalogEnvelope(
    val payload: ByteArray,
    val signatureBase64: String,
    val keyId: String,
    val catalogVersion: Long,
    val expiresAtEpochSeconds: Long
)

object CoreCatalogSignatureVerifier {
    // Intentionally empty: no publisher key has been provisioned yet.
    // An empty/unknown key ID always rejects the catalog.
    private val TRUSTED_PUBLIC_KEYS: Map<String, String> = emptyMap()

    /**
     * Validates envelope metadata and signature before a caller parses the payload.
     * The caller must pass the exact signed payload bytes, unchanged.
     */
    fun verifyEnvelope(
        envelope: SignedCoreCatalogEnvelope,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1_000L
    ): Boolean {
        if (envelope.catalogVersion <= 0L) return false
        if (envelope.expiresAtEpochSeconds <= nowEpochSeconds) return false
        if (envelope.payload.isEmpty()) return false
        return verify(envelope.payload, envelope.signatureBase64, envelope.keyId)
    }

    fun verify(payload: ByteArray, signatureBase64: String, keyId: String): Boolean {
        if (payload.isEmpty() || keyId.isBlank() || signatureBase64.isBlank()) return false
        val encodedPublicKey = TRUSTED_PUBLIC_KEYS[keyId] ?: return false

        return runCatching {
            val publicKeyBytes = decodeBase64(encodedPublicKey) ?: return false
            val signatureBytes = decodeBase64(signatureBase64) ?: return false
            verifyEd25519(publicKeyBytes, payload, signatureBytes)
        }.getOrDefault(false)
    }

    /** Uses Bouncy Castle's lightweight Ed25519 implementation on all supported Android APIs. */
    internal fun verifyEd25519(
        publicKeyBytes: ByteArray,
        payload: ByteArray,
        signatureBytes: ByteArray
    ): Boolean {
        if (publicKeyBytes.size != 32 || signatureBytes.size != 64) return false
        return runCatching {
            val publicKey = Ed25519PublicKeyParameters(publicKeyBytes, 0)
            Ed25519Signer().run {
                init(false, publicKey)
                update(payload, 0, payload.size)
                verifySignature(signatureBytes)
            }
        }.getOrDefault(false)
    }

    private fun decodeBase64(value: String): ByteArray? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val clean = value.trim()
        if (clean.isEmpty() || clean.length % 4 != 0) return null
        val output = ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        var paddingStarted = false
        var padding = 0
        for (char in clean) {
            if (char == '=') {
                paddingStarted = true
                padding++
                if (padding > 2) return null
                continue
            }
            if (paddingStarted) return null
            val digit = alphabet.indexOf(char)
            if (digit < 0) return null
            buffer = (buffer shl 6) or digit
            bits += 6
            if (bits >= 8) {
                bits -= 8
                output.write((buffer shr bits) and 0xff)
            }
        }
        if (padding == 1 && bits != 2) return null
        if (padding == 2 && bits != 4) return null
        if (padding == 0 && bits != 0) return null
        return output.toByteArray()
    }

    /** Exposed for diagnostics/tests; never returns key material. */
    fun isPublisherKeyConfigured(keyId: String): Boolean =
        keyId.isNotBlank() && TRUSTED_PUBLIC_KEYS.containsKey(keyId)
}
