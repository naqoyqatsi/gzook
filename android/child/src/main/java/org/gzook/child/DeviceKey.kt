package org.gzook.child

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/** The P-256 key that this phone logs in with. It never leaves Android's key store. */
object DeviceKey {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "device"

    private val keys: KeyStore by lazy { KeyStore.getInstance(STORE).apply { load(null) } }

    /** The public key in SPKI format, in base64. Creates the key the first time. */
    @Synchronized
    fun publicKey(): String {
        if (!keys.containsAlias(ALIAS)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).apply {
                initialize(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build(),
                )
            }.generateKeyPair()
        }
        return Base64.getEncoder().encodeToString(keys.getCertificate(ALIAS).publicKey.encoded)
    }

    /** Makes [publicKey] create a new key the next time. */
    @Synchronized
    fun delete() = keys.deleteEntry(ALIAS)

    fun sign(text: String): String {
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(keys.getKey(ALIAS, null) as PrivateKey)
            update(text.toByteArray())
            sign()
        }
        return Base64.getEncoder().encodeToString(rawSignature(der))
    }
}

/** What a device signs to log in. */
fun loginText(server: String, deviceId: String, challenge: String) =
    "gzook-login-v1\n$server\n$deviceId\n$challenge"

/**
 * Converts a P-256 signature from DER, a sequence of the integers r and s, to the 64 bytes `r || s`.
 * Both integers are short enough that every length takes one byte.
 */
fun rawSignature(der: ByteArray): ByteArray {
    val raw = ByteArray(64)
    var at = 2
    for (end in listOf(32, 64)) {
        val length = der[at + 1].toInt()
        val number = BigInteger(der.copyOfRange(at + 2, at + 2 + length)).toByteArray().dropWhile { it == 0.toByte() }
        number.toByteArray().copyInto(raw, end - number.size)
        at += 2 + length
    }
    return raw
}
