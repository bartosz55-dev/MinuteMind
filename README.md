# MinuteMind

MinuteMind is an AI assistant for Wear OS watches. Ask a question by voice or keyboard, attach a photo, and read or listen to the answer on your wrist.

The interface is designed for round screens. Choose Google Gemini, OpenRouter, OpenAI, Anthropic, or a custom server that supports OpenAI Chat Completions.

## Features

### Chat and photos
* Dictate questions or type them on the watch.
* Preview photos from the watch gallery before attaching them to a message.
* Reopen saved conversations, delete individual conversations, or clear the history.
* Listen to answers using the watch’s text-to-speech engine.

### Providers and models
* Configure a separate API key and model for each provider.
* Search and favorite models on your phone, then set the active model on the watch.
* Adjust thinking effort where the selected model supports it.
* Set OpenRouter routing by speed, latency, price, or endpoint.

### Personalization
* Choose Amber, Ice, Mint, or Lavender for the frosted-glass interface.
* Upload Markdown instructions and skills from your phone. The app includes the general instructions and favorite skills in subsequent requests.

## System requirements

| Component | Requirement |
| :--- | :--- |
| Watch | Wear OS device running Android 11 (API 30) or later |
| Network | Internet access for the AI provider |
| Provider | API access and your own credential, where required |
| Phone setup | Phone and watch on the same Wi-Fi network |

## Installation and setup

### Install the APK

Download [GeminiWear.apk](build/apk/GeminiWear.apk) and install it on the watch with ADB.

```bash
adb install -r build/apk/GeminiWear.apk
```

### Connect an AI provider

1. Open **Ustawienia** using the gear icon and choose a provider.
2. Tap **Wprowadź klucz API**. Open the HTTPS address shown on the watch, enter its pairing code, and paste your API key. The watch uses a local certificate, so your browser may show a certificate warning. You can also enter the key directly on the watch.
3. Pick a model and tap **Zapisz i użyj**. For a custom server, enter its HTTPS base URL or the full `/chat/completions` URL.

### Build and test

Install JDK 17 or newer, Android SDK platform `android-36.1`, and Build Tools `36.1.0`. Set `ANDROID_SDK_ROOT` if needed.

```bash
./build_apk.sh
./test_api.sh
```

## Using the app

* **Models on your phone** opens a local web page for searching the provider’s catalog, adding favorites, and choosing the active model.
* **Model and routing** lets you set the model and configure OpenRouter routing. A specific endpoint disables fallback routing, for example when you select `cohere/fp8`.
* **Skills and AGENTS.md** opens the local instruction editor. Add up to 12 Markdown skills and mark the ones to include in AI requests as favorites.
* **Appearance** lets you switch the theme immediately. The selected theme persists across restarts.

The watch stores your provider keys and chat history locally. Questions, attached photos, and enabled instructions are sent to the configured AI provider when you submit a request.
