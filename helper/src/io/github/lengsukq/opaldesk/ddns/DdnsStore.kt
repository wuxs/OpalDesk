package io.github.lengsukq.opaldesk.ddns

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypt the entire configuration with a device-bound, non-exportable AES-GCM key. */
internal class DdnsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("opal_ddns_secure", Context.MODE_PRIVATE)
    private val alias = "opal_ddns_aes_v1"
    private val aad = "OpalDesk DDNS configuration v1".toByteArray(Charsets.UTF_8)

    private fun key(create: Boolean): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        if (!create) throw DdnsFailure(DdnsError.STORAGE)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    fun read(): DdnsConfig? {
        val encrypted = prefs.getString("configuration_v1", null) ?: return null
        try {
            val raw = Base64.decode(encrypted, Base64.NO_WRAP)
            require(raw.size > 28)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
            cipher.updateAAD(aad)
            val data = JSONObject(String(cipher.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8))
            return DdnsValidation.validate(DdnsConfig(
                DdnsProvider.valueOf(data.getString("provider")), data.getString("hostname"),
                data.getString("zone"), data.getString("recordId"), data.getString("accessId"),
                data.getString("secret"), data.getBoolean("enabled"),
            ))
        } catch (_: Exception) { throw DdnsFailure(DdnsError.STORAGE) }
    }

    fun write(config: DdnsConfig) {
        try {
            val data = JSONObject().put("provider", config.provider.name).put("hostname", config.hostname)
                .put("zone", config.zone).put("recordId", config.recordId).put("accessId", config.accessId)
                .put("secret", config.secret).put("enabled", config.enabled).toString().toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(true))
            cipher.updateAAD(aad)
            require(cipher.iv.size == 12)
            val encrypted = try { cipher.iv + cipher.doFinal(data) } finally { data.fill(0) }
            if (!prefs.edit().putString("configuration_v1", Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit()) {
                throw DdnsFailure(DdnsError.STORAGE)
            }
        } catch (_: Exception) { throw DdnsFailure(DdnsError.STORAGE) }
    }
}
