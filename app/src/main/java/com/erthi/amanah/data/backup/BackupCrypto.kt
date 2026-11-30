package com.erthi.amanah.data.backup

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object BackupCrypto {

    fun pbkdf2Key(passphrase: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 310_000, 256)
        val encoded = try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            SecretKeySpec(encoded, "AES")
        } finally {
            encoded.fill(0)
        }
    }

    // Returns (iv, ciphertext)
    fun encrypt(
        key: SecretKeySpec,
        plaintext: ByteArray,
        associatedData: ByteArray? = null,
    ): Pair<ByteArray, ByteArray> {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        associatedData?.let(cipher::updateAAD)
        return Pair(iv, cipher.doFinal(plaintext))
    }

    fun decrypt(
        key: SecretKeySpec,
        iv: ByteArray,
        ciphertext: ByteArray,
        associatedData: ByteArray? = null,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        associatedData?.let(cipher::updateAAD)
        return cipher.doFinal(ciphertext)
    }
}
