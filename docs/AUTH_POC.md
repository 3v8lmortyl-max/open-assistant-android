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

## Current status

- [x] Repository branch created: `m1-auth-poc`
- [ ] Native Android OAuth + loopback callback
- [ ] ID-token and scope validation
- [ ] Keystore-backed token vault
- [ ] Model discovery and one streamed inference
- [ ] Validate on a real ChatGPT Go account
