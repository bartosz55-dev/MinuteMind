package com.antigravity.geminiwear;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;

final class ProviderApiClient {
    private static final int MAX_OUTPUT_TOKENS = 4096;
    private static final String SYSTEM_PROMPT = "Jesteś pomocnym asystentem na zegarku z Wear OS. "
            + "Odpowiadaj po polsku, naturalnie i zwięźle. Zawsze dokończ odpowiedź.";

    static String ask(AiProvider provider, String customEndpoint, String model, String apiKey,
                      List<ChatMessage> history, OpenRouterRouting routing, InstructionProfile instructions,
                      ThinkingEffort effort)
            throws IOException, JSONException {
        ApiHttp.Response response = ApiHttp.request(URI.create(provider.endpoint(customEndpoint)).toURL(),
                headers(provider, apiKey), requestBody(provider, model, history, routing, instructions, effort),
                effort == ThinkingEffort.HIGH || effort == ThinkingEffort.EXTENDED ? 90000 : 60000);
        if (!response.isSuccessful()) {
            throw new ApiError(errorMessage(provider, response.code(), response.body(), effort), response.code());
        }

        JSONObject json = new JSONObject(response.body());
        JSONObject error = json.optJSONObject("error");
        if (error != null) {
            int code = error.optInt("code", 0);
            throw new ApiError(errorMessage(provider, code, error.toString(), effort), code);
        }

        String reply = responseText(provider, json);
        if (reply.isEmpty()) {
            String hint = effort == ThinkingEffort.AUTO || effort == ThinkingEffort.OFF
                    ? "" : " Spróbuj niższego poziomu myślenia.";
            throw new ApiError(provider.label + ": model nie zwrócił tekstu." + hint);
        }
        return reply;
    }

    static String checkOpenRouterKey(String key) throws IOException, JSONException {
        ApiHttp.Response response = ApiHttp.request(URI.create("https://openrouter.ai/api/v1/key").toURL(),
                headers(AiProvider.OPENROUTER, key), null, 8000);
        return describeOpenRouterKey(response);
    }

    static String describeOpenRouterKey(ApiHttp.Response response) throws JSONException {
        if (response.code() == 401) return "Klucz odrzucony (401). Wklej aktywny klucz OpenRouter.";
        if (!response.isSuccessful()) return "Nie udało się sprawdzić klucza (HTTP " + response.code() + ").";
        JSONObject data = new JSONObject(response.body()).getJSONObject("data");
        if (data.optBoolean("is_management_key") || data.optBoolean("is_provisioning_key")) {
            return "To klucz zarządzania. Wklej klucz API do rozmów.";
        }
        if (!data.isNull("limit_remaining") && data.optDouble("limit_remaining", 1) <= 0) {
            return "Klucz aktywny. Wyczerpano ustawiony limit wydatków.";
        }
        return "OpenRouter zaakceptował klucz.";
    }

    static Map<String, String> headers(AiProvider provider, String apiKey) {
        if (provider == AiProvider.ANTHROPIC) {
            return Map.of("x-api-key", apiKey, "anthropic-version", "2023-06-01");
        }
        return apiKey.isEmpty() ? Map.of() : Map.of("Authorization", "Bearer " + apiKey);
    }

    static JSONObject requestBody(AiProvider provider, String model, List<ChatMessage> history)
            throws JSONException {
        return requestBody(provider, model, history, OpenRouterRouting.AUTO);
    }

    static JSONObject requestBody(AiProvider provider, String model, List<ChatMessage> history,
                                  OpenRouterRouting routing) throws JSONException {
        return requestBody(provider, model, history, routing, InstructionProfile.EMPTY);
    }

    static JSONObject requestBody(AiProvider provider, String model, List<ChatMessage> history,
                                  OpenRouterRouting routing, InstructionProfile instructions) throws JSONException {
        return requestBody(provider, model, history, routing, instructions, ThinkingEffort.AUTO);
    }

