package com.antigravity.geminiwear;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class ChatApiClient {
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    interface Callback {
        void onSuccess(String reply, String usedModel, boolean wasFallback);
        void onError(String error);
        default void onAuthenticationError(String error) { onError(error); }
    }

    static void ask(Context context, AiProvider provider, List<ChatMessage> history, Callback callback) {
        String key = ApiKeyStore.getApiKey(context, provider);
        if (key.isEmpty() && provider != AiProvider.CUSTOM) {
            callback.onAuthenticationError("Brak klucza API dla " + provider.label + ".");
            return;
        }

        InstructionProfile instructions = new InstructionStore(context).read();
        List<ChatMessage> snapshot = new ArrayList<>(history);
        if (provider == AiProvider.GEMINI) {
            GeminiApiClient.askGeminiHistory(context, key, snapshot, instructions, callback);
            return;
        }

        String model = ApiKeyStore.getModel(context, provider);
        String endpoint = provider == AiProvider.CUSTOM ? ApiKeyStore.getCustomEndpoint(context) : "";
        OpenRouterRouting routing = provider == AiProvider.OPENROUTER
                ? ApiKeyStore.getOpenRouterRouting(context) : OpenRouterRouting.AUTO;
        ThinkingEffort effort = ApiKeyStore.getThinkingEffort(context, provider);
        executor.execute(() -> {
            try {
                String reply = ProviderApiClient.ask(provider, endpoint, model, key, snapshot, routing, instructions, effort);
                mainHandler.post(() -> callback.onSuccess(reply, model, false));
            } catch (ProviderApiClient.ApiError e) {
                mainHandler.post(() -> {
                    if (e.code == 401) callback.onAuthenticationError(e.getMessage());
                    else callback.onError(e.getMessage());
                });
            } catch (SocketTimeoutException e) {
                mainHandler.post(() -> callback.onError(provider.label + ": przekroczono czas oczekiwania."));
            } catch (JSONException e) {
                mainHandler.post(() -> callback.onError(provider.label + ": nieprawidłowa odpowiedź API."));
            } catch (IOException | IllegalArgumentException e) {
                mainHandler.post(() -> callback.onError(provider.label + ": błąd połączenia z API."));
            }
        });
    }
}
