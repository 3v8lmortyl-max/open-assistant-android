package ai.openassistant.android.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** A2: refresh and revocation against a scripted HTTP layer (no network). */
class TokenRefresherTest {

    /** Models TokenVault: one lock for everything, a generation per sign-in, compare-and-set on both. */
    private class MemoryStore(initial: StoredTokens?) : CredentialStore {
        private var generation = 1L
        var tokens: StoredTokens? = initial?.copy(generation = 1L)
            @Synchronized get
            private set
        var writes = 0
        /** Threads every store call ran on (main-thread regression). */
        val threads: MutableList<String> = Collections.synchronizedList(mutableListOf())

        private fun matches(e: StoredTokens) = e.generation == generation && tokens?.refreshToken == e.refreshToken

        @Synchronized override fun loadTokens(): StoredTokens? {
            threads += Thread.currentThread().name
            return tokens
        }
        @Synchronized override fun replaceTokens(expected: StoredTokens, next: StoredTokens): Boolean {
            threads += Thread.currentThread().name
            if (!matches(expected)) return false
            tokens = next.copy(generation = generation)
            writes++
            return true
        }
        @Synchronized override fun clearTokensIf(expected: StoredTokens): Boolean {
            threads += Thread.currentThread().name
            if (!matches(expected)) return false
            signOut()
            return true
        }
        /** What a completed sign-in does (TokenVault.save): new credentials, new generation. */
        @Synchronized fun signIn(t: StoredTokens) {
            generation++
            tokens = t.copy(generation = generation)
        }
        @Synchronized fun signOut() {
            generation++
            tokens = null
        }
    }

    private data class Seen(val url: String, val form: Map<String, String>, val authorization: String?)

