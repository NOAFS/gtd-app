// SPDX-License-Identifier: GPL-3.0-or-later
package at.favre.lib.hkdf

import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters

/**
 * Takes the place of the library with this name, which kage asks for, so that there is one less to
 * trust. It calculates nothing: Bouncy Castle, which kage also needs, has the same function. It has
 * only what kage uses: if a new version of kage uses more, the tests of the encryption fail.
 */
class HKDF private constructor() {
    fun extract(salt: ByteArray?, inputKeyingMaterial: ByteArray): ByteArray =
        HKDFBytesGenerator(SHA256Digest()).extractPRK(salt, inputKeyingMaterial)

    fun expand(pseudoRandomKey: ByteArray, info: ByteArray?, outLengthBytes: Int): ByteArray =
        generate(HKDFParameters.skipExtractParameters(pseudoRandomKey, info), outLengthBytes)

    fun extractAndExpand(saltExtract: ByteArray?, inputKeyingMaterial: ByteArray, infoExpand: ByteArray?, outLengthByte: Int): ByteArray =
        generate(HKDFParameters(inputKeyingMaterial, saltExtract, infoExpand), outLengthByte)

    private fun generate(parameters: HKDFParameters, length: Int): ByteArray {
        val out = ByteArray(length)
        HKDFBytesGenerator(SHA256Digest()).apply { init(parameters) }.generateBytes(out, 0, length)
        return out
    }

    companion object {
        @JvmStatic fun fromHmacSha256() = HKDF()
    }
}
