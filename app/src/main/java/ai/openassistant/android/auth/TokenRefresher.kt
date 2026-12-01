package ai.openassistant.android.auth

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException

/**
 * The renewable part of a ChatGPT-plan sign-in, as stored in the vault. [expiresAtMs] is wall-clock
 * epoch milliseconds. [generation] identifies the sign-in: every completed sign-in and every clear
 * gets a new one, a refresh keeps it. [toString] never prints a token.
 */
data class StoredTokens(
    val accessToken: String,
    val refreshToken: String,
    val idToken: String?,
    val clientId: String,
    val expiresAtMs: Long,
    val scopes: Set<String>,
    val generation: Long = 0,
) {
    override fun toString(): String =
        "StoredTokens(generation=$generation, clientId=$clientId, expiresAtMs=$expiresAtMs, scopes=$scopes, refreshToken=${if (refreshToken.isEmpty()) "none" else "present"})"
}

/**
 * Where the tokens live (the Keystore-encrypted [ai.openassistant.android.TokenVault] on Android).
 * Implementations make every method atomic with respect to each other *and to sign-in*, under one
 * process-wide lock. Methods may block (disk, Keystore): [TokenRefresher] calls them on its I/O
 * dispatcher, never on the caller's thread.
 */
interface CredentialStore {
    fun loadTokens(): StoredTokens?

    /**
     * Stores [next] only if the stored credentials are still exactly the sign-in [expected] was read
     * from — same [StoredTokens.generation] *and* same refresh token (compare-and-set). A refresh that
     * was in flight while the user signed in again, or signed out, can therefore never overwrite the
     * newer credentials, even if the new sign-in happened to carry the same refresh-token value.
     */
    fun replaceTokens(expected: StoredTokens, next: StoredTokens): Boolean

    /** Removes the tokens only if they are still [expected]'s sign-in (same generation and refresh token). */
    fun clearTokensIf(expected: StoredTokens): Boolean
}

/** The OpenID endpoints refresh and revocation use (from OpenAI's discovery document). */
data class OidcEndpoints(val tokenEndpoint: String, val revocationEndpoint: String?)

/** The sign-in cannot be recovered without the user signing in again. Never carries a token. */
class AuthRequiredException(message: String = SIGN_IN_AGAIN) : IllegalStateException(message) {
    companion object {
        const val NOT_CONNECTED = "Connect ChatGPT first."
        const val SIGN_IN_AGAIN = "Your ChatGPT sign-in expired or was revoked. Sign in again."
    }
}

/** Refresh could not reach the server (network, 5xx). The sign-in is kept; the request may be retried. */
class AuthTransientException(message: String, cause: Throwable? = null) : IOException(message, cause)

enum class RevokeOutcome {
    /** The server confirmed the revocation (HTTP 200). */
    Revoked,

    /** The sign-in had no refresh token, or discovery lists no revocation endpoint. */
    NotSupported,

    /** The server refused or could not be reached; local credentials were cleared anyway. */
    Failed,
}

/**
 * Token refresh and revocation for the existing ChatGPT-plan sign-in. Additive: sign-in, PKCE,
 * the authorization URL, the loopback callback and ID-token validation are untouched; this class
 * only renews and ends what sign-in stored.
 *
 * - [accessToken] refreshes when the token expires within [marginMs].
 * - [afterUnauthorized] refreshes after a 401 — once for any number of concurrent callers that saw
 *   the same rejected token (single-flight under a process-wide lock shared by every client instance).
 * - The refresh token rotates: the answer's `refresh_token` replaces the stored one; when the answer
 *   omits it, the old one is kept. The refresh call is not cancellable once sent, so a rotated token
 *   is always persisted (re-using a spent refresh token ends the sign-in server-side).
 * - Sign-in races: the store's compare-and-set checks the sign-in generation and the refresh token,
 *   so a stale in-flight refresh can never overwrite a newer sign-in (or undo a sign-out).
 * - Every blocking store and network call runs on [io], so callers may be on the main thread.
 * - Terminal refresh errors (`invalid_grant` …) clear the tokens and raise [AuthRequiredException];
 *   network and server errors keep them and raise [AuthTransientException].
 * - Error messages contain the HTTP status and the OAuth error code only — never a token or body.
 */
