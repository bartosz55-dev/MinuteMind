# MinuteMind for Wear OS

Asystent na zegarki z Wear OS, przygotowany z myślą o okrągłych ekranach. Obsługuje pytania głosowe, tekst, zdjęcia oraz odczytywanie odpowiedzi po polsku.

## Instalacja i konfiguracja

1. Zainstaluj [GeminiWear.apk](build/apk/GeminiWear.apk) na zegarku przez ADB.

   ```bash
   adb install -r build/apk/GeminiWear.apk
   ```

2. Dotknij **Dodaj klucz API** na ekranie czatu lub otwórz ustawienia zębatką obok nazwy modelu. Wybierz **Dostawca AI**.
3. Dotknij **Wprowadź klucz API** i otwórz pokazany adres HTTPS w przeglądarce telefonu połączonego z tą samą siecią Wi-Fi. Wpisz jednorazowy kod z zegarka i wklej klucz. Możesz też wybrać **Wpisz na zegarku** i wpisać go bezpośrednio na zegarku.
4. Na zegarku wybierz **Zapisz i użyj**. Możesz też zmienić ID modelu.

Strona działa przez trzy minuty lub do odebrania klucza. Przeglądarka może wyświetlić ostrzeżenie o certyfikacie podpisanym przez zegarek. Jeśli korzystasz z zaufanej sieci Wi-Fi, możesz otworzyć dokładny adres pokazany przez aplikację. W razie blokady przez przeglądarkę wybierz **Wpisz na zegarku**.

| Dostawca | Domyślny model |
| --- | --- |
| Google Gemini | Gemini 4 Hydrogen, niski poziom myślenia |
| OpenRouter | `openai/gpt-5.4-mini` |
| OpenAI | `gpt-5.4-mini` |
| Anthropic (Claude) | `claude-haiku-4-5` |
| Własny (OpenAI) | Wpisz ID modelu i adres HTTPS, np. `https://api.example.com/v1` |

Własny serwer musi obsługiwać OpenAI Chat Completions. Możesz wpisać bazowy URL albo pełny adres kończący się na `/chat/completions`. Pole klucza zostaw puste, jeśli serwer nie wymaga uwierzytelniania.

Aplikacja zapisuje konfigurację każdego dostawcy osobno. Po zmianie dostawcy lub adresu własnego serwera rozpoczyna nowy czat. Zdjęcia wymagają modelu obsługującego obrazy. Klucz Gemini ustawiony w poprzedniej wersji zostanie przeniesiony przy aktualizacji. Nowa instalacja wymaga własnego klucza.

Przycisk **Sprawdź klucz** w ustawieniach OpenRouter sprawdza uwierzytelnienie bez generowania odpowiedzi. Jeśli OpenRouter odrzuci klucz w czacie, otwórz **Ustawienia klucza API** bezpośrednio pod komunikatem.

## Historia i ulubione modele

- Ikona zegara w nagłówku otwiera historię. Możesz wznowić rozmowę z bieżącym dostawcą, otworzyć podgląd pozostałych, rozpocząć nową rozmowę lub usunąć jedną rozmowę albo całą historię. Zegarek zapisuje pytania ze zdjęciami i odpowiedzi po zakończonej wymianie.
- W ustawieniach wybierz **Modele na telefonie** i otwórz stronę z adresu pokazanego na zegarku. Wpisz kod i wybierz **Pobierz listę modeli**, by szukać po nazwie lub ID. Gwiazdka oznacza ulubiony model, a dotknięcie nazwy wybiera model główny.
- Zaznacz **Ustaw model główny automatycznie po wysłaniu**, aby zegarek od razu zastosował wybór. W pozostałych przypadkach wybierz na zegarku **Zapisz i użyj**. Ulubione modele są przypisane do dostawcy, a w przypadku własnego serwera również do jego adresu.

## Routing OpenRouter

Wybierz OpenRouter, rozwiń **Model i routing** i dotknij **Routing OpenRouter**. Możesz zostawić routing automatyczny, priorytetowo traktować tempo generowania, czas do pierwszego tokenu albo cenę. Tryb **Konkretny endpoint** pozwala wpisać identyfikator z listy dostawców OpenRouter, np. `cohere/fp8`, i wyłącza przełączanie na inne trasy. Wybierz **Zapisz i użyj**, aby zapisać ustawienia dla OpenRouter. Jawny wybór routingu ma pierwszeństwo przed końcówkami `:nitro` i `:floor`.

## Skille i instrukcje

Otwórz **Ustawienia → Skille i AGENTS.md** na zegarku. Na telefonie w tej samej sieci Wi-Fi otwórz pokazany adres HTTPS i wpisz kod. Możesz wczytać `AGENTS.md` lub `agent.md`, dodać do 12 plików `SKILL.md` i edytować ich treść. Zaznacz **Ulubiony · używaj automatycznie** przy wybranych skillach i kliknij **Zapisz na zegarku**.

MinuteMind przechowuje treść instrukcji lokalnie. Od kolejnego pytania dołącza instrukcje ogólne i treść ulubionych skilli do żądania wysyłanego bieżącemu dostawcy AI. Obsługiwany jest tekst Markdown. Pliki, skrypty i narzędzia wskazane w jego treści wymagają osobnej obsługi.

## Poziom myślenia

W ustawieniach dostawcy wybierz **Myślenie**. OpenRouter otrzymuje `reasoning.effort`, OpenAI i własny serwer zgodny z Chat Completions otrzymują `reasoning_effort`, a Claude otrzymuje budżet tokenów lub konfigurację myślenia adaptacyjnego zależnie od modelu. Poziom zapisuje się osobno dla każdego dostawcy po dotknięciu **Zapisz i użyj**. Jeśli model nie akceptuje wybranej wartości, wybierz inny poziom albo **Domyślne**.

## Wygląd

W ustawieniach przewiń do **Wygląd → Motyw** i wybierz Bursztyn, Lód, Miętę lub Lawendę. Kolor tła, głównych przycisków i wiadomości zmienia się od razu. Wybór zapisuje się na zegarku.

## Zdjęcia

Ikona zdjęcia w czacie otwiera bibliotekę zegarka. Wybierz miniaturę, obejrzyj zdjęcie w podglądzie, a potem dotknij **Dołącz**. Bibliotekę można przewijać koronką. Na urządzeniach z systemowym wyborem dokumentów przycisk **Pliki** otwiera też zdjęcia spoza biblioteki.

## Budowa i testy

```bash
./build_apk.sh
./test_api.sh
```

Budowa korzysta z JDK 17 lub nowszego oraz Android SDK z platformą `android-36.1` i Build Tools `36.1.0`. Możesz wskazać katalog SDK przez `ANDROID_SDK_ROOT`. Testy uruchamiają się lokalnie i pobierają bibliotekę JSON przy pierwszym uruchomieniu.
