package com.hoshina.days

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class DeepSeekCredential(context: Context, private val slot: String = "deepseek") {
    private val prefs = context.getSharedPreferences("deepseek_credentials", Context.MODE_PRIVATE)
    private val preferenceKey = if (slot == "deepseek") "encrypted_key" else "encrypted_$slot"
    private val alias = "hoshina.$slot.api"
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun read(): String {
        val payload = prefs.getString(preferenceKey, null) ?: return ""
        val parts = payload.split(':', limit = 2)
        val key = store.getKey(alias, null) as? SecretKey ?: error("缺少加密密钥")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        return cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }

    fun save(value: String) {
        if (value.isBlank()) {
            check(prefs.edit().remove(preferenceKey).commit())
            return
        }
        val key = store.getKey(alias, null) as? SecretKey ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build())
            }.generateKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val payload = listOf(cipher.iv, encrypted).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
        check(prefs.edit().putString(preferenceKey, payload).commit())
    }
}