class TokenRefresher(
    private val store: CredentialStore,
    private val http: OkHttpClient,
    private val endpoints: suspend () -> OidcEndpoints,
    private val now: () -> Long = System::currentTimeMillis,
    private val marginMs: Long = REFRESH_MARGIN_MS,
    private val lock: Mutex = PROCESS_LOCK,
    /** Where blocking store and network calls run; never the caller's (possibly main) thread. */
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Number of refresh requests sent by this instance (tests, diagnostics). */
    @Volatile var refreshCount: Int = 0
        private set

    private suspend fun load(): StoredTokens? = withContext(io) { store.loadTokens() }

    suspend fun accessToken(): String {
        val current = load() ?: throw AuthRequiredException(AuthRequiredException.NOT_CONNECTED)
        if (!expiresSoon(current)) return current.accessToken
        return refreshed(current.accessToken, force = false)
    }

    /** A token to retry with after [rejected] got a 401; refreshes at most once per rejected token. */
    suspend fun afterUnauthorized(rejected: String): String = refreshed(rejected, force = true)

    /**
     * Sends a request built with a valid access token. On 401 it refreshes once (single-flight across
     * all callers) and sends it again; a second 401 is returned to the caller. Throws
     * [AuthRequiredException] when the sign-in cannot be renewed. The calls run on the I/O dispatcher.
     */
    suspend fun execute(client: OkHttpClient, build: (String) -> Request): Response {
        val token = accessToken()
        val response = withContext(io) { client.newCall(build(token)).execute() }
        if (response.code != 401) return response
        response.close()
        val retry = afterUnauthorized(token)
        return withContext(io) { client.newCall(build(retry)).execute() }
    }

    /**
     * Ends the sign-in: revokes the refresh token at the discovered revocation endpoint, then clears
     * that sign-in's local credentials whatever the outcome. Runs to the end even if the caller is
     * cancelled, and waits for a refresh in flight so the token revoked is the latest one. A newer
     * sign-in completed meanwhile is not removed.
     */
    suspend fun revokeAndClear(): RevokeOutcome = withContext(NonCancellable) {
        lock.withLock {
            val current = load() ?: return@withLock RevokeOutcome.NotSupported
            try {
                if (current.refreshToken.isEmpty()) RevokeOutcome.NotSupported else revoke(current)
            } finally {
                withContext(io) { store.clearTokensIf(current) }
            }
        }
    }

    private fun expiresSoon(t: StoredTokens) = t.expiresAtMs - now() <= marginMs

    private suspend fun refreshed(stale: String, force: Boolean): String = lock.withLock {
        val current = load() ?: throw AuthRequiredException(AuthRequiredException.NOT_CONNECTED)
        // Someone else refreshed while we waited for the lock: use theirs, no second refresh.
        if (current.accessToken != stale && !expiresSoon(current)) return@withLock current.accessToken
        if (!force && !expiresSoon(current)) return@withLock current.accessToken
        if (current.refreshToken.isEmpty()) throw AuthRequiredException()
        try {
            withContext(NonCancellable) { rotate(current) }.accessToken
        } finally {
            currentCoroutineContext().ensureActive()
        }
    }

    private suspend fun rotate(current: StoredTokens): StoredTokens {
        val endpoint = try {
            endpoints().tokenEndpoint
        } catch (e: IOException) {
            throw AuthTransientException("Could not reach the ChatGPT sign-in server.", e)
        }
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", current.clientId)
            .add("refresh_token", current.refreshToken)
            .add("resource", RESOURCE)
            .build()
        val request = Request.Builder().url(endpoint).header("Accept", "application/json").post(form).build()
        refreshCount++
        val (status, body) = try {
            withContext(io) {
                http.newCall(request).execute().use { it.code to it.body?.string().orEmpty() }
            }
        } catch (e: IOException) {
            throw AuthTransientException("Could not reach the ChatGPT sign-in server.", e)
        }
        val json = runCatching { JSONObject(body) }.getOrNull()
        if (status !in 200..299) {
            val code = json?.optString("error")?.takeIf { SAFE_CODE.matches(it) }
            if (status >= 500 || status == 429) throw AuthTransientException("ChatGPT sign-in server error (HTTP $status).")
            if (code in TERMINAL_ERRORS || status == 401) {
                // Only clear the sign-in we tried to refresh. If the user signed in again meanwhile,
                // that newer sign-in stays and is what the caller should use.
                if (!withContext(io) { store.clearTokensIf(current) }) load()?.let { return it }
            }
            throw AuthRequiredException("${AuthRequiredException.SIGN_IN_AGAIN} (HTTP $status${code?.let { ", $it" }.orEmpty()})")
        }
        val obj = json ?: throw AuthTransientException("The refresh response was not JSON.")
        val access = obj.optString("access_token").takeIf { it.isNotBlank() }
            ?: throw AuthTransientException("The refresh response had no access token.")
        val next = current.copy(
            accessToken = access,
            refreshToken = obj.optString("refresh_token").takeIf { it.isNotBlank() } ?: current.refreshToken,
            idToken = obj.optString("id_token").takeIf { it.isNotBlank() } ?: current.idToken,
            expiresAtMs = now() + obj.optLong("expires_in", DEFAULT_LIFETIME_S) * 1000,
            scopes = obj.optString("scope").split(' ').filter { it.isNotBlank() }.toSet().ifEmpty { current.scopes },
        )
        if (!next.scopes.containsAll(PLAN_SCOPES)) {
            if (!withContext(io) { store.clearTokensIf(current) }) load()?.let { return it }
            throw AuthRequiredException("Permission to use your ChatGPT plan is no longer granted. Sign in again.")
        }
        if (!withContext(io) { store.replaceTokens(current, next) }) {
            // Signed out or signed in again while the request was out: never resurrect the old sign-in.
            // A newer sign-in's tokens are valid for the caller; none at all means sign in again.
            return load() ?: throw AuthRequiredException()
        }
        return next
    }

    private suspend fun revoke(current: StoredTokens): RevokeOutcome {
        val endpoint = try {
            endpoints().revocationEndpoint
        } catch (e: IOException) {
            return RevokeOutcome.Failed
        } ?: return RevokeOutcome.NotSupported
        val form = FormBody.Builder()
            .add("token", current.refreshToken)
            .add("token_type_hint", "refresh_token")
            .add("client_id", current.clientId)
            .build()
        repeat(REVOKE_ATTEMPTS) {
            val status = try {
                withContext(io) {
                    http.newCall(Request.Builder().url(endpoint).post(form).build()).execute().use { it.code }
                }
            } catch (e: IOException) {
                null
            }
            if (status == 200) return RevokeOutcome.Revoked
            if (status != null && status < 500) return RevokeOutcome.Failed
        }
        return RevokeOutcome.Failed
    }

    companion object {
        const val RESOURCE = "https://api.openai.com/v1"
        const val DISCOVERY_URL = "https://auth.openai.com/.well-known/openid-configuration"
        const val REFRESH_MARGIN_MS = 5 * 60_000L
        private const val DEFAULT_LIFETIME_S = 3600L
        private const val REVOKE_ATTEMPTS = 2
        val PLAN_SCOPES = setOf("chatgpt.tokens.use.direct", "resource.invoke")

        /** Refresh answers that mean the sign-in is gone. */
        val TERMINAL_ERRORS = setOf(
            "invalid_grant", "invalid_refresh_token", "token_expired", "refresh_token_expired",
            "refresh_token_invalidated", "refresh_token_reused", "invalid_client",
        )
        private val SAFE_CODE = Regex("^[a-z_]{1,64}$")

        /** Every token change goes through this lock, across all client instances in the process. */
        val PROCESS_LOCK = Mutex()

        @Volatile private var cachedEndpoints: OidcEndpoints? = null

        /** OpenAI's discovery document, fetched once per process. */
        fun discovery(http: OkHttpClient): suspend () -> OidcEndpoints = {
            cachedEndpoints ?: withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url(DISCOVERY_URL).header("Accept", "application/json").get().build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("Discovery failed (HTTP ${r.code}).")
                    val json = runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrNull()
                    val token = json?.optString("token_endpoint")?.takeIf { it.isNotBlank() }
                        ?: throw IOException("Discovery has no token endpoint.")
                    OidcEndpoints(token, json?.optString("revocation_endpoint")?.takeIf { it.isNotBlank() })
                }
            }.also { cachedEndpoints = it }
        }
    }
}
