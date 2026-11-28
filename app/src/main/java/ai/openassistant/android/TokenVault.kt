package ai.openassistant.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class TokenVault(context: Context) {
    private val prefs = context.getSharedPreferences("siwc_local_vault", Context.MODE_PRIVATE)
    private val alias = "open_assistant_siwc_aes_gcm"

    fun getOrCreateHostId(): String {
        val existing = prefs.getString("host_id", null)
        if (existing != null) return existing
        val created = "urn:uuid:${java.util.UUID.randomUUID()}"
        prefs.edit().putString("host_id", created).apply()
        return created
    }

    fun save(token: JSONObject, account: ConnectedAccount, scopes: Set<String>) {
        val record = JSONObject()
            .put("email", account.email)
            .put("subject", account.subject)
            .put("client_id", account.clientId)
            .put("access_token", token.getString("access_token"))
            .put("refresh_token", token.optString("refresh_token"))
            .put("id_token", token.getString("id_token"))
            .put("token_type", token.optString("token_type", "Bearer"))
            .put("expires_in", token.optLong("expires_in", 3600))
            .put("saved_at_ms", System.currentTimeMillis())
            .put("scopes", scopes.joinToString(" "))
        val encrypted = encrypt(record.toString().toByteArray(StandardCharsets.UTF_8))
        prefs.edit()
            .putString("credential_iv", Base64.encodeToString(encrypted.first, Base64.NO_WRAP))
            .putString("credential_ciphertext", Base64.encodeToString(encrypted.second, Base64.NO_WRAP))
            .apply()
    }

    fun accessToken(): String? = readRecord()?.optString("access_token")?.takeIf { it.isNotBlank() }

    fun loadAccount(): ConnectedAccount? {
        val record = readRecord() ?: return null
        val scopes = record.optString("scopes").split(" ").toSet()
        if ("chatgpt.tokens.use.direct" !in scopes || "resource.invoke" !in scopes) return null
        val subject = record.optString("subject")
        val clientId = record.optString("client_id")
        if (subject.isBlank() || clientId.isBlank()) return null
        return ConnectedAccount(record.optString("email"), subject, clientId)
    }

    private fun readRecord(): JSONObject? {
        val iv = prefs.getString("credential_iv", null) ?: return null
        val ciphertext = prefs.getString("credential_ciphertext", null) ?: return null
        return runCatching {
            val clear = decrypt(
                Base64.decode(iv, Base64.NO_WRAP),
                Base64.decode(ciphertext, Base64.NO_WRAP)
            )
            JSONObject(String(clear, StandardCharsets.UTF_8))
        }.getOrNull()
    }

    private fun encrypt(clear: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return cipher.iv to cipher.doFinal(clear)
    }

    private fun decrypt(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
