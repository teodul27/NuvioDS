package com.nuvio.app.features.usenet

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class UsenetBackup(
    val sources: UsenetSourceConfiguration,
    val engine: UsenetConfiguration,
)

/** Versioned, authenticated backup. The header, salt and nonce are authenticated as AAD. */
internal object UsenetBackupCodec {
    const val MAX_BYTES = 2 * 1024 * 1024
    const val MIN_PASSWORD_LENGTH = 12
    private const val ITERATIONS = 600_000
    private const val SALT_SIZE = 16
    private const val NONCE_SIZE = 12
    private const val TAG_SIZE = 16
    private val magic = "NUVIO-USENET\u0001".toByteArray(Charsets.US_ASCII)
    private val random = SecureRandom()
    private val json = Json { encodeDefaults = true }

    fun encrypt(backup: UsenetBackup, password: CharArray): ByteArray {
        require(password.size >= MIN_PASSWORD_LENGTH)
        backup.sources.validate()
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val header = magic + salt + nonce
        val plaintext = json.encodeToString(UsenetBackup.serializer(), backup).toByteArray(Charsets.UTF_8)
        require(plaintext.size <= MAX_BYTES - header.size - TAG_SIZE)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, nonce))
            cipher.updateAAD(header)
            return header + cipher.doFinal(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    fun decrypt(data: ByteArray, password: CharArray): UsenetBackup {
        val headerSize = magic.size + SALT_SIZE + NONCE_SIZE
        require(data.size in (headerSize + TAG_SIZE)..MAX_BYTES)
        require(data.copyOfRange(0, magic.size).contentEquals(magic))
        val salt = data.copyOfRange(magic.size, magic.size + SALT_SIZE)
        val nonce = data.copyOfRange(magic.size + SALT_SIZE, headerSize)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, nonce))
        cipher.updateAAD(data, 0, headerSize)
        val plaintext = cipher.doFinal(data, headerSize, data.size - headerSize)
        try {
            return json.decodeFromString(UsenetBackup.serializer(), plaintext.toString(Charsets.UTF_8)).also {
                it.sources.validate()
            }
        } finally {
            plaintext.fill(0)
        }
    }

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return try {
                SecretKeySpec(bytes, "AES")
            } finally {
                bytes.fill(0)
            }
        } finally {
            spec.clearPassword()
        }
    }
}
