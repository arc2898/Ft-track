package com.arc2898.selftrack.security

import android.content.Context
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class EncryptedStorageManager(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val encryptedPrefs = EncryptedSharedPreferences.create(
        context,
        "self_track_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private val dataKey: SecretKeySpec by lazy {
        val existingKeyHex = encryptedPrefs.getString("app_data_secret_key", null)
        if (existingKeyHex != null) {
            val decoded = Base64.decode(existingKeyHex, Base64.NO_WRAP)
            SecretKeySpec(decoded, "AES")
        } else {
            val newKey = ByteArray(32)
            SecureRandom().nextBytes(newKey)
            val encoded = Base64.encodeToString(newKey, Base64.NO_WRAP)
            encryptedPrefs.edit().putString("app_data_secret_key", encoded).apply()
            SecretKeySpec(newKey, "AES")
        }
    }

    fun encryptData(plainText: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, dataKey)
        val iv = cipher.iv
        val encryptedBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encryptedBytes.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encryptedBytes, 0, combined, iv.size, encryptedBytes.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decryptData(cipherText: String): String {
        val combined = Base64.decode(cipherText, Base64.NO_WRAP)
        val iv = ByteArray(12)
        System.arraycopy(combined, 0, iv, 0, 12)
        val encryptedBytes = ByteArray(combined.size - 12)
        System.arraycopy(combined, 12, encryptedBytes, 0, encryptedBytes.size)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(128, iv)
        cipher.init(Cipher.DECRYPT_MODE, dataKey, spec)
        val decryptedBytes = cipher.doFinal(encryptedBytes)
        return String(decryptedBytes, Charsets.UTF_8)
    }

    fun putSecureString(key: String, value: String) {
        encryptedPrefs.edit().putString(key, encryptData(value)).apply()
    }

    fun getSecureString(key: String, defaultVal: String = ""): String {
        val encrypted = encryptedPrefs.getString(key, null) ?: return defaultVal
        return runCatching { decryptData(encrypted) }.getOrDefault(defaultVal)
    }
}
