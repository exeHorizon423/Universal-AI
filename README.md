# Universal AI

A lightweight Android chatbot that talks to three real AI providers through their official APIs: **Google Gemini**, **OpenAI ChatGPT** and **Anthropic Claude**. No embedded websites, no demo or fake responses.

## Download

Latest APK: see the **Releases** page of this repository (`UniversalAI.apk`).
One universal APK with native libraries for **arm64-v8a** and **armeabi-v7a**. Minimum Android 7.0 (API 24).

## Models

The app does **not** ship a fixed model list. After you add and verify an API key, it asks the provider's official API which models your account can use, so names and counts always match what the provider offers you. Nothing is invented. Models stay locked until the key is verified.

| Provider | How models are fetched | Which are shown | Label |
|---|---|---|---|
| Gemini | `GET /v1beta/models` | every model that supports `generateContent` (image, TTS, audio, embedding and live models are hidden) | FREE, PRO, PAID or PREVIEW, guessed from the model ID (`preview`/`exp` = PREVIEW, `pro` = PRO, `flash`/`lite`/`gemma` = FREE, anything else = PAID) |
| ChatGPT (OpenAI) | `GET /v1/models` | chat models: `gpt-*`, `chatgpt-*`, `o1/o3/o4…` (audio, realtime, image, embedding, search, codex and similar are hidden) | PAID + official model ID |
| Claude (Anthropic) | `GET /v1/models` | every model the API returns, so Opus, Sonnet, Haiku and Fable appear when your account has them | PAID + official model ID |

**How many models?** It depends on your account and changes over time, so there is no fixed number. The Models screen and each dashboard card show the exact count the provider returned for your key.

Prices are not exposed by the provider APIs. Official pricing links are in the app (Dashboard and Settings → Model Directory & Pricing):

- Gemini: https://ai.google.dev/gemini-api/docs/models · https://ai.google.dev/gemini-api/docs/pricing
- OpenAI: https://developers.openai.com/api/docs · https://developers.openai.com/api/docs/pricing
- Claude: https://platform.claude.com/docs/en/models/overview · https://platform.claude.com/docs/en/about-claude/pricing

## Features

- Streaming chat; copy, edit, regenerate and delete messages
- Local chat history: search, rename, resume, delete
- API key management per provider: Get, Paste, Verify, Remove. Keys are encrypted with the Android Keystore
- Speech-to-text and text-to-speech (Bengali and English), voice mode, play/pause/stop and speed control. Uses Android's built-in engines, so Bengali and offline use depend on the voice data installed on the phone
- Light/dark theme, rate-limit and connection error handling
- No Google sign-in, opens straight to the dashboard

## Testing status

- Unit tests (mock server) cover model listing, streaming and error handling for all three providers
- Not yet tested with live provider keys or on physical ARM devices

## Build

GitHub Actions (`.github/workflows/build.yml`) runs unit tests, builds the release APK and publishes it to a GitHub Release. Locally: `./gradlew :app:assembleRelease` (JDK 17+).

## License

MIT, see [LICENSE](LICENSE).

Gemini, ChatGPT/OpenAI and Claude/Anthropic names and logos are trademarks of their owners and are used only to identify the providers. They are not covered by the MIT license.
