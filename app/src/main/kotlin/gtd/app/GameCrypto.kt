// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app

import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** One key for each direction. They are only for this connection, and have nothing to do with synchronising. */
class GameKeys(val toGame: ByteArray, val toUrdimbre: ByteArray)

/** How the connection with a game agrees on its keys and encrypts, step by step as docs/game.md says. */
object GameCrypto {
    const val NONCE_BYTES = 16
    private const val PROTOCOL = "urdimbre game 1"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    fun nonce() = ByteArray(NONCE_BYTES).also(random::nextBytes)

    /**
     * The side of Urdimbre while connecting. The game sends first only the [commitment] to its key, so
     * that nobody in between can look for a key that gives the same code.
     */
    class Handshake(private val commitment: ByteArray) {
        private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val key: ByteArray = pair.public.encoded
        val nonce = nonce()

        /** The keys, and the code that the person compares. Throws if the game did not do its part well. */
        fun finish(gameKey: ByteArray, gameNonce: ByteArray): Pair<GameKeys, String> {
            if (gameNonce.size != NONCE_BYTES || !MessageDigest.isEqual(commitment, sha256("$PROTOCOL commitment".encodeToByteArray(), gameKey, gameNonce))) {
                throw GeneralSecurityException("It is not what the game had committed to")
            }
            val shared = KeyAgreement.getInstance("ECDH").run {
                init(pair.private)
                doPhase(publicKey(gameKey), true)
                generateSecret()
            }
            val transcript = sha256(commitment, gameKey, gameNonce, key, nonce)
            // HKDF with SHA-256, whose first block is as long as each key.
            val secret = hmac(transcript, shared)
            fun derive(what: String) = hmac(secret, "$PROTOCOL $what".encodeToByteArray() + 1)
            val number = BigInteger(1, sha256("$PROTOCOL code".encodeToByteArray(), transcript).copyOf(8)).mod(BigInteger.valueOf(1_000_000))
            return GameKeys(derive("to game"), derive("to urdimbre")) to number.toString().padStart(6, '0')
        }

        private fun publicKey(encoded: ByteArray): PublicKey {
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(encoded)) as ECPublicKey
            val own = (pair.public as ECPublicKey).params
            val p = (own.curve.field as ECFieldFp).p
            val (x, y) = key.w.affineX to key.w.affineY
            // A point out of the curve could give the private key away.
            val isOnCurve = key.params.curve == own.curve && x.signum() >= 0 && y.signum() >= 0 && x < p && y < p &&
                (y * y - x * x * x - own.curve.a * x - own.curve.b).mod(p).signum() == 0
            if (!isOnCurve) throw GeneralSecurityException("It is not a key of the curve")
            return key
        }
    }

    /** [what] and [request] go in the seal, so that an answer only serves for what was asked. */
    fun seal(key: ByteArray, what: String, request: ByteArray, text: String): ByteArray {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        return iv + cipher(Cipher.ENCRYPT_MODE, key, iv, what, request).doFinal(text.encodeToByteArray())
    }

    /** Throws if it was not sealed with [key] for this [request]. */
    fun open(key: ByteArray, what: String, request: ByteArray, data: ByteArray): String {
        if (data.size <= IV_BYTES) throw GeneralSecurityException("It is too short")
        return cipher(Cipher.DECRYPT_MODE, key, data.copyOf(IV_BYTES), what, request).doFinal(data, IV_BYTES, data.size - IV_BYTES).decodeToString()
    }

    private fun cipher(mode: Int, key: ByteArray, iv: ByteArray, what: String, request: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        updateAAD("$PROTOCOL $what".encodeToByteArray() + request)
    }

    private fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run {
        parts.forEach(::update)
        digest()
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(data)
    }
}
