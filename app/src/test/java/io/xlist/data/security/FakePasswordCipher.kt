package io.xlist.data.security

/**
 * 可逆假加密（测试用）：Robolectric 没有 AndroidKeyStore，
 * 验证「落库为密文、读出还原」的接线用它替代 [KeystorePasswordCipher]。
 * 无前缀值按旧明文兼容原样读出（与真实现同语义）。
 */
class FakePasswordCipher : PasswordCipher {
    override fun encrypt(plain: String) = "enc:$plain"
    override fun decrypt(stored: String) =
        if (stored.startsWith("enc:")) stored.removePrefix("enc:") else stored
}
