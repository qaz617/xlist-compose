package io.xlist.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import javax.crypto.KeyGenerator

/**
 * KeystorePasswordCipher：注入普通 AES 密钥跑全链路（Robolectric 没有 AndroidKeyStore provider，
 * 真实 Keystore 路径靠真机验证；Robolectric 只为 android.util.Base64）。
 */
@RunWith(RobolectricTestRunner::class)
class PasswordCipherTest {

    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val cipher = KeystorePasswordCipher(keyProvider = { key })

    @Test
    fun roundTrip() {
        val stored = cipher.encrypt("secret")
        assertNotEquals("secret", stored)
        assertTrue(stored.startsWith("v1:"))
        assertEquals("secret", cipher.decrypt(stored))
    }

    @Test
    fun legacyPlaintextPassesThrough() {
        // 版本前缀缺失 = 旧明文行：原样读出，不把用户锁在门外
        assertEquals("old-plain", cipher.decrypt("old-plain"))
    }

    @Test
    fun corruptPayloadFallsBackToStoredValue() {
        assertEquals("v1:broken!!", cipher.decrypt("v1:broken!!"))
    }

    @Test
    fun differentCiphertextEachTime() {
        // GCM 随机 IV：同明文两次加密结果必须不同
        assertNotEquals(cipher.encrypt("same"), cipher.encrypt("same"))
    }
}