    static JSONObject requestBody(AiProvider provider, String model, List<ChatMessage> history,
                                  OpenRouterRouting routing, InstructionProfile instructions,
                                  ThinkingEffort effort) throws JSONException {
        String systemPrompt = instructions.buildPrompt(SYSTEM_PROMPT);
        boolean claude = provider == AiProvider.ANTHROPIC;
        JSONObject body = new JSONObject().put("model", model);
        if (provider == AiProvider.OPENROUTER) routing.apply(body);
        int thinkingBudget = effort.apply(provider, model, body);
        JSONArray messages = new JSONArray();
        if (claude) {
            body.put("system", systemPrompt);
        } else {
            messages.put(new JSONObject().put("role", "system").put("content", systemPrompt));
        }

        int start = ChatMessage.contextStart(history);
        int imageIndex = ChatMessage.latestImageIndex(history, start);
        for (int i = start; i < history.size(); i++) {
            ChatMessage message = history.get(i);
            String prompt = message.getPromptText();
            Object content = prompt;
            if (i == imageIndex) {
                content = new JSONArray()
                        .put(imagePart(claude, message.getBase64Image()))
                        .put(new JSONObject().put("type", "text").put("text", prompt));
            }
            messages.put(new JSONObject().put("role", message.isUser() ? "user" : "assistant")
                    .put("content", content));
        }
        String tokenField = claude || provider == AiProvider.CUSTOM ? "max_tokens" : "max_completion_tokens";
        return body.put("messages", messages).put(tokenField, MAX_OUTPUT_TOKENS + thinkingBudget);
    }

    private static JSONObject imagePart(boolean claude, String jpeg) throws JSONException {
        if (claude) {
            JSONObject source = new JSONObject().put("type", "base64")
                    .put("media_type", "image/jpeg").put("data", jpeg);
            return new JSONObject().put("type", "image").put("source", source);
        }
        return new JSONObject().put("type", "image_url")
                .put("image_url", new JSONObject().put("url", "data:image/jpeg;base64," + jpeg));
    }

    static String responseText(AiProvider provider, JSONObject response) throws JSONException {
        if (provider == AiProvider.ANTHROPIC) {
            JSONArray blocks = response.getJSONArray("content");
            StringBuilder reply = new StringBuilder();
            for (int i = 0; i < blocks.length(); i++) {
                JSONObject block = blocks.getJSONObject(i);
                if ("text".equals(block.optString("type"))) reply.append(block.getString("text"));
            }
            return reply.toString().trim();
        }
        JSONArray choices = response.getJSONArray("choices");
        JSONObject choice = choices.optJSONObject(0);
        JSONObject message = choice != null ? choice.optJSONObject("message") : null;
        Object content = message != null ? message.opt("content") : null;
        return content instanceof String ? ((String) content).trim() : "";
    }

    static String errorMessage(AiProvider provider, int code, String body, ThinkingEffort effort) {
        if (effort != ThinkingEffort.AUTO && (code == 400 || code == 422 || code == 0)) {
            String detail = body.toLowerCase(java.util.Locale.ROOT);
            if (detail.contains("reasoning") || detail.contains("thinking") || detail.contains("budget_tokens")
                    || detail.contains("output_config") || detail.contains("effort")) {
                return provider.label + ": API odrzuciło poziom myślenia. Wybierz inny poziom lub Domyślne.";
            }
            return provider.label + ": sprawdź model i zdjęcia lub ustaw poziom myślenia na Domyślne.";
        }
        String detail = switch (code) {
            case 400, 422 -> "sprawdź ID modelu i obsługę zdjęć.";
            case 401, 403 -> "sprawdź klucz API i jego uprawnienia.";
            case 402 -> "sprawdź saldo i rozliczenia konta.";
            case 404 -> "sprawdź ID modelu lub adres API.";
            case 429 -> "przekroczono limit zapytań lub środków.";
            case 503, 529 -> "usługa jest chwilowo przeciążona.";
            default -> "żądanie zakończyło się błędem.";
        };
        return provider.label + (code > 0 ? " (" + code + "): " : ": ") + detail;
    }

    static final class ApiError extends IOException {
        private static final long serialVersionUID = 1L;

        final int code;

        ApiError(String message) {
            this(message, 0);
        }

        ApiError(String message, int code) {
            super(message);
            this.code = code;
        }
    }
}
