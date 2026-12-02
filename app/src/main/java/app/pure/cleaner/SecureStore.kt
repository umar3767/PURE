package app.pure.cleaner

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureStore(context: Context) {
    private val prefs = context.getSharedPreferences("encrypted_local", Context.MODE_PRIVATE)
    private val alias = "pure.local.v1"
    private val aesKey: SecretKey by lazy { loadKey() }
    private fun key(): SecretKey = aesKey
    private fun loadKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun get(name: String): ByteArray? {
        val raw = prefs.getString(name, null) ?: return null
        val packed = Base64.decode(raw, Base64.NO_WRAP)
        require(packed.size > 12)
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, packed.copyOfRange(0, 12)))
            updateAAD(name.toByteArray(Charsets.UTF_8))
            doFinal(packed.copyOfRange(12, packed.size))
        }
    }
    fun put(name: String, data: ByteArray) {
        val packed = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, key())
            updateAAD(name.toByteArray(Charsets.UTF_8))
            iv + doFinal(data)
        }
        check(prefs.edit().putString(name, Base64.encodeToString(packed, Base64.NO_WRAP)).commit())
    }
    fun seal(name: String, data: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.ENCRYPT_MODE, key()); updateAAD(name.toByteArray(Charsets.UTF_8)); iv + doFinal(data)
    }
    fun open(name: String, packed: ByteArray): ByteArray {
        require(packed.size >= 28)
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, packed.copyOfRange(0,12)))
            updateAAD(name.toByteArray(Charsets.UTF_8)); doFinal(packed.copyOfRange(12,packed.size))
        }
    }
    private val hmacKey: SecretKey by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "pure.candidates.hmac.v2"
        (ks.getKey(alias,null) as? SecretKey) ?: KeyGenerator.getInstance("HmacSHA256","AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setDigests(KeyProperties.DIGEST_SHA256).build())
        }.generateKey()
    }
    fun token(value: String): String {
        return Base64.encodeToString(javax.crypto.Mac.getInstance("HmacSHA256").run {
            init(hmacKey); doFinal(value.toByteArray(Charsets.UTF_8))
        },Base64.NO_WRAP)
    }
    fun databaseKey(): ByteArray = get("db") ?: ByteArray(32).also { SecureRandom().nextBytes(it); put("db", it) }
}
