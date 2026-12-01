package ai.openassistant.android

import ai.openassistant.android.auth.CredentialStore
import ai.openassistant.android.auth.StoredTokens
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

internal class TokenVault(context: Context) : CredentialStore {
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
        // Review fix (A2): a completed sign-in starts a new credential generation, under the same lock
        // as refresh and sign-out, so a refresh that was in flight can never overwrite it.
        synchronized(LOCK) {
            prefs.edit()
                .putString("credential_iv", Base64.encodeToString(encrypted.first, Base64.NO_WRAP))
                .putString("credential_ciphertext", Base64.encodeToString(encrypted.second, Base64.NO_WRAP))
                .putLong(GENERATION, generation() + 1)
                .apply()
        }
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

    // --- Refresh support (A2). Sign-in writes through save() above; every credential change, sign-in
    // included, happens under LOCK, shared by all TokenVault instances in the process. ---

    override fun loadTokens(): StoredTokens? = synchronized(LOCK) {
        val record = readRecord() ?: return null
        val access = record.optString("access_token").takeIf { it.isNotBlank() } ?: return null
        val clientId = record.optString("client_id").takeIf { it.isNotBlank() } ?: return null
        return StoredTokens(
            accessToken = access,
            refreshToken = record.optString("refresh_token"),
            idToken = record.optString("id_token").takeIf { it.isNotBlank() },
            clientId = clientId,
            expiresAtMs = record.optLong("saved_at_ms") + record.optLong("expires_in", 3600) * 1000,
            scopes = record.optString("scopes").split(" ").filter { it.isNotBlank() }.toSet(),
            generation = generation(),
        )
    }

    override fun replaceTokens(expected: StoredTokens, next: StoredTokens): Boolean = synchronized(LOCK) {
        if (generation() != expected.generation) return false
        val record = readRecord() ?: return false
        if (record.optString("refresh_token") != expected.refreshToken) return false
        val now = System.currentTimeMillis()
        record.put("access_token", next.accessToken)
            .put("refresh_token", next.refreshToken)
            .put("expires_in", ((next.expiresAtMs - now) / 1000).coerceAtLeast(0))
            .put("saved_at_ms", now)
            .put("scopes", next.scopes.joinToString(" "))
        next.idToken?.let { record.put("id_token", it) }
        writeRecord(record)
        return true
    }

    override fun clearTokensIf(expected: StoredTokens): Boolean = synchronized(LOCK) {
        if (generation() != expected.generation) return false
        if (readRecord()?.optString("refresh_token") != expected.refreshToken) return false
        clearTokens()
        return true
    }

    /** Removes the tokens unconditionally and starts a new generation; the host id stays. */
    fun clearTokens() = synchronized(LOCK) {
        prefs.edit().remove("credential_iv").remove("credential_ciphertext").putLong(GENERATION, generation() + 1).commit()
        Unit
    }

    private fun generation(): Long = prefs.getLong(GENERATION, 0L)

    private fun writeRecord(record: JSONObject) {
        val encrypted = encrypt(record.toString().toByteArray(StandardCharsets.UTF_8))
        prefs.edit()
            .putString("credential_iv", Base64.encodeToString(encrypted.first, Base64.NO_WRAP))
            .putString("credential_ciphertext", Base64.encodeToString(encrypted.second, Base64.NO_WRAP))
            .commit()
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

    private companion object {
        /** One lock for every instance: they all share the same preferences file. */
        val LOCK = Any()
        const val GENERATION = "credential_generation"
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
