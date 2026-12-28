package com.nuvio.app.features.usenet

import javax.crypto.AEADBadTagException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class UsenetBackupTest {
    private val password = "a strong backup password".toCharArray()
    private val backup = UsenetBackup(
        sources = UsenetSourceConfiguration(
            enabled = true,
            providers = listOf(UsenetProvider(name = "Provider", host = "news.example.com", password = "provider-secret")),
            indexers = listOf(UsenetIndexer(name = "Indexer", apiUrl = "https://example.com/api", apiKey = "indexer-secret")),
            progressiveResults = true,
        ),
        engine = UsenetConfiguration(readAhead = 32, allowPrivateNetwork = true),
    )

    @Test
    fun roundTripPreservesAllSettingsWithoutExposingCredentials() {
        val encrypted = UsenetBackupCodec.encrypt(backup, password)
        assertEquals(backup, UsenetBackupCodec.decrypt(encrypted, password))
        val text = encrypted.toString(Charsets.ISO_8859_1)
        assertFalse(text.contains("provider-secret"))
        assertFalse(text.contains("indexer-secret"))
        assertFalse(encrypted.contentEquals(UsenetBackupCodec.encrypt(backup, password)))
    }

    @Test
    fun rejectsWrongPasswordsAndModifiedFiles() {
        val encrypted = UsenetBackupCodec.encrypt(backup, password)
        assertFailsWith<AEADBadTagException> {
            UsenetBackupCodec.decrypt(encrypted, "incorrect password".toCharArray())
        }
        val tampered = encrypted.copyOf().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
        assertFails { UsenetBackupCodec.decrypt(tampered, password) }
        val saltOffset = "NUVIO-USENET\u0001".toByteArray(Charsets.US_ASCII).size
        val modifiedHeader = encrypted.copyOf().apply { this[saltOffset] = (this[saltOffset].toInt() xor 1).toByte() }
        assertFails { UsenetBackupCodec.decrypt(modifiedHeader, password) }
        assertFails { UsenetBackupCodec.decrypt(encrypted.copyOf(10), password) }
        assertFails { UsenetBackupCodec.decrypt(ByteArray(UsenetBackupCodec.MAX_BYTES + 1), password) }
        assertContentEquals("a strong backup password".toCharArray(), password)
    }

    @Test
    fun exportRejectsShortPasswords() {
        assertFails { UsenetBackupCodec.encrypt(backup, "short".toCharArray()) }
    }
}
