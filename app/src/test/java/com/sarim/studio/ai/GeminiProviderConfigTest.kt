package com.sarim.studio.ai

import com.sarim.studio.data.AssetApiKeyStore
import com.sarim.studio.data.SecureKeyVault
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class GeminiProviderConfigTest {
    private class InMemoryVault : SecureKeyVault {
        private val map = mutableMapOf<String, String>()
        override fun put(provider: String, value: String) {
            if (value.isBlank()) map.remove(provider) else map[provider] = value.trim()
        }
        override fun get(provider: String): String? = map[provider]
    }

    @Test
    fun missingKeyIsReportedCleanlyWithoutNetworkCall() = runBlocking {
        var transportCalled = false
        val manager = GeminiKeyManager(
            vault = InMemoryVault(),
            transport = DirectorHttpTransport { _, _, _ ->
                transportCalled = true
                "{}"
            },
        )
        assertFalse(manager.isConfigured())
        assertEquals("Not configured", manager.maskedKey())
        assertNull(manager.createDirectorProvider())

        val result = manager.testKey()
        assertEquals(GeminiKeyTestStatus.MISSING_KEY, result.status)
        assertFalse(result.isSuccess)
        assertFalse(transportCalled)
    }

    @Test
    fun savesMasksReplacesAndRemovesKeySafely() {
        val vault = InMemoryVault()
        val manager = GeminiKeyManager(vault)

        manager.saveKey("  AIzaSyTestKey1234567890ABCD  ")
        assertTrue(manager.isConfigured())
        assertEquals("AIzaSyTestKey1234567890ABCD", manager.getKey())
        assertEquals("AIza••••••••ABCD", manager.maskedKey())
        assertNotNull(manager.createDirectorProvider())

        manager.replaceKey("AIzaSyReplacedKey987654WXYZ")
        assertEquals("AIza••••••••WXYZ", manager.maskedKey())
        assertEquals("AIzaSyReplacedKey987654WXYZ", manager.getKey())

        manager.removeKey()
        assertFalse(manager.isConfigured())
        assertNull(manager.getKey())
        assertEquals("Not configured", manager.maskedKey())

        assertEquals("••••••••", AssetApiKeyStore.maskKey("shortkey"))
    }

    @Test
    fun rejectsMalformedKeys() {
        val manager = GeminiKeyManager(InMemoryVault())
        assertThrows(IllegalArgumentException::class.java) { manager.saveKey("   ") }
        assertThrows(IllegalArgumentException::class.java) { manager.saveKey("short") }
        assertThrows(IllegalArgumentException::class.java) { manager.saveKey("AIza key with spaces") }
        assertThrows(IllegalArgumentException::class.java) { manager.saveKey("AIzaKey\nInjectedHeader") }
    }

    @Test
    fun verifiesValidKeyOverHttpsAndReturnsValidStatus() = runBlocking {
        val vault = InMemoryVault()
        var capturedAuth: String? = null
        var capturedEndpoint: String? = null
        val manager = GeminiKeyManager(
            vault = vault,
            transport = DirectorHttpTransport { endpoint, headers, _ ->
                capturedEndpoint = endpoint
                capturedAuth = headers["Authorization"]
                """{"choices":[{"message":{"content":"OK"}}]}"""
            },
        )
        manager.saveKey("AIzaSyValidKey1234567890")
        val result = manager.testKey()
        assertTrue(result.isSuccess)
        assertEquals(GeminiKeyTestStatus.VALID, result.status)
        assertEquals(GeminiKeyManager.DEFAULT_GEMINI_ENDPOINT, capturedEndpoint)
        assertEquals("Bearer AIzaSyValidKey1234567890", capturedAuth)
    }

    @Test
    fun handlesInvalidKeyQuotaNetworkTimeoutAndRedactsSecretFromErrors() = runBlocking {
        val secret = "AIzaSySuperSecretKey9999"

        fun managerWith(error: Throwable): GeminiKeyManager {
            val vault = InMemoryVault().apply { put("Gemini", secret) }
            return GeminiKeyManager(
                vault = vault,
                transport = DirectorHttpTransport { _, _, _ -> throw error },
            )
        }

        val auth401 = managerWith(IllegalStateException("Gemini provider returned HTTP 401 for $secret")).testKey()
        assertEquals(GeminiKeyTestStatus.INVALID_KEY, auth401.status)
        assertEquals(401, auth401.httpStatus)
        assertFalse(auth401.message.contains(secret))

        val auth403 = managerWith(IllegalStateException("Gemini provider returned HTTP 403")).testKey()
        assertEquals(GeminiKeyTestStatus.INVALID_KEY, auth403.status)

        val quota = managerWith(IllegalStateException("Gemini provider returned HTTP 429")).testKey()
        assertEquals(GeminiKeyTestStatus.QUOTA_EXHAUSTED, quota.status)
        assertEquals(429, quota.httpStatus)

        val timeout = managerWith(SocketTimeoutException("Read timed out")).testKey()
        assertEquals(GeminiKeyTestStatus.TIMEOUT, timeout.status)

        val network = managerWith(IOException("Unable to resolve host")).testKey()
        assertEquals(GeminiKeyTestStatus.NETWORK_ERROR, network.status)

        val leakCheck = managerWith(IllegalStateException("Unexpected error echoing $secret")).testKey()
        assertEquals(GeminiKeyTestStatus.PROVIDER_ERROR, leakCheck.status)
        assertFalse(leakCheck.message.contains(secret))
        assertTrue(leakCheck.message.contains("[REDACTED]"))
    }
}
