package com.paypulse.dpc

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

/**
 * Hardware-backed ECDSA (P-256 / secp256r1) key management.
 *
 * The device identity key lives in the Android Keystore under [ALIAS]; its
 * private material never leaves the secure element. This class exposes the
 * public key as X.509/SPKI PEM, DER-encoded signatures (SHA256withECDSA) as
 * base64, and a best-effort attestation chain.
 */
class KeystoreBridge {

    companion object {
        const val ALIAS = "paypulse-device-key"
        private const val PROVIDER = "AndroidKeyStore"
        private const val SIGNATURE_ALG = "SHA256withECDSA"
        private const val KEY_ALGORITHM = "EC"
        private const val CURVE = "secp256r1"
        private const val PEM_TYPE = "PUBLIC KEY"
    }

    private val keyStore: KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    /**
     * Generate (or return the existing) hardware-backed EC P-256 keypair and
     * return the public key as X.509 PEM.
     */
    fun generateKeyPair(): String {
        if (!keyStore.containsAlias(ALIAS)) {
            val generator = KeyPairGenerator.getInstance(KEY_ALGORITHM, PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec(CURVE))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(false)
                .build()
            generator.initialize(spec)
            generator.generateKeyPair()
        }
        return getPublicKeyPem()
            ?: throw IllegalStateException("Failed to obtain public key for alias $ALIAS")
    }

    /** Return the device public key as X.509 PEM, or null if no key exists yet. */
    fun getPublicKeyPem(): String? {
        val certificate = keyStore.getCertificate(ALIAS) ?: return null
        return toPublicKeyPem(certificate.publicKey.encoded)
    }

    /** Sign [data] with the device private key; returns a base64 DER signature. */
    fun sign(data: ByteArray): String {
        val entry = keyStore.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry
            ?: throw IllegalStateException("Device key $ALIAS is not present; enroll first")
        val signature = Signature.getInstance(SIGNATURE_ALG)
        signature.initSign(entry.privateKey)
        signature.update(data)
        return Base64.encodeToString(signature.sign(), Base64.NO_WRAP)
    }

    /** Verify a base64 DER signature over [data] with the given PEM public key. */
    fun verify(publicKeyPem: String, data: ByteArray, signatureBase64: String): Boolean {
        if (publicKeyPem.isBlank() || signatureBase64.isBlank()) return false
        val publicKey = publicKeyFromPem(publicKeyPem)
        val signature = Signature.getInstance(SIGNATURE_ALG)
        signature.initVerify(publicKey)
        signature.update(data)
        return signature.verify(Base64.decode(signatureBase64, Base64.DEFAULT))
    }

    /**
     * Best-effort hardware attestation chain for the device key. Returns a
     * base64-encoded JSON array of DER certificates, or null when unavailable
     * (for example on emulators with no TEE/StrongBox attestation).
     */
    fun getAttestationChain(): String? {
        return try {
            val chain = keyStore.getCertificateChain(ALIAS) ?: return null
            if (chain.isEmpty()) return null
            val json = chain.joinToString(prefix = "[", postfix = "]") { cert ->
                "\"" + Base64.encodeToString(cert.encoded, Base64.NO_WRAP) + "\""
            }
            Base64.encodeToString(json.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

    private fun publicKeyFromPem(pem: String): PublicKey {
        val base64 = pem
            .replace("-----BEGIN $PEM_TYPE-----", "")
            .replace("-----END $PEM_TYPE-----", "")
            .replace(Regex("\\s"), "")
        val der = Base64.decode(base64, Base64.DEFAULT)
        return KeyFactory.getInstance(KEY_ALGORITHM).generatePublic(X509EncodedKeySpec(der))
    }

    private fun toPublicKeyPem(der: ByteArray): String {
        val base64 = Base64.encodeToString(der, Base64.NO_WRAP)
        val builder = StringBuilder()
        builder.append("-----BEGIN $PEM_TYPE-----\n")
        var index = 0
        while (index < base64.length) {
            val end = minOf(index + 64, base64.length)
            builder.append(base64, index, end).append('\n')
            index = end
        }
        builder.append("-----END $PEM_TYPE-----\n")
        return builder.toString()
    }
}
