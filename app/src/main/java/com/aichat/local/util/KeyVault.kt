package com.aichat.local.util

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 基于 Android Keystore (AES-256-GCM) 的本地 API Key 透明加解密保险箱，
 * 以及公网明文 HTTP 风险检测工具。
 * - 自动兼容旧版明文数据（无 "enc:v1:" 前缀直接返回原文，下次保存自动升级加密）
 */
object KeyVault {
    private const val TAG = "KeyVault"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "xingyu_api_key_vault_v1"
    private const val PREFIX = "enc:v1:"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    @Synchronized
    private fun getOrCreateKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
                val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                gen.init(spec)
                gen.generateKey()
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Keystore unavailable, falling back to plaintext: ${e.message}")
            null
        }
    }

    fun encrypt(plain: String): String {
        val trimmed = plain.trim()
        if (trimmed.isEmpty() || trimmed.startsWith(PREFIX)) return trimmed
        val key = getOrCreateKey() ?: return trimmed
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + cipherBytes.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
            PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (e: Exception) {
            AppLogger.w(TAG, "Encrypt failed: ${e.message}")
            trimmed
        }
    }

    fun decrypt(stored: String): String {
        if (stored.isEmpty() || !stored.startsWith(PREFIX)) return stored
        val key = getOrCreateKey() ?: return ""
        return try {
            val payload = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            if (payload.size <= IV_LEN) return ""
            val iv = payload.copyOfRange(0, IV_LEN)
            val cipherBytes = payload.copyOfRange(IV_LEN, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (e: Exception) {
            AppLogger.w(TAG, "Decrypt failed: ${e.message}")
            ""
        }
    }

    /**
     * 判断是否为公网明文 http:// 地址（排除 localhost、127.x、10.x、192.168.x、172.16-31.x 等本机/局域网地址）。
     */
    fun isPublicCleartextHttp(url: String): Boolean {
        val u = url.trim().lowercase()
        if (!u.startsWith("http://")) return false
        val host = try {
            URI(u).host?.lowercase().orEmpty()
        } catch (_: Exception) {
            u.removePrefix("http://").substringBefore("/").substringBefore(":").lowercase()
        }
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "::1" || host == "[::1]" || host.endsWith(".local")) return false
        if (host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.")) return false
        val m172 = Regex("^172\\.(\\d{1,3})\\.").find(host)
        if (m172 != null) {
            val second = m172.groupValues[1].toIntOrNull() ?: -1
            if (second in 16..31) return false
        }
        return true
    }
}
