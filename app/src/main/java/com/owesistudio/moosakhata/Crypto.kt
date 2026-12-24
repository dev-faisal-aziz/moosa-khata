package com.owesistudio.moosakhata

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** AES-256-GCM authenticated encryption. Envelope: {v,alg,nonce,data,sha256(plaintext)}. */
object Crypto {
    private val random = SecureRandom()

    // Simple khata code (2026-12-24): user ko recovery key / Workspace ID nahi dikhta.
    // Ek hi code se workspace ID aur encryption key dono bante hain — wohi code
    // doosre phone par likho to wohi khata khul jata hai. Code hi chabi hai.
    fun normalizeCode(raw: String): String {
        val code = raw.trim().lowercase()
            .replace(Regex("[\\s_]+"), "-")
            .replace(Regex("-+"), "-").trim('-')
        require(code.length >= 4) { "Code kam se kam 4 harf ka rakhen, masalan moosa-store" }
        require(code.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) {
            "Code mein sirf angrezi harf, number aur - rakhen, masalan moosa-store"
        }
        return code
    }

    fun workspaceIdForCode(code: String): String =
        "mk-" + sha256Hex("moosa-khata-workspace-v1:$code".toByteArray(Charsets.UTF_8)).take(24)

    fun keyForCode(code: String): ByteArray {
        val spec = PBEKeySpec(
            code.toCharArray(),
            "moosa-khata-key-v1:${workspaceIdForCode(code)}".toByteArray(Charsets.UTF_8),
            120_000, 256
        )
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun encrypt(key: ByteArray, plaintext: ByteArray): ByteArray {
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        val ct = cipher.doFinal(plaintext)
        val env = JSONObject()
            .put("v", 1).put("alg", "AES-256-GCM")
            .put("nonce", Base64.encodeToString(nonce, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(ct, Base64.NO_WRAP))
            .put("sha256", sha256Hex(plaintext))
        return env.toString().toByteArray(Charsets.UTF_8)
    }

    fun decrypt(key: ByteArray, envelope: ByteArray): ByteArray {
        val env = JSONObject(String(envelope, Charsets.UTF_8))
        require(env.optString("alg") == "AES-256-GCM") { "Unknown encryption format" }
        val nonce = Base64.decode(env.getString("nonce"), Base64.NO_WRAP)
        val ct = Base64.decode(env.getString("data"), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        val pt = cipher.doFinal(ct) // throws on tampering / wrong key
        require(sha256Hex(pt) == env.optString("sha256")) { "Hash verification failed" }
        return pt
    }

}

/** Secrets (workspace key, GitHub token) encrypted with an Android Keystore key. */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("moosa_khata_master", null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder("moosa_khata_master",
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }
    fun put(name: String, value: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val ct = cipher.doFinal(value)
        prefs.edit()
            .putString(name + "_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(name, Base64.encodeToString(ct, Base64.NO_WRAP)).apply()
    }
    fun get(name: String): ByteArray? {
        val iv = prefs.getString(name + "_iv", null) ?: return null
        val ct = prefs.getString(name, null) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keystoreKey(),
                GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            cipher.doFinal(Base64.decode(ct, Base64.NO_WRAP))
        } catch (e: Exception) { null }
    }
    fun remove(name: String) { prefs.edit().remove(name).remove(name + "_iv").apply() }
}
