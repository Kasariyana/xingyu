package com.aichat.local.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyVaultTest {

    @Test
    fun isPublicCleartextHttp_detectsPublicHttp() {
        assertTrue(KeyVault.isPublicCleartextHttp("http://api.example.com/v1"))
        assertTrue(KeyVault.isPublicCleartextHttp("http://api.deepseek.com"))
        assertTrue(KeyVault.isPublicCleartextHttp("HTTP://8.8.8.8:8080/v1"))
        assertTrue(KeyVault.isPublicCleartextHttp("http://172.32.0.1:8000/v1"))
        assertTrue(KeyVault.isPublicCleartextHttp("http://172.15.255.1/v1"))
    }

    @Test
    fun isPublicCleartextHttp_allowsHttpsAndPrivateLan() {
        assertFalse(KeyVault.isPublicCleartextHttp("https://api.deepseek.com/v1"))
        assertFalse(KeyVault.isPublicCleartextHttp("http://localhost:11434/v1"))
        assertFalse(KeyVault.isPublicCleartextHttp("http://127.0.0.1:11434/v1"))
        assertFalse(KeyVault.isPublicCleartextHttp("http://[::1]:11434/v1"))
        assertFalse(KeyVault.isPublicCleartextHttp("http://192.168.1.100:11434/v1"))
        assertFalse(KeyVault.isPublicCleartextHttp("http://10.0.0.5:8080/v1"))
        assertFalse(KeyVault.isPublicCleartextHttp("http://172.16.0.1:8080/v1"))
        assertFalse(KeyVault.isPublicCleartextHttp("http://172.31.255.254:8080/v1"))
        assertFalse(KeyVault.isPublicCleartextHttp("http://my-mac.local:11434/v1"))
        assertFalse(KeyVault.isPublicCleartextHttp(""))
        assertFalse(KeyVault.isPublicCleartextHttp("   "))
    }

    @Test
    fun decrypt_passesThroughPlaintextForBackwardCompat() {
        assertEquals("", KeyVault.decrypt(""))
        assertEquals("sk-legacy-plaintext-key", KeyVault.decrypt("sk-legacy-plaintext-key"))
    }
}
