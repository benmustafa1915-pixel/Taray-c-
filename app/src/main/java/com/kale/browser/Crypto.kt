package com.kale.browser

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Sifre ozeti ve sifreli yedek icin yardimcilar. Sifreler duz saklanmaz. */
object Crypto {
    private const val ITER = 30_000
    private val rnd = SecureRandom()

    fun newSalt(): String {
        val b = ByteArray(16)
        rnd.nextBytes(b)
        return Base64.encodeToString(b, Base64.NO_WRAP)
    }

    fun hash(password: String, salt: String): String {
        val spec = PBEKeySpec(password.toCharArray(), Base64.decode(salt, Base64.NO_WRAP), ITER, 256)
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return Base64.encodeToString(f.generateSecret(spec).encoded, Base64.NO_WRAP)
    }

    fun verify(password: String, salt: String, expected: String): Boolean {
        val a = hash(password, salt).toByteArray()
        return MessageDigest.isEqual(a, expected.toByteArray())
    }

    /** 20 karakterlik kurtarma anahtari (karisabilecek harfler yok). */
    fun newRecoveryKey(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val sb = StringBuilder()
        for (i in 0 until 20) {
            if (i > 0 && i % 5 == 0) sb.append('-')
            sb.append(chars[rnd.nextInt(chars.length)])
        }
        return sb.toString()
    }

    fun normalizeKey(k: String): String = k.uppercase().filter { it.isLetterOrDigit() }

    /** Yedek dosyasi: [salt:16][iv:12][sifreli veri]. */
    fun encrypt(password: String, plain: ByteArray): ByteArray {
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val key = deriveKey(password, salt)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return salt + iv + c.doFinal(plain)
    }

    fun decrypt(password: String, data: ByteArray): ByteArray {
        require(data.size > 28) { "Dosya bozuk" }
        val salt = data.copyOfRange(0, 16)
        val iv = data.copyOfRange(16, 28)
        val body = data.copyOfRange(28, data.size)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        return c.doFinal(body)
    }

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, 100_000, 256)
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(f.generateSecret(spec).encoded, "AES")
    }
}
