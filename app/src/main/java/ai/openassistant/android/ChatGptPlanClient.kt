package ai.openassistant.android

import ai.openassistant.android.auth.RevokeOutcome
import ai.openassistant.android.auth.TokenRefresher
import android.content.Context
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.ECDSAVerifier
import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jose.jwk.ECKey
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jwt.SignedJWT
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject as AndroidJson
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.TimeUnit

data class ConnectedAccount(val email: String, val subject: String, val clientId: String)
data class AvailableModel(val slug: String, val displayName: String)

class ChatGptPlanClient(context: Context) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient.Builder()
        .callTimeout(90, TimeUnit.SECONDS)
        .build()
    private val vault = TokenVault(appContext)
    private val refresher = TokenRefresher(vault, http, TokenRefresher.discovery(http))

    // Streaming replies can legitimately outlast a whole-call timeout; bound idle reads instead.
    private val streamingHttp by lazy {
        http.newBuilder()
            .callTimeout(0, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private data class Discovery(
        val issuer: String,
        val authorizationEndpoint: String,
        val tokenEndpoint: String,
        val jwksUri: String
    )

    suspend fun signIn(openBrowser: (String) -> Unit): ConnectedAccount {
        val hostId = vault.getOrCreateHostId()
        val discovery = withContext(Dispatchers.IO) { loadDiscovery() }
        val state = randomUrlSafe(32)
        val nonce = randomUrlSafe(32)
        val verifier = randomUrlSafe(64)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )

        val server = withContext(Dispatchers.IO) {
            ServerSocket(1455, 1, InetAddress.getByName("127.0.0.1")).apply {
                soTimeout = 180_000
            }
        }
        val redirectUri = "http://127.0.0.1:${server.localPort}/auth/callback"
        val authUrl = Uri.parse(discovery.authorizationEndpoint).buildUpon()
            .appendQueryParameter("client_id", "dynamic_agent_client")
            .appendQueryParameter("agent_name_hint", "Open Assistant")
            .appendQueryParameter("ext_agent_host_id", hostId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("scope", "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct")
            .appendQueryParameter("resource", "https://api.openai.com/v1")
            .appendQueryParameter("state", state)
            .appendQueryParameter("nonce", nonce)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .build().toString()

        try {
            openBrowser(authUrl)
            val callback = withContext(Dispatchers.IO) { readCallback(server) }
            if (callback.getQueryParameter("state") != state) {
                error("OAuth state mismatch. The callback was rejected.")
            }
            callback.getQueryParameter("error")?.let { oauthError ->
                error("ChatGPT authorization was not completed: $oauthError")
            }
            val code = callback.getQueryParameter("code")
                ?: error("The authorization callback did not contain a code.")
            val issuedClientId = callback.getQueryParameter("client_id")
                ?: error("OpenAI did not return the issued client ID. Registration is incomplete.")
            if (!issuedClientId.startsWith("oaiapp_")) {
                error("The callback returned an unexpected client ID format.")
            }

            val token = withContext(Dispatchers.IO) {
                exchangeCode(discovery.tokenEndpoint, issuedClientId, code, verifier, redirectUri)
            }
            val grantedScopes = token.optString("scope").split(" ").filter { it.isNotBlank() }.toSet()
            if ("chatgpt.tokens.use.direct" !in grantedScopes || "resource.invoke" !in grantedScopes) {
                error("ChatGPT sign-in succeeded, but permission to use your ChatGPT plan was not granted.")
            }

            val idToken = token.optString("id_token").takeIf { it.isNotBlank() }
                ?: error("OpenAI did not return an ID token.")
            val claims = withContext(Dispatchers.IO) {
                verifyIdToken(idToken, discovery, issuedClientId, nonce)
            }
            val account = ConnectedAccount(
                email = claims.optString("email", "ChatGPT account"),
                subject = claims.getString("sub"),
                clientId = issuedClientId
            )
            vault.save(token, account, grantedScopes)
            return account
        } finally {
            withContext(Dispatchers.IO) {
                runCatching { server.close() }
            }
        }
    }

    suspend fun connectedAccount(): ConnectedAccount? = withContext(Dispatchers.IO) {
        vault.loadAccount()
    }

    suspend fun listModels(): List<AvailableModel> = withContext(Dispatchers.IO) {
        executeAuthorized { token ->
            Request.Builder()
                .url("https://api.openai.com/v1/models")
                .header("Authorization", "Bearer $token")
                .get().build()
        }.use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw apiError(response.code, body)
            val models = AndroidJson(body).optJSONArray("models") ?: JSONArray()
            buildList {
                for (i in 0 until models.length()) {
                    val item = models.optJSONObject(i) ?: continue
                    if (item.optString("visibility") == "list") {
                        val slug = item.optString("slug")
                        if (slug.isNotBlank()) add(AvailableModel(slug, item.optString("display_name", slug)))
                    }
                }
            }
        }
    }

    suspend fun verifyInference(): String = withContext(Dispatchers.IO) {
        val model = listModels().firstOrNull() ?: error("No list-visible models are available for this account.")
        val payload = AndroidJson()
            .put("model", model.slug)
            .put("input", JSONArray().put(AndroidJson().put("role", "user").put("content", "Reply with exactly: Token sharing works.")))
            .put("store", false)
            .put("stream", true)
            .toString()
            .toRequestBody("application/json".toMediaType())
        executeAuthorized { token ->
            Request.Builder()
                .url("https://api.openai.com/v1/responses")
                .header("Authorization", "Bearer $token")
                .header("Accept", "text/event-stream")
                .post(payload)
                .build()
        }.use { response ->
            if (!response.isSuccessful) throw apiError(response.code, response.body?.string().orEmpty())
            val source = response.body?.source() ?: error("The Responses API returned an empty stream.")
            val output = StringBuilder()
            var completed = false
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: continue
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") continue
                val event = runCatching { AndroidJson(data) }.getOrNull() ?: continue
                when (event.optString("type")) {
                    "response.output_text.delta" -> output.append(event.optString("delta"))
                    "response.completed" -> completed = true
                    "error" -> error(event.optJSONObject("error")?.optString("message") ?: "Responses API error.")
                }
                if (completed) break
            }
            if (!completed) error("The Responses API stream ended before response.completed.")
            output.toString().ifBlank { error("The completed response contained no text.") }
        }
    }

    /**
     * Experiment: does this ChatGPT-plan login allow the Responses API's hosted web search tool?
     * Sends one plan-billed request that offers the tool and asks a question that needs fresh
     * information, then reports whether a search actually ran, which sources were cited, and the
     * answer. Tries the current tool name first and the older preview name if that is rejected.
     */
    suspend fun verifyWebSearch(): String = withContext(Dispatchers.IO) {
        val model = listModels().firstOrNull() ?: error("No list-visible models are available for this account.")
        val attempts = mutableListOf<String>()
        for (toolType in listOf("web_search", "web_search_preview")) {
            try {
                return@withContext webSearchProbe(model.slug, toolType)
            } catch (e: ChatGptHttpException) {
                attempts += "$toolType: ${e.message}"
                if (e.status != 400) break
            }
        }
        "Web search: NOT AVAILABLE on model ${model.slug}\n" + attempts.joinToString("\n")
    }

    private suspend fun webSearchProbe(model: String, toolType: String): String {
        val payload = AndroidJson()
            .put("model", model)
            .put("input", JSONArray().put(AndroidJson().put("role", "user").put(
                "content",
                "Use web search. What is today's date, and what is one top news headline today? " +
                    "Give the source URL. Answer in under 60 words.",
            )))
            .put("tools", JSONArray().put(AndroidJson().put("type", toolType)))
            .put("store", false)
            .put("stream", true)
            .toString()
            .toRequestBody("application/json".toMediaType())
        return executeAuthorized { token ->
            Request.Builder()
                .url("https://api.openai.com/v1/responses")
                .header("Authorization", "Bearer $token")
                .header("Accept", "text/event-stream")
                .post(payload)
                .build()
        }.use { response ->
            if (!response.isSuccessful) throw apiError(response.code, response.body?.string().orEmpty())
            val source = response.body?.source() ?: error("The Responses API returned an empty stream.")
            val text = StringBuilder()
            var searches = 0
            val sources = linkedSetOf<String>()
            var completed = false
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: continue
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") continue
                val event = runCatching { AndroidJson(data) }.getOrNull() ?: continue
                when (event.optString("type")) {
                    "response.output_text.delta" -> text.append(event.optString("delta"))
                    "response.output_item.done" ->
                        if (event.optJSONObject("item")?.optString("type")?.startsWith("web_search") == true) searches++
                    "response.output_text.annotation.added" ->
                        event.optJSONObject("annotation")?.optString("url")?.takeIf { it.isNotBlank() }?.let(sources::add)
                    "response.completed" -> completed = true
                    "response.failed", "error" -> error(
                        event.optJSONObject("error")?.optString("message")
                            ?: event.optJSONObject("response")?.optJSONObject("error")?.optString("message")
                            ?: "Responses API error."
                    )
                }
                if (completed) break
            }
            if (!completed) error("The Responses API stream ended before response.completed.")
            val verdict = if (searches > 0) "AVAILABLE" else "NOT USED (the request was accepted but no search ran)"
            buildString {
                append("Web search: ").append(verdict).append('\n')
                append("Model: ").append(model).append(", tool: ").append(toolType)
                append(", searches: ").append(searches).append(", cited sources: ").append(sources.size).append('\n')
                sources.take(3).forEach { append("Source: ").append(it).append('\n') }
                append('\n').append(text.toString().trim().ifBlank { "(no text)" })
            }
        }
    }

    /**
     * Streams a multi-turn Responses API reply as text deltas, using the same ChatGPT plan
     * credentials and request shape as [verifyInference] (`store:false`, `stream:true`).
     *
     * The flow is cold and cancellable: cancelling the collector cancels the HTTP call, which
     * unblocks the reader immediately. It completes on `response.completed` and fails with
     * [ChatGptHttpException] or [ChatGptStreamException] otherwise.
     */
    fun streamResponse(
        model: String,
        input: List<ResponseInputMessage>,
        instructions: String? = null,
        /** Called with the model the server reports as serving the request (response metadata). */
        onServedModel: ((String) -> Unit)? = null,
        reasoningEffort: String? = null,
    ): Flow<String> = callbackFlow {
        val payload = ResponsesStream.buildPayload(model, input, instructions, reasoningEffort)
        fun request(token: String) = Request.Builder()
            .url("https://api.openai.com/v1/responses")
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        // Never on the collector's thread (the voice engine collects on Main): vault reads decrypt with the Keystore.
        var token = withContext(Dispatchers.IO) { refresher.accessToken() }
        val call = AtomicReference(streamingHttp.newCall(request(token)))
        launch(Dispatchers.IO) {
            try {
                var first = call.get().execute()
                if (first.code == 401) {
                    // Nothing was streamed yet: refresh once (single-flight) and send again.
                    first.close()
                    token = refresher.afterUnauthorized(token)
                    val retry = streamingHttp.newCall(request(token))
                    call.set(retry)
                    ensureActive() // cancelled while refreshing: awaitClose cancelled the old call only
                    first = retry.execute()
                }
                first.use { response ->
                    if (!response.isSuccessful) throw apiError(response.code, response.body?.string().orEmpty())
                    val source = response.body?.source() ?: error("The Responses API returned an empty stream.")
                    var completed = false
                    while (!completed && !source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        when (val event = ResponsesStream.parseLine(line)) {
                            is ResponsesStreamEvent.TextDelta -> send(event.text)
                            is ResponsesStreamEvent.Started -> event.model?.let { onServedModel?.invoke(it) }
                            is ResponsesStreamEvent.Completed -> {
                                event.model?.let { onServedModel?.invoke(it) }
                                completed = true
                            }
                            is ResponsesStreamEvent.Failed -> throw ChatGptStreamException(event.message)
                            null -> Unit
                        }
                    }
                    if (!completed) error("The Responses API stream ended before response.completed.")
                }
                close()
            } catch (e: Throwable) {
                // After cancellation the channel is already closed and this is a no-op.
                close(e)
            }
        }
        awaitClose { call.get().cancel() }
    }.buffer(kotlinx.coroutines.channels.Channel.UNLIMITED)

    /**
     * Ends the sign-in: revokes the refresh token at the discovered revocation endpoint and clears the
     * local credentials whatever the server answers. The host id (account registration) is kept.
     */
    suspend fun signOut(): RevokeOutcome = refresher.revokeAndClear()

    /** See [TokenRefresher.execute]: fresh token, one single-flight refresh and resend on 401. */
    private suspend fun executeAuthorized(build: (String) -> Request): Response = refresher.execute(http, build)

    private fun loadDiscovery(): Discovery {
        val request = Request.Builder()
            .url("https://auth.openai.com/.well-known/openid-configuration")
            .get().build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw apiError(response.code, body)
            val json = AndroidJson(body)
            return Discovery(
                issuer = json.getString("issuer"),
                authorizationEndpoint = json.getString("authorization_endpoint"),
                tokenEndpoint = json.getString("token_endpoint"),
                jwksUri = json.getString("jwks_uri")
            )
        }
    }

    private fun readCallback(server: ServerSocket): Uri {
        server.use { listener ->
            listener.accept().use { socket ->
                socket.soTimeout = 15_000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine() ?: error("Empty OAuth callback.")
                while (true) {
                    val header = reader.readLine() ?: break
                    if (header.isEmpty()) break
                }
                val path = requestLine.split(" ").getOrNull(1) ?: error("Malformed OAuth callback.")
                val callback = Uri.parse("http://127.0.0.1${path}")
                val page = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\n\r\n<html><body><h3>Authorization received</h3><p>Return to Open Assistant.</p></body></html>"
                socket.getOutputStream().write(page.toByteArray(Charsets.UTF_8))
                socket.getOutputStream().flush()
                if (callback.path != "/auth/callback") error("Unexpected OAuth callback path.")
                return callback
            }
        }
    }

    private fun exchangeCode(
        endpoint: String,
        clientId: String,
        code: String,
        verifier: String,
        redirectUri: String
    ): AndroidJson {
        val body = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", clientId)
            .add("code", code)
            .add("code_verifier", verifier)
            .add("redirect_uri", redirectUri)
            .add("resource", "https://api.openai.com/v1")
            .build()
        val request = Request.Builder().url(endpoint).post(body).build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw apiError(response.code, raw)
            return AndroidJson(raw)
        }
    }

    private fun verifyIdToken(
        rawToken: String,
        discovery: Discovery,
        clientId: String,
        expectedNonce: String
    ): AndroidJson {
        val jwt = SignedJWT.parse(rawToken)
        val keySet = JWKSet.load(URL(discovery.jwksUri))
        val key = keySet.getKeyByKeyId(jwt.header.keyID) ?: error("ID-token signing key was not found.")
        val verified = when {
            key is RSAKey && jwt.header.algorithm == JWSAlgorithm.RS256 ->
                jwt.verify(RSASSAVerifier(key.toRSAPublicKey()))
            key is ECKey && jwt.header.algorithm == JWSAlgorithm.ES256 ->
                jwt.verify(ECDSAVerifier(key.toECPublicKey()))
            else -> false
        }
        if (!verified) error("ID-token signature verification failed.")
        val claims = jwt.jwtClaimsSet
        if (claims.issuer != discovery.issuer) error("ID-token issuer validation failed.")
        if (!claims.audience.contains(clientId)) error("ID-token audience validation failed.")
        if (claims.expirationTime == null || claims.expirationTime.before(java.util.Date())) {
            error("ID token has expired.")
        }
        if (claims.getStringClaim("nonce") != expectedNonce) error("ID-token nonce validation failed.")
        val subject = claims.subject ?: error("ID token has no subject.")
        val result = AndroidJson()
            .put("sub", subject)
            .put("email", claims.getStringClaim("email") ?: "ChatGPT account")
        return result
    }

    private fun randomUrlSafe(bytes: Int): String {
        val random = ByteArray(bytes)
        SecureRandom().nextBytes(random)
        return Base64.encodeToString(random, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun apiError(status: Int, body: String): Exception {
        val detail = runCatching {
            val json = AndroidJson(body)
            json.optJSONObject("error")?.optString("message")
                ?: json.optString("detail").takeIf { it.isNotBlank() }
                ?: body.take(400)
        }.getOrDefault(body.take(400))
        return ChatGptHttpException(status, detail)
    }
}
