package io.xlist.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 目录密码的落库加解密（对应报告 P1「密码明文」）。
 * 库里只存密文；解不开的旧值按明文兼容读出，下次保存自然转密。
 */
interface PasswordCipher {
    fun encrypt(plain: String): String
    fun decrypt(stored: String): String
}

/**
 * Android Keystore AES/GCM 实现：密钥不出安全硬件，App 卸载即失效。
 *
 * 存储格式：`v1:` + Base64(IV(12B) + 密文+GCM tag)。
 * [keyProvider] 仅供测试注入普通 AES 密钥 —— Robolectric 没有 AndroidKeyStore provider，
 * 默认参数走真机路径。
 */
class KeystorePasswordCipher(
    private val keyProvider: () -> SecretKey = { androidKeyStoreKey() },
) : PasswordCipher {

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        val payload = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return PREFIX + Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    override fun decrypt(stored: String): String {
        // 旧明文行（无版本前缀）：原样返回，下次保存时转密
        if (!stored.startsWith(PREFIX)) return stored
        return runCatching {
            val payload = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                keyProvider(),
                GCMParameterSpec(128, payload, 0, IV_SIZE),
            )
            String(cipher.doFinal(payload, IV_SIZE, payload.size - IV_SIZE), Charsets.UTF_8)
        }.getOrDefault(stored) // 密文损坏/密钥失效：宁可退回原串，不把用户锁在门外
    }

    companion object {
        private const val PREFIX = "v1:"
        private const val IV_SIZE = 12
        private const val KEY_ALIAS = "xlist_password_cipher"

        private fun androidKeyStoreKey(): SecretKey {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)
                ?.let { return it.secretKey }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            return generator.generateKey()
        }
    }
}