    /** OkHttp client whose every request is answered by [handler]; requests are recorded. */
    private class FakeHttp(var handler: (Seen) -> Pair<Int, String>) {
        val seen: MutableList<Seen> = Collections.synchronizedList(mutableListOf())
        val client: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val req = chain.request()
            val s = Seen(req.url.toString(), formOf(req), req.header("Authorization"))
            seen += s
            val (code, body) = handler(s)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }).build()

        private fun formOf(req: Request): Map<String, String> {
            val body = req.body ?: return emptyMap()
            val buf = Buffer().also { body.writeTo(it) }
            return buf.readUtf8().split('&').filter { it.contains('=') }.associate {
                val (k, v) = it.split('=', limit = 2)
                java.net.URLDecoder.decode(k, "UTF-8") to java.net.URLDecoder.decode(v, "UTF-8")
            }
        }
    }

    private var clock = 1_000_000L
    private val endpoints = OidcEndpoints(TOKEN_URL, REVOKE_URL)

    private fun tokens(access: String = "at-1", refresh: String = "rt-1", expiresInMs: Long = 3_600_000) =
        StoredTokens(access, refresh, "id-1", "oaiapp_client", clock + expiresInMs, TokenRefresher.PLAN_SCOPES + "openid")

    private fun refresher(store: CredentialStore, http: FakeHttp, ep: OidcEndpoints = endpoints) =
        TokenRefresher(store, http.client, { ep }, now = { clock }, lock = Mutex())

    private fun ok(access: String, refresh: String? = null, expiresIn: Long = 3600) = 200 to JSONObject()
        .put("access_token", access).put("expires_in", expiresIn).put("token_type", "Bearer")
        .apply { refresh?.let { put("refresh_token", it) } }.toString()

    @Test fun `refresh sends the refresh_token grant form to the token endpoint`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 60_000))
        val http = FakeHttp { ok("at-2", "rt-2") }
        assertEquals("at-2", refresher(store, http).accessToken())
        val req = http.seen.single()
        assertEquals(TOKEN_URL, req.url)
        assertEquals(
            mapOf(
                "grant_type" to "refresh_token", "client_id" to "oaiapp_client",
                "refresh_token" to "rt-1", "resource" to "https://api.openai.com/v1",
            ),
            req.form,
        )
    }

    @Test fun `a fresh token is used without refreshing`() = runBlocking {
        val store = MemoryStore(tokens())
        val http = FakeHttp { fail("no request expected"); 500 to "" }
        assertEquals("at-1", refresher(store, http).accessToken())
        assertTrue(http.seen.isEmpty())
    }

    @Test fun `refreshes before expiry inside the margin, and stores the new expiry`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = TokenRefresher.REFRESH_MARGIN_MS - 1))
        val http = FakeHttp { ok("at-2", "rt-2", expiresIn = 3600) }
        assertEquals("at-2", refresher(store, http).accessToken())
        assertEquals(clock + 3_600_000, store.tokens!!.expiresAtMs)
    }

    @Test fun `rotated refresh token is persisted and used for the next refresh`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 0))
        val http = FakeHttp { s -> if (s.form["refresh_token"] == "rt-1") ok("at-2", "rt-2", 0) else ok("at-3", "rt-3") }
        val r = refresher(store, http)
        assertEquals("at-2", r.accessToken())
        assertEquals("rt-2", store.tokens!!.refreshToken)
        assertEquals("at-3", r.accessToken())
        assertEquals(listOf("rt-1", "rt-2"), http.seen.map { it.form["refresh_token"] })
        assertEquals("rt-3", store.tokens!!.refreshToken)
    }

    @Test fun `an answer without refresh_token keeps the current one`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 0))
        refresher(store, FakeHttp { ok("at-2", refresh = null) }).accessToken()
        assertEquals("rt-1", store.tokens!!.refreshToken)
        assertEquals("at-2", store.tokens!!.accessToken)
    }

    @Test fun `concurrent 401s trigger exactly one refresh (single-flight)`() = runBlocking {
        val store = MemoryStore(tokens())
        val refreshes = AtomicInteger()
        val http = FakeHttp {
            refreshes.incrementAndGet()
            Thread.sleep(150) // keep the first refresh in flight while the others queue up
            ok("at-2", "rt-2")
        }
        val r = refresher(store, http)
        val results = (1..20).map { async(Dispatchers.Default) { r.afterUnauthorized("at-1") } }.awaitAll()
        assertEquals(1, refreshes.get())
        assertTrue(results.all { it == "at-2" })
        assertEquals(1, store.writes)
    }

    @Test fun `execute retries a 401 once with the refreshed token and concurrent API calls share one refresh`() = runBlocking {
        val store = MemoryStore(tokens())
        val refreshes = AtomicInteger()
        val http = FakeHttp { s ->
            when {
                s.url == TOKEN_URL -> { refreshes.incrementAndGet(); Thread.sleep(100); ok("at-2", "rt-2") }
                s.authorization == "Bearer at-2" -> 200 to """{"ok":true}"""
                else -> 401 to """{"error":{"message":"expired"}}"""
            }
        }
        val r = refresher(store, http)
        val codes = (1..10).map {
            async(Dispatchers.IO) {
                r.execute(http.client) { t -> Request.Builder().url(API_URL).header("Authorization", "Bearer $t").build() }.use { it.code }
            }
        }.awaitAll()
        assertTrue(codes.all { it == 200 })
        assertEquals(1, refreshes.get())
    }

    @Test fun `a second 401 after refresh is returned, not looped`() = runBlocking {
        val store = MemoryStore(tokens())
        val http = FakeHttp { s -> if (s.url == TOKEN_URL) ok("at-2", "rt-2") else 401 to "{}" }
        val code = refresher(store, http).execute(http.client) { t -> Request.Builder().url(API_URL).header("Authorization", "Bearer $t").build() }.use { it.code }
        assertEquals(401, code)
        assertEquals(1, http.seen.count { it.url == TOKEN_URL })
        assertEquals(2, http.seen.count { it.url == API_URL })
    }

    @Test fun `invalid refresh token clears credentials and requires sign-in`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 0))
        val http = FakeHttp { 400 to """{"error":"invalid_grant","error_description":"refresh token rt-1 is invalid"}""" }
        val e = expectAuthRequired { refresher(store, http).accessToken() }
        assertNull(store.tokens)
        assertTrue(e.message!!.contains("invalid_grant"))
        assertFalse(e.message!!.contains("rt-1"))
    }

    @Test fun `revoked access (refresh_token_reused) requires sign-in`() = runBlocking {
        val store = MemoryStore(tokens())
        expectAuthRequired { refresher(store, FakeHttp { 400 to """{"error":"refresh_token_reused"}""" }).afterUnauthorized("at-1") }
        assertNull(store.tokens)
    }

    @Test fun `network failure keeps the sign-in and is reported as transient`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 0))
        val http = FakeHttp { throw IOException("connection reset") }
        try {
            refresher(store, http).accessToken()
            fail("expected AuthTransientException")
        } catch (e: AuthTransientException) {
            assertNotNull(store.tokens)
        }
    }

    @Test fun `server errors keep the sign-in and are transient`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 0))
        try {
            refresher(store, FakeHttp { 503 to "unavailable" }).accessToken()
            fail("expected AuthTransientException")
        } catch (e: AuthTransientException) {
            assertEquals("rt-1", store.tokens!!.refreshToken)
        }
    }

    @Test fun `expired sign-in without a refresh token requires sign-in`() = runBlocking {
        val store = MemoryStore(tokens(refresh = "", expiresInMs = 0))
        val http = FakeHttp { fail("must not call the server"); 500 to "" }
        expectAuthRequired { refresher(store, http).accessToken() }
        assertTrue(http.seen.isEmpty())
    }

    @Test fun `not connected is AuthRequired with the existing message`() = runBlocking {
        val e = expectAuthRequired { refresher(MemoryStore(null), FakeHttp { 500 to "" }).accessToken() }
        assertEquals(AuthRequiredException.NOT_CONNECTED, e.message)
    }

    @Test fun `refresh that drops plan scopes ends the sign-in`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 0))
        val http = FakeHttp { 200 to """{"access_token":"at-2","scope":"openid profile"}""" }
        expectAuthRequired { refresher(store, http).accessToken() }
        assertNull(store.tokens)
    }

    @Test fun `sign-out during a refresh is not undone by the refresh answer`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 0))
        val http = FakeHttp { s ->
            if (s.url == TOKEN_URL) {
                store.signOut() // another path removed the sign-in while the request was out
                ok("at-2", "rt-2")
            } else 200 to ""
        }
        expectAuthRequired { refresher(store, http).accessToken() }
        assertNull(store.tokens)
    }

    @Test fun `cancelling the caller still persists the rotated token`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 0))
        val sent = CountDownLatch(1)
        val release = CountDownLatch(1)
        val http = FakeHttp {
            sent.countDown()
            release.await(5, TimeUnit.SECONDS)
            ok("at-2", "rt-2")
        }
        val r = refresher(store, http)
        val job = launch(Dispatchers.Default) { r.accessToken() }
        withContext(Dispatchers.IO) { sent.await(5, TimeUnit.SECONDS) }
        val cancelling = launch(Dispatchers.Default) { job.cancelAndJoin() }
        release.countDown()
        cancelling.join()
        assertEquals("rt-2", store.tokens!!.refreshToken)
    }

    @Test fun `sign-out revokes the refresh token at the revocation endpoint and clears credentials`() = runBlocking {
        val store = MemoryStore(tokens())
        val http = FakeHttp { 200 to "" }
        assertEquals(RevokeOutcome.Revoked, refresher(store, http).revokeAndClear())
        val req = http.seen.single()
        assertEquals(REVOKE_URL, req.url)
        assertEquals(mapOf("token" to "rt-1", "token_type_hint" to "refresh_token", "client_id" to "oaiapp_client"), req.form)
        assertNull(store.tokens)
    }

    @Test fun `revocation refused still clears local credentials`() = runBlocking {
        val store = MemoryStore(tokens())
        assertEquals(RevokeOutcome.Failed, refresher(store, FakeHttp { 400 to """{"error":"invalid_request"}""" }).revokeAndClear())
        assertNull(store.tokens)
    }

    @Test fun `revocation network failure is retried, then credentials are cleared`() = runBlocking {
        val store = MemoryStore(tokens())
        val http = FakeHttp { throw IOException("offline") }
        assertEquals(RevokeOutcome.Failed, refresher(store, http).revokeAndClear())
        assertEquals(2, http.seen.size)
        assertNull(store.tokens)
    }

    @Test fun `no revocation endpoint is NotSupported and still clears`() = runBlocking {
        val store = MemoryStore(tokens())
        val http = FakeHttp { fail("no request expected"); 500 to "" }
        assertEquals(RevokeOutcome.NotSupported, refresher(store, http, OidcEndpoints(TOKEN_URL, null)).revokeAndClear())
        assertNull(store.tokens)
    }

    @Test fun `tokens never appear in exceptions or toString even when the server echoes them`() = runBlocking {
        val secretAccess = "at-SECRET-ACCESS"
        val secretRefresh = "rt-SECRET-REFRESH"
        val t = tokens(secretAccess, secretRefresh, expiresInMs = 0)
        assertFalse(t.toString().contains("SECRET"))
        val echoes = listOf(
            400 to """{"error":"invalid_grant","error_description":"$secretRefresh"}""",
            400 to """{"error":"$secretRefresh"}""",
            503 to secretRefresh,
            200 to """{"no_access_token":"$secretRefresh"}""",
        )
        for ((code, body) in echoes) {
            val store = MemoryStore(t)
            try {
                refresher(store, FakeHttp { code to body }).accessToken()
                fail("expected a failure for $code")
            } catch (e: Exception) {
                var c: Throwable? = e
                while (c != null) {
                    assertFalse("leak in ${c.message}", c.message.orEmpty().contains("SECRET"))
                    c = c.cause
                }
            }
        }
    }

    // --- Review fixes: sign-in vs refresh race, and no blocking work on the caller's thread ---

    @Test fun `a refresh in flight cannot overwrite a newer sign-in, even one with the same refresh token`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 0))
        val http = FakeHttp { s ->
            if (s.url == TOKEN_URL) {
                // The user completes a new sign-in while the old refresh is out. Its refresh token happens to
                // be the same string, so a refresh-token-only check would let the stale answer through.
                store.signIn(tokens("at-NEW", "rt-1"))
                ok("at-STALE", "rt-STALE")
            } else 200 to ""
        }
        assertEquals("the caller gets the newer sign-in's token", "at-NEW", refresher(store, http).accessToken())
        assertEquals("at-NEW", store.tokens!!.accessToken)
        assertEquals("rt-1", store.tokens!!.refreshToken)
        assertEquals(0, store.writes)
    }

    @Test fun `a terminal refresh error does not clear a newer sign-in`() = runBlocking {
        val store = MemoryStore(tokens(expiresInMs = 0))
        val http = FakeHttp {
            store.signIn(tokens("at-NEW", "rt-NEW"))
            400 to """{"error":"invalid_grant"}"""
        }
        assertEquals("at-NEW", refresher(store, http).accessToken())
        assertEquals("rt-NEW", store.tokens!!.refreshToken)
    }

    @Test fun `sign-out does not remove a sign-in completed during the revocation`() = runBlocking {
        val store = MemoryStore(tokens())
        val http = FakeHttp {
            store.signIn(tokens("at-NEW", "rt-NEW"))
            200 to ""
        }
        assertEquals(RevokeOutcome.Revoked, refresher(store, http).revokeAndClear())
        assertEquals("at-NEW", store.tokens!!.accessToken)
    }

    @Test fun `many concurrent sign-ins and stale refreshes never leave stale credentials`() = runBlocking {
        repeat(50) { round ->
            val store = MemoryStore(tokens(expiresInMs = 0))
            val inFlight = CountDownLatch(1)
            val signedIn = CountDownLatch(1)
            val http = FakeHttp {
                inFlight.countDown()
                signedIn.await(5, TimeUnit.SECONDS)
                ok("at-STALE-$round", "rt-STALE-$round")
            }
            val r = refresher(store, http)
            val refresh = async(Dispatchers.Default) { r.accessToken() }
            withContext(Dispatchers.IO) { inFlight.await(5, TimeUnit.SECONDS) }
            store.signIn(tokens("at-NEW-$round", "rt-1"))
            signedIn.countDown()
            assertEquals("at-NEW-$round", refresh.await())
            assertEquals("at-NEW-$round", store.tokens!!.accessToken)
        }
    }

    @Test fun `store and network calls never run on the caller's thread`() {
        val main = Executors.newSingleThreadExecutor { Thread(it, "fake-main") }.asCoroutineDispatcher()
        val io = Executors.newFixedThreadPool(2) { Thread(it, "vault-io") }.asCoroutineDispatcher()
        try {
            val httpThreads = Collections.synchronizedList(mutableListOf<String>())
            val store = MemoryStore(tokens(expiresInMs = 0))
            val http = FakeHttp { s ->
                httpThreads += Thread.currentThread().name
                when {
                    s.url == TOKEN_URL -> ok("at-2", "rt-2")
                    s.url == REVOKE_URL -> 200 to ""
                    s.authorization == "Bearer at-2" -> 200 to "{}"
                    else -> 401 to "{}"
                }
            }
            val r = TokenRefresher(store, http.client, { endpoints }, now = { clock }, lock = Mutex(), io = io)
            runBlocking(main) {
                assertEquals("at-2", r.accessToken()) // load + refresh + replace
                r.execute(http.client) { t -> Request.Builder().url(API_URL).header("Authorization", "Bearer $t").build() }.close()
                r.afterUnauthorized("at-2")
                assertEquals(RevokeOutcome.Revoked, r.revokeAndClear()) // load + revoke + clear
            }
            assertTrue(store.threads.isNotEmpty() && httpThreads.isNotEmpty())
            // Thread names may carry a " @coroutine#N" suffix in coroutine debug mode: match the prefix.
            assertTrue("store ran on ${store.threads}", store.threads.none { it.startsWith("fake-main") })
            assertTrue("network ran on $httpThreads", httpThreads.none { it.startsWith("fake-main") })
            assertTrue("store calls must run on the I/O dispatcher", store.threads.all { it.startsWith("vault-io") })
        } finally {
            main.close()
            io.close()
        }
    }

    private inline fun expectAuthRequired(block: () -> Unit): AuthRequiredException {
        try {
            block()
        } catch (e: AuthRequiredException) {
            return e
        }
        fail("expected AuthRequiredException")
        throw AssertionError()
    }

    private companion object {
        const val TOKEN_URL = "https://auth.example.test/oauth/token"
        const val REVOKE_URL = "https://auth.example.test/oauth/revoke"
        const val API_URL = "https://api.example.test/v1/models"
    }
}
