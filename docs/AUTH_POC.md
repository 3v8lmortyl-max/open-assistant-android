# ChatGPT Plan Authentication POC (Android)

## Objective

Prove that this open-source, locally running Android app can authenticate through OpenAI's supported Sign in with ChatGPT open-source flow, obtain explicit ChatGPT-plan-use consent, discover models, and complete one Responses API request using the user's own plan.

## Eligibility

OpenAI Help Center currently lists ChatGPT Go, Plus, Pro, and Business as plans that can use plan usage in participating apps, subject to plan controls and app eligibility. OpenAI's open-source integration is intended for open-source tools and personal projects that run locally. This repository must remain open source and the app must execute requests on the user's device (or on a remote runtime controlled only by that same user).

Sources:
- https://help.openai.com/en/articles/20001542-using-your-chatgpt-plan-in-other-apps-and-sites
- https://developers.openai.com/siwc/token-sharing-open-source
- https://developers.openai.com/siwc/token-sharing-open-source/sign-in
- https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference
- https://openai.com/policies/sign-in-with-chatgpt-terms/

## Non-negotiable constraints

- Never collect ChatGPT passwords, browser cookies, or ChatGPT session data.
- Use only the documented Sign in with ChatGPT OAuth flow.
- Use Authorization Code + PKCE (S256), fresh state and nonce for each attempt.
- Start an HTTP loopback callback listener bound only to 127.0.0.1. Use the exact same callback URI in authorization and token exchange.
- First registration uses `client_id=dynamic_agent_client`, the app's stable `agent_name_hint`, and a persistent per-installation `ext_agent_host_id`. Save the issued `oaiapp_...` client ID returned by the callback; never save `dynamic_agent_client` as the issued ID.
- Request identity scopes plus `offline_access resource.invoke chatgpt.tokens.use.direct`; use resource `https://api.openai.com/v1`.
- Verify ID-token signature against OpenAI JWKS, exact issuer, audience, expiry, and nonce. Enable inference only if the token response's granted scopes include `chatgpt.tokens.use.direct` and `resource.invoke`.
- Store tokens only locally under user control, encrypted with Android Keystore. Never log, export, sync, or commit credentials.
- Use only `GET /v1/models` and `POST /v1/responses` for this flow. Responses requests must set `store:false` and `stream:true`; consume the stream through `response.completed`.
- Do not silently fall back to API billing. A failed plan-usage request must be shown as a plan-usage failure.
- Show a clear "Using ChatGPT plan" state and a Manage usage link to https://chatgpt.com/#settings/Usage.
- User actions trigger requests. Background automation requires express consent. Never use one user's subscription for another user's requests.
- Do not charge users or gate ChatGPT-plan usage behind a paid tier.

## POC acceptance criteria

1. User starts sign-in in the Android app and completes authorization in the system browser.
2. App validates callback state and receives the newly issued client ID.
3. App exchanges the code using PKCE and the exact loopback redirect URI.
4. App verifies the ID token and confirms both required plan-use scopes.
5. App displays the connected account and that plan usage is enabled.
6. App discovers at least one list-visible model from the user's account.
7. App sends: `Reply with exactly: Token sharing works.`
8. App receives a non-empty completed response and displays it.
9. No API key, API billing setup, password, or cookie is involved.

## Android implementation note

OpenAI's published DevKit currently provides a local Node.js SDK and React UI, with a macOS sample. It is not a native Android SDK. This project therefore implements the documented open-source protocol natively in Kotlin; it must not copy undocumented ChatGPT web endpoints or reverse-engineer private clients.

## Token refresh and revocation (M2.0, additive)

The OAuth sign-in flow is unchanged: client configuration, PKCE, the authorization URL, the loopback
callback, consent, ID-token validation and the plan-scope check are byte-for-byte the same code.
The one change on the sign-in path is in the vault: `TokenVault.save()` now writes under a lock shared
by all vault instances and starts a new **credential generation** (review fix, see Rotation).

`auth/TokenRefresher.kt` renews and ends what sign-in stored:

- **Refresh** — `grant_type=refresh_token`, `client_id`, `refresh_token`, `resource` posted to the
  discovered `token_endpoint` when the access token has ≤ 5 minutes left, or once after a 401.
  One process-wide lock makes it single-flight across all client instances; callers that saw
  the same rejected token reuse the first caller's result.
- **Rotation** — a returned `refresh_token` replaces the stored one; if none is returned the old one
  is kept. The write is a compare-and-set in the Keystore vault on **both** the sign-in generation
  and the refresh token, under the vault lock that `save()` (sign-in) also takes. A refresh that was
  in flight while the user signed in again — even if the new sign-in carries the same refresh-token
  value — or signed out can therefore never overwrite the newer state; the caller gets the newer
  sign-in's token instead. A terminal refresh error or sign-out clears only the sign-in it was
  about, never a newer one.
- **Threads** — every blocking vault read/write (SharedPreferences + Keystore AES-GCM) and every
  network call runs on an I/O dispatcher, never on the caller's thread; the voice engine collects
  streams on the main thread. Once sent, the refresh is not cancellable, so a rotated token is
  always stored.
- **Failures** — `invalid_grant`, `refresh_token_reused`, `refresh_token_expired`, `invalid_client`
  and similar clear the tokens and raise `AuthRequiredException` ("Reconnect" in the UI); network
  errors and 5xx keep the sign-in and are reported as network errors; a refresh that no longer
  grants the plan scopes ends the sign-in.
- **Sign-out** — Account → Sign out revokes the refresh token at the discovered
  `revocation_endpoint` (`token`, `token_type_hint=refresh_token`, `client_id`; one retry on
  network/5xx) and clears local tokens whatever the answer. The host id is kept.
- **No leakage** — error messages carry the HTTP status and OAuth error code only; `StoredTokens`
  redacts itself in `toString`.

Evidence: 27 JVM tests with a scripted HTTP layer (including the sign-in race, 50 interleaved
rounds, and a caller-thread check — both regressions were shown to fail these tests when
reintroduced); 6 instrumentation tests on the real Keystore vault, including an end-to-end stale
refresh against a concurrent sign-in and 60 concurrent sign-ins/refreshes.
**Not verified against the real plan endpoint.** The refresh grant and revocation follow
OpenPhoneUse's source (same Sign in with ChatGPT flow); whether our account's tokens refresh and
revoke this way must be checked on a device with the user's explicit OK
(DEVICE_VALIDATION.md, A2-D1…D3).

## Current status

Checked = implemented in code with the stated evidence. "Device" = run on a real phone with a real
ChatGPT account.

- [x] Repository branch created: `m1-auth-poc`
- [x] Native Android OAuth + loopback callback — `ChatGptPlanClient.signIn`. Device: reported by the
  user during M1 (sign-in, model discovery and inference worked; the served model was shown as
  "GPT-6-Luna"). Not re-run by the implementer; no recorded evidence in this repository.
- [x] ID-token and scope validation — `verifyIdToken` (signature, issuer, audience, expiry, nonce,
  subject) and the `chatgpt.tokens.use.direct` + `resource.invoke` check. No dedicated automated test.
- [x] Keystore-backed token vault — `TokenVault` (AES-GCM, Android Keystore). Instrumentation tests
  on the API 30 emulator: no plaintext at rest, compare-and-set rotation, sign-in generation,
  sign-out keeps the host id.
- [x] Model discovery and one streamed inference — `listModels`, `verifyInference`,
  `streamResponse`. Device: user-reported (see above); no automated test against the real API.
- [x] Token refresh and revocation (M2.0) — `auth/TokenRefresher.kt`; JVM + Keystore tests above.
- [ ] Refresh and revocation verified against the real plan endpoints and a > 1 h session
  (DEVICE_VALIDATION.md V-10 … V-12; needs your explicit OK).
- [ ] Validate on a real ChatGPT **Go** account — the account plan used in the M1 device test was
  not recorded.
