package com.antigravity.geminiwear;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

final class ModelCatalog {
    private ModelCatalog() {}

    static byte[] load(Context context, AiProvider provider, String endpoint,
                       String key, String selected, Set<String> favorites) {
        Map<String, String> models = new LinkedHashMap<>();
        boolean loaded = false;
        try {
            loaded = fetch(provider, endpoint, key, models);
        } catch (IOException | JSONException | IllegalArgumentException ignored) {
            // The currently configured models stay selectable during an API failure.
        }
        if (provider == AiProvider.GEMINI) {
            for (ModelConfig.ModelOption option : ModelConfig.getSelectableModels(context)) {
                if (KeySetupServer.validModel(option.id)) models.putIfAbsent(option.id, option.displayName);
            }
        } else if (!provider.defaultModel.isEmpty()) {
            models.putIfAbsent(provider.defaultModel, provider.defaultModel);
        }
        for (String id : favorites) models.putIfAbsent(id, id);
        if (!selected.isEmpty()) models.putIfAbsent(selected, selected);
        JSONArray items = new JSONArray();
        for (Map.Entry<String, String> model : models.entrySet()) {
            items.put(new JSONObject(Map.of("id", model.getKey(), "name", model.getValue())));
        }
        return new JSONObject(Map.of("models", items, "favorites", new JSONArray(favorites),
                "selected", selected, "provider", provider.label, "loaded", loaded))
                .toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static boolean fetch(AiProvider provider, String endpoint, String key, Map<String, String> models)
            throws IOException, JSONException {
        if (provider != AiProvider.OPENROUTER && provider != AiProvider.CUSTOM && key.isEmpty()) return false;
        if (provider == AiProvider.CUSTOM && endpoint.isEmpty()) return false;
        boolean gemini = provider == AiProvider.GEMINI;
        boolean claude = provider == AiProvider.ANTHROPIC;
        String base = gemini ? "https://generativelanguage.googleapis.com/v1beta/models"
                : claude ? "https://api.anthropic.com/v1/models"
                : provider.endpoint(endpoint).replaceFirst("/chat/completions$", "/models");
        Map<String, String> headers = gemini ? Map.of("x-goog-api-key", key) : ProviderApiClient.headers(provider, key);
        String query = gemini ? "?pageSize=100" : claude ? "?limit=100" : "";
        Set<String> seenCursors = new HashSet<>();
        for (int page = 0; page < 8; page++) {
            ApiHttp.Response response = ApiHttp.request(URI.create(base + query).toURL(), headers, null, 8000, 4_000_000);
            if (!response.isSuccessful()) return false;
            JSONObject body = new JSONObject(response.body());
            JSONArray entries = body.getJSONArray(gemini ? "models" : "data");
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.optJSONObject(i);
                if (entry == null || (gemini && !supportsChat(entry))) continue;
                String id = gemini ? entry.optString("name").replaceFirst("^models/", "") : entry.optString("id");
                if (!KeySetupServer.validModel(id)) continue;
                if (provider == AiProvider.OPENAI && !isOpenAiChatModel(id)) continue;
                String name = entry.optString(gemini ? "displayName" : claude ? "display_name" : "name", id);
                models.put(id, name);
            }
            boolean claudeHasMore = claude && body.optBoolean("has_more");
            String next = gemini && !body.isNull("nextPageToken") ? body.optString("nextPageToken")
                    : claudeHasMore && !body.isNull("last_id") ? body.optString("last_id") : "";
            if (next.isEmpty()) return !claudeHasMore;
            if (!seenCursors.add(next)) return false;
            query = (gemini ? "?pageSize=100&pageToken=" : "?limit=100&after_id=") + URLEncoder.encode(next, "UTF-8");
        }
        return false;
    }

    private static boolean isOpenAiChatModel(String id) {
        String base = id.startsWith("ft:") ? id.substring(3).split(":", 2)[0] : id;
        return base.matches("(?i)(gpt-|o[0-9]|chatgpt-).*")
                && !base.matches("(?i).*(audio|realtime|transcri|tts|image|deep-research).*");
    }

    private static boolean supportsChat(JSONObject model) {
        JSONArray methods = model.optJSONArray("supportedGenerationMethods");
        for (int i = 0; methods != null && i < methods.length(); i++) {
            if ("generateContent".equals(methods.optString(i))) {
                return !ModelConfig.isDeprecatedOrNonChat(model.optString("name").replaceFirst("^models/", ""));
            }
        }
        return false;
    }
}
