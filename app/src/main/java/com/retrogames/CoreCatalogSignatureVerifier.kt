package com.retrogames

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Fail-closed Ed25519 verifier for signed core-catalog payloads.
 *
 * The payload must be the exact byte sequence covered by the detached signature.
 * Do not parse and re-serialize JSON before verification. A production public key
 * must be pinned in TRUSTED_PUBLIC_KEYS after its fingerprint is verified out of band.
 */
object CoreCatalogSignatureVerifier {
    // Intentionally empty: no publisher key has been provisioned yet.
    // An empty/unknown key ID always rejects the catalog.
    private val TRUSTED_PUBLIC_KEYS: Map<String, String> = emptyMap()

    fun verify(payload: ByteArray, signatureBase64: String, keyId: String): Boolean {
        if (payload.isEmpty() || keyId.isBlank() || signatureBase64.isBlank()) return false
        val encodedPublicKey = TRUSTED_PUBLIC_KEYS[keyId] ?: return false

        return runCatching {
            val publicKeyBytes = Base64.getDecoder().decode(encodedPublicKey)
            val signatureBytes = Base64.getDecoder().decode(signatureBase64)
            if (signatureBytes.size != 64) return false

            val publicKey = KeyFactory.getInstance("Ed25519")
                .generatePublic(X509EncodedKeySpec(publicKeyBytes))
            Signature.getInstance("Ed25519").run {
                initVerify(publicKey)
                update(payload)
                verify(signatureBytes)
            }
        }.getOrDefault(false)
    }

    /** Exposed for diagnostics/tests; never returns key material. */
    fun isPublisherKeyConfigured(keyId: String): Boolean =
        keyId.isNotBlank() && TRUSTED_PUBLIC_KEYS.containsKey(keyId)
}
