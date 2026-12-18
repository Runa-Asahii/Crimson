package com.barroute.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class KeyStoreCryptoManager @Inject constructor() {
    @Volatile private var cachedKey: SecretKey? = null

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        cachedKey?.let { return it }
        val alias = "bar_route_master_key"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null) as? SecretKey
        val resolved =
            existing
                ?: KeyGenerator.getInstance("AES", "AndroidKeyStore")
                    .apply {
                        init(
                            KeyGenParameterSpec.Builder(
                                    alias,
                                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                                )
                                .setKeySize(256)
                                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                                .build()
                        )
                    }
                    .generateKey()
        cachedKey = resolved
        return resolved
    }

    fun encrypt(value: String?): String? =
        value
            ?.takeIf { it.isNotEmpty() }
            ?.let { plain ->
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                check(cipher.iv.size == 12)
                Base64.getEncoder()
                    .encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
            }

    fun decrypt(value: String?): String? =
        value?.let { encoded ->
            runCatching {
                    val bytes = Base64.getDecoder().decode(encoded)
                    require(bytes.size >= 28)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(
                        Cipher.DECRYPT_MODE,
                        getOrCreateKey(),
                        GCMParameterSpec(128, bytes, 0, 12),
                    )
                    cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
                }
                .getOrNull()
        }
}
