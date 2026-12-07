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

### Using the app

#### Historia i ulubione modele

- Ikona zegara w nagłówku otwiera historię. Możesz wznowić rozmowę z bieżącym dostawcą, otworzyć podgląd pozostałych, rozpocząć nową rozmowę lub usunąć jedną rozmowę albo całą historię. Zegarek zapisuje pytania ze zdjęciami i odpowiedzi po zakończonej wymianie.
- W ustawieniach wybierz **Modele na telefonie** i otwórz stronę z adresu pokazanego na zegarku. Wpisz kod i wybierz **Pobierz listę modeli**, by szukać po nazwie lub ID. Gwiazdka oznacza ulubiony model, a dotknięcie nazwy wybiera model główny.
- Zaznacz **Ustaw model główny automatycznie po wysłaniu**, aby zegarek od razu zastosował wybór. W pozostałych przypadkach wybierz na zegarku **Zapisz i użyj**. Ulubione modele są przypisane do dostawcy, a w przypadku własnego serwera również do jego adresu.

#### Routing OpenRouter

Wybierz OpenRouter, rozwiń **Model i routing** i dotknij **Routing OpenRouter**. Możesz zostawić routing automatyczny, priorytetowo traktować tempo generowania, czas do pierwszego tokenu albo cenę. Tryb **Konkretny endpoint** pozwala wpisać identyfikator z listy dostawców OpenRouter, np. `cohere/fp8`, i wyłącza przełączanie na inne trasy. Wybierz **Zapisz i użyj**, aby zapisać ustawienia dla OpenRouter. Jawny wybór routingu ma pierwszeństwo przed końcówkami `:nitro` i `:floor`.

#### Skille i instrukcje

Otwórz **Ustawienia → Skille i AGENTS.md** na zegarku. Na telefonie w tej samej sieci Wi-Fi otwórz pokazany adres HTTPS i wpisz kod. Możesz wczytać `AGENTS.md` lub `agent.md`, dodać do 12 plików `SKILL.md` i edytować ich treść. Zaznacz **Ulubiony · używaj automatycznie** przy wybranych skillach i kliknij **Zapisz na zegarku**.

MinuteMind przechowuje treść instrukcji lokalnie. Od kolejnego pytania dołącza instrukcje ogólne i treść ulubionych skilli do żądania wysyłanego bieżącemu dostawcy AI. Obsługiwany jest tekst Markdown. Pliki, skrypty i narzędzia wskazane w jego treści wymagają osobnej obsługi.

#### Poziom myślenia

W ustawieniach dostawcy wybierz **Myślenie**. OpenRouter otrzymuje `reasoning.effort`, OpenAI i własny serwer zgodny z Chat Completions otrzymują `reasoning_effort`, a Claude otrzymuje budżet tokenów lub konfigurację myślenia adaptacyjnego zależnie od modelu. Poziom zapisuje się osobno dla każdego dostawcy po dotknięciu **Zapisz i użyj**. Jeśli model nie akceptuje wybranej wartości, wybierz inny poziom albo **Domyślne**.

#### Wygląd

W ustawieniach przewiń do **Wygląd → Motyw** i wybierz Bursztyn, Lód, Miętę lub Lawendę. Kolor tła, głównych przycisków i wiadomości zmienia się od razu. Wybór zapisuje się na zegarku.

#### Zdjęcia

Ikona zdjęcia w czacie otwiera bibliotekę zegarka. Wybierz miniaturę, obejrzyj zdjęcie w podglądzie, a potem dotknij **Dołącz**. Bibliotekę można przewijać koronką. Na urządzeniach z systemowym wyborem dokumentów przycisk **Pliki** otwiera też zdjęcia spoza biblioteki.

