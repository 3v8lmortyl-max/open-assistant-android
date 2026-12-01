package ai.openassistant.android

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.openassistant.android.auth.OidcEndpoints
import ai.openassistant.android.auth.TokenRefresher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A2 on the real Android Keystore: tokens are stored AES-GCM encrypted, rotation is compare-and-set,
 * sign-out clears them and keeps the host id. Restores whatever the vault held before.
 * Run on an emulator: on a signed-in phone it would temporarily replace the stored sign-in.
 */
@RunWith(AndroidJUnit4::class)
class TokenVaultInstrumentedTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("siwc_local_vault", Context.MODE_PRIVATE)
    private var backup: Map<String, *> = emptyMap<String, Any>()

    @Before fun saveExisting() {
        backup = prefs.all.toMap()
    }

    @After fun restore() {
        prefs.edit().clear().apply {
            backup.forEach { (k, v) ->
                when (v) {
                    is String -> putString(k, v)
                    is Long -> putLong(k, v)
                }
            }
        }.commit()
    }

    private fun signedIn(vault: TokenVault, access: String = ACCESS, refresh: String = REFRESH, subject: String = "sub-1", expiresIn: Long = 3600) {
        val token = JSONObject()
            .put("access_token", access).put("refresh_token", refresh).put("id_token", "id-token-value")
            .put("expires_in", expiresIn).put("token_type", "Bearer")
        vault.save(token, ConnectedAccount("a@example.com", subject, "oaiapp_test"), setOf("openid", "chatgpt.tokens.use.direct", "resource.invoke"))
    }

    @Test fun tokensAreEncryptedAtRest() {
        val vault = TokenVault(context)
        signedIn(vault)
        prefs.edit().commit() // save() uses apply(); flush to disk before inspecting the file
        val file = File(context.applicationInfo.dataDir, "shared_prefs/siwc_local_vault.xml")
        val raw = if (file.exists()) file.readText() else prefs.all.values.joinToString()
        assertFalse(raw.contains(ACCESS))
        assertFalse(raw.contains(REFRESH))
        assertTrue(raw.contains("credential_ciphertext"))
        val t = vault.loadTokens()!!
        assertEquals(ACCESS, t.accessToken)
        assertEquals(REFRESH, t.refreshToken)
        assertFalse(t.toString().contains(ACCESS) || t.toString().contains(REFRESH))
    }

    @Test fun rotationIsCompareAndSetAndPersisted() {
        val vault = TokenVault(context)
        signedIn(vault)
        val current = vault.loadTokens()!!
        val next = current.copy(accessToken = "access-2", refreshToken = "refresh-2", expiresAtMs = System.currentTimeMillis() + 3_600_000)
        assertFalse(vault.replaceTokens(current.copy(refreshToken = "not-the-current-one"), next))
        assertFalse(vault.replaceTokens(current.copy(generation = current.generation - 1), next))
        assertTrue(vault.replaceTokens(current, next))
        assertEquals("a refresh keeps the sign-in's generation", current.generation, vault.loadTokens()!!.generation)
        val reread = TokenVault(context).loadTokens()!!
        assertEquals("refresh-2", reread.refreshToken)
        assertEquals("access-2", reread.accessToken)
        // The account record survives a refresh.
        assertEquals("sub-1", TokenVault(context).loadAccount()!!.subject)
    }

    @Test fun signOutClearsTokensButKeepsTheHostId() {
        val vault = TokenVault(context)
        val host = vault.getOrCreateHostId()
        signedIn(vault)
        vault.clearTokens()
        assertNull(vault.loadTokens())
        assertNull(vault.loadAccount())
        assertEquals(host, vault.getOrCreateHostId())
    }

    // --- Review fix: sign-in vs refresh race, on the real vault ---

    @Test fun signInStartsANewGenerationThatAStaleRefreshCannotOverwrite() {
        val vault = TokenVault(context)
        signedIn(vault)
        val before = vault.loadTokens()!!
        // A new sign-in from another client instance, with the same refresh-token value.
        signedIn(TokenVault(context), access = "access-NEW", subject = "sub-2")
        val after = vault.loadTokens()!!
        assertTrue(after.generation > before.generation)
        assertFalse(vault.replaceTokens(before, before.copy(accessToken = "access-STALE")))
        assertFalse(vault.clearTokensIf(before))
        assertEquals("access-NEW", vault.loadTokens()!!.accessToken)
        assertEquals("sub-2", vault.loadAccount()!!.subject)
    }

    @Test fun staleInFlightRefreshCannotOverwriteANewerSignInEndToEnd() = runBlocking {
        val vault = TokenVault(context)
        signedIn(vault, expiresIn = 60) // inside the 5-minute margin: the next request refreshes
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            // While the old sign-in's refresh is out, the user signs in again (another client instance).
            signedIn(TokenVault(context), access = "access-NEW", refresh = "refresh-NEW", subject = "sub-2")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"access_token":"access-STALE","refresh_token":"refresh-STALE","expires_in":3600}""".toResponseBody("application/json".toMediaType()))
                .build()
        }).build()
        val refresher = TokenRefresher(vault, http, { OidcEndpoints("https://auth.example.test/token", null) }, lock = Mutex())
        assertEquals("the caller gets the newer sign-in's token", "access-NEW", refresher.accessToken())
        val stored = TokenVault(context).loadTokens()!!
        assertEquals("access-NEW", stored.accessToken)
        assertEquals("refresh-NEW", stored.refreshToken)
        assertEquals("sub-2", TokenVault(context).loadAccount()!!.subject)
    }

    @Test fun concurrentSignInsAndRefreshesNeverLeaveAStaleRefresh() {
        signedIn(TokenVault(context))
        val pool = Executors.newFixedThreadPool(6)
        val start = CountDownLatch(1)
        repeat(60) { i ->
            pool.execute {
                start.await()
                val v = TokenVault(context)
                if (i % 3 == 0) {
                    signedIn(v, access = "signin-$i", refresh = "refresh-signin-$i")
                } else {
                    val seen = v.loadTokens() ?: return@execute
                    v.replaceTokens(seen, seen.copy(accessToken = "refresh-of-gen-${seen.generation}", refreshToken = "rotated-$i"))
                }
            }
        }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(120, TimeUnit.SECONDS))
        val final = TokenVault(context).loadTokens()!!
        // Either a sign-in is the latest write, or a refresh that was applied to the latest sign-in.
        if (final.accessToken.startsWith("refresh-of-gen-")) {
            assertEquals(final.generation, final.accessToken.removePrefix("refresh-of-gen-").toLong())
        } else {
            assertTrue(final.accessToken, final.accessToken.startsWith("signin-"))
        }
    }

    private companion object {
        const val ACCESS = "access-token-PLAINTEXT-check"
        const val REFRESH = "refresh-token-PLAINTEXT-check"
    }
}
