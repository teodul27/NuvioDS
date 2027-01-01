package com.nuvio.app.features.player

import com.nuvio.app.core.storage.ProfileScopedKey
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

internal actual object AiSubtitleCredentialStorage {
    private const val KEY = "gemini_api_key"
    private const val GROQ_KEY = "groq_api_key"
    private const val SERVICE = "com.nuvio.media.ai-subtitles"

    actual fun loadGeminiApiKey(): String? = loadKey(KEY)

    actual fun saveGeminiApiKey(value: String?) {
        saveKey(KEY, value)
    }

    actual fun loadGroqApiKey(): String? = loadKey(GROQ_KEY)

    actual fun saveGroqApiKey(value: String?) {
        saveKey(GROQ_KEY, value)
    }

    private fun loadKey(key: String): String? = withQuery(key) { query ->
        CFDictionarySetValue(query, kSecReturnData, kCFBooleanTrue)
        CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
        memScoped {
            val result = alloc<CFTypeRefVar>()
            val status = SecItemCopyMatching(query, result.ptr)
            if (status == errSecItemNotFound) return@memScoped null
            check(status == errSecSuccess) { "Unable to read AI API key from Keychain" }
            val data: CFDataRef = result.value?.reinterpret()
                ?: error("Unable to decode AI API key from Keychain")
            try {
                val length = CFDataGetLength(data).toInt()
                val bytes = CFDataGetBytePtr(data)
                    ?: error("Unable to read AI API key bytes from Keychain")
                ByteArray(length) { index -> bytes[index].toByte() }.decodeToString()
            } finally {
                CFRelease(data)
            }
        }
    }

    private fun saveKey(key: String, value: String?) {
        withQuery(key) { query -> SecItemDelete(query) }
        if (value.isNullOrBlank()) return
        withQuery(key) { query ->
            val bytes = value.encodeToByteArray().toUByteArray()
            val data = CFDataCreate(null, bytes.refTo(0), bytes.size.toLong())
                ?: error("Unable to encode AI API key")
            try {
                CFDictionarySetValue(query, kSecValueData, data)
                check(SecItemAdd(query, null) == errSecSuccess) { "Unable to save AI API key to Keychain" }
            } finally {
                CFRelease(data)
            }
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    private inline fun <T> withQuery(key: String, block: (CFMutableDictionaryRef) -> T): T {
        val service = CFStringCreateWithCString(null, SERVICE, kCFStringEncodingUTF8)
            ?: error("Unable to encode AI subtitle Keychain service")
        val account = CFStringCreateWithCString(
            null,
            ProfileScopedKey.of(key),
            kCFStringEncodingUTF8,
        ) ?: error("Unable to encode AI subtitle Keychain account")
        val query = CFDictionaryCreateMutable(null, 0L, null, null)
            ?: error("Unable to create AI subtitle Keychain query")
        try {
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionarySetValue(query, kSecAttrService, service)
            CFDictionarySetValue(query, kSecAttrAccount, account)
            return block(query)
        } finally {
            CFRelease(query)
            CFRelease(account)
            CFRelease(service)
        }
    }
}
