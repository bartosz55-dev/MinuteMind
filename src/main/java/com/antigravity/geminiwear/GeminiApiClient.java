package com.antigravity.geminiwear;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class GeminiApiClient {
    private static final String TAG = "GeminiApiClient";

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface ResponseCallback {
        void onSuccess(String reply);
        default void onSuccess(String reply, String usedModel, boolean wasFallback) {
            onSuccess(reply);
        }
        void onError(String errorMessage);
    }

    public interface ModelsDiscoveryCallback {
        void onDiscovered(String newestModel, boolean isNewer);
    }

    private static class ApiException extends Exception {
        final int httpCode;
        final String apiStatus;

        ApiException(int httpCode, String apiStatus, String message) {
            super(message);
            this.httpCode = httpCode;
            this.apiStatus = apiStatus != null ? apiStatus : "";
        }

        boolean isAuthOrKeyError() {
            String msg = getMessage() != null ? getMessage().toLowerCase() : "";
            return httpCode == 401 || httpCode == 403
                    || (httpCode == 400 && (msg.contains("api key") || msg.contains("api_key")));
        }

        boolean isThinkingConfigUnsupported() {
            if (httpCode != 400) return false;
            String msg = getMessage() != null ? getMessage().toLowerCase() : "";
            return msg.contains("thinking") || msg.contains("invalid argument");
        }
    }

    public static void askGeminiHistory(final Context context, final String apiKey, final List<ChatMessage> chatHistory, final ResponseCallback callback) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            callback.onError("Brak klucza Gemini API.");
            return;
        }
        if (chatHistory == null || chatHistory.isEmpty()) {
            callback.onError("Pusta historia wiadomości.");
            return;
        }

        final String requestedModel = ModelConfig.getEffectiveModel(context);
        final int thinkingBudget = ModelConfig.getThinkingBudget(context);
        final List<String> modelsToTry = ModelConfig.getFallbackCandidates(requestedModel);

        executor.execute(new Runnable() {
            @Override
            public void run() {
                String responseText = null;
                String usedModel = null;
                String primaryError = null;
                String lastError = null;

                for (int idx = 0; idx < modelsToTry.size(); idx++) {
                    String model = modelsToTry.get(idx);
                    boolean isPrimary = (idx == 0);
                    int readTimeoutMs = isPrimary
                            ? (thinkingBudget >= ModelConfig.THINKING_HIGH ? 32000 : 25000)
                            : 15000;

                    try {
                        Log.d(TAG, "Calling Gemini model: " + model + " (budget=" + thinkingBudget + ")");
                        responseText = callWithThinkingFallback(apiKey, model, chatHistory, thinkingBudget, readTimeoutMs);
                        if (responseText != null && !responseText.isEmpty()) {
                            usedModel = model;
                            break;
                        }
                    } catch (ApiException ae) {
                        Log.w(TAG, "Model " + model + " API error (" + ae.httpCode + "): " + ae.getMessage());
                        if (isPrimary) primaryError = ae.getMessage();
                        lastError = ae.getMessage();
                        if (ae.isAuthOrKeyError()) {
                            break; // Bad key affects all models; fail immediately
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "Model " + model + " failed: " + e.getMessage());
                        String msg = e.getMessage() != null ? e.getMessage() : "Błąd sieci / limit czasu";
                        if (isPrimary) primaryError = msg;
                        lastError = msg;
                    }
                }

                final String finalResponse = responseText;
                final String finalUsedModel = usedModel;
                final boolean wasFallback = (usedModel != null && !usedModel.equals(requestedModel));
                final String finalError = primaryError != null ? primaryError : lastError;

                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (finalResponse != null) {
                            callback.onSuccess(finalResponse, finalUsedModel, wasFallback);
                        } else {
                            callback.onError(finalError != null ? finalError : "Błąd połączenia z modelem Gemini.");
                        }
                    }
                });
            }
        });
    }

    public static void askGeminiHistory(final String apiKey, final List<ChatMessage> chatHistory, final ResponseCallback callback) {
        askGeminiHistory(null, apiKey, chatHistory, callback);
    }

    /**
     * Checks Google API in background for available Gemini models and updates cache + Auto target.
     */
    public static void checkForModelUpdates(final Context context, final String apiKey, final ModelsDiscoveryCallback callback) {
        if (apiKey == null || apiKey.trim().isEmpty() || context == null) return;

        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String urlString = "https://generativelanguage.googleapis.com/v1beta/models?key=" + apiKey.trim() + "&pageSize=100";
                    URL url = new URL(urlString);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(12000);

                    int code = conn.getResponseCode();
                    if (code >= 200 && code < 300) {
                        BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) {
                            sb.append(line);
                        }
                        reader.close();

                        JSONObject json = new JSONObject(sb.toString());
                        JSONArray models = json.optJSONArray("models");
                        if (models != null) {
                            ModelConfig.saveDiscoveredModels(context, models);
                            final String newest = ModelConfig.extractNewestChatModel(models);
                            String current = ModelConfig.getLatestDiscoveredModel(context);
                            final boolean isNewer = !newest.equals(current);

                            if (ModelConfig.isAutoUpdateEnabled(context) && isNewer) {
                                ModelConfig.setLatestDiscoveredModel(context, newest);
                                Log.i(TAG, "Auto-updated latest model to: " + newest);
                            }

                            if (callback != null) {
                                mainHandler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        callback.onDiscovered(newest, isNewer);
                                    }
                                });
                            }
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Error checking for model updates: " + e.getMessage());
                }
            }
        });
    }

    private static String callWithThinkingFallback(String apiKey, String modelName, List<ChatMessage> chatHistory, int thinkingBudget, int readTimeoutMs) throws Exception {
        try {
            return callModelWithHistory(apiKey, modelName, chatHistory, thinkingBudget, true, readTimeoutMs);
        } catch (ApiException ae) {
            if (ae.isThinkingConfigUnsupported()) {
                Log.i(TAG, "Retrying " + modelName + " without thinkingConfig due to 400 error");
                return callModelWithHistory(apiKey, modelName, chatHistory, thinkingBudget, false, readTimeoutMs);
            }
            throw ae;
        }
    }

    private static String callModelWithHistory(String apiKey, String modelName, List<ChatMessage> chatHistory, int thinkingBudget, boolean includeThinkingConfig, int readTimeoutMs) throws Exception {
        String urlString = "https://generativelanguage.googleapis.com/v1beta/models/" + modelName + ":generateContent?key=" + apiKey.trim();
        URL url = new URL(urlString);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(readTimeoutMs);
        conn.setDoOutput(true);

        JSONObject payload = new JSONObject();

        // System Instruction
        JSONObject systemInstruction = new JSONObject();
        JSONArray sysParts = new JSONArray();
        JSONObject sysPartText = new JSONObject();
        sysPartText.put("text", "Jesteś inteligentnym, pomocnym asystentem Gemini na smartwatchu Xiaomi Watch 2 z Wear OS. " +
                "Prowadzisz naturalną rozmowę z użytkownikiem i pamiętasz kontekst. " +
                "Odpowiadaj po polsku w sposób wyczerpujący, ale zwięzły i naturalny na okrągłym ekranie zegarka. " +
                "Zawsze dokończ swoją odpowiedź i myśli w całości, nigdy nie ucinaj zdań w połowie.");
        sysParts.put(sysPartText);
        systemInstruction.put("parts", sysParts);
        payload.put("system_instruction", systemInstruction);

        // Contents (Multi-turn conversation history; send inline image bytes only for latest image to avoid bloat)
        int startIdx = Math.max(0, chatHistory.size() - 10);
        int latestImageIdx = -1;
        for (int i = chatHistory.size() - 1; i >= startIdx; i--) {
            if (chatHistory.get(i).hasImage()) {
                latestImageIdx = i;
                break;
            }
        }

        JSONArray contents = new JSONArray();
        for (int i = startIdx; i < chatHistory.size(); i++) {
            ChatMessage msg = chatHistory.get(i);
            JSONObject contentObj = new JSONObject();
            contentObj.put("role", msg.isUser() ? "user" : "model");
            JSONArray parts = new JSONArray();

            if (msg.hasImage() && i == latestImageIdx) {
                JSONObject imgPart = new JSONObject();
                JSONObject inlineData = new JSONObject();
                inlineData.put("mime_type", "image/jpeg");
                inlineData.put("data", msg.getBase64Image());
                imgPart.put("inline_data", inlineData);
                parts.put(imgPart);
            }

            JSONObject textPart = new JSONObject();
            String msgText = (msg.getText() != null && !msg.getText().isEmpty())
                    ? msg.getText()
                    : (msg.hasImage() ? "Przeanalizuj to zdjęcie." : "");
            textPart.put("text", msgText);
            parts.put(textPart);

            contentObj.put("parts", parts);
            contents.put(contentObj);
        }
        payload.put("contents", contents);

        // Generation Config with per-model compatible thinkingConfig
        JSONObject genConfig = new JSONObject();
        genConfig.put("temperature", 0.7);
        int maxTokens = Math.max(4096, Math.min(24576, thinkingBudget + 4096));
        genConfig.put("maxOutputTokens", maxTokens);

        if (includeThinkingConfig && !ModelConfig.isGemmaModel(modelName)) {
            JSONObject thinkingConfig = buildThinkingConfig(modelName, thinkingBudget);
            if (thinkingConfig != null) {
                genConfig.put("thinkingConfig", thinkingConfig);
            }
        }

        payload.put("generationConfig", genConfig);

        byte[] postData = payload.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(postData);
            os.flush();
        }

        int responseCode = conn.getResponseCode();
        InputStream is = (responseCode >= 200 && responseCode < 300) ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
            }
        }

        if (responseCode < 200 || responseCode >= 300) {
            String errBody = sb.toString();
            String parsedMsg = null;
            String parsedStatus = "";
            try {
                JSONObject errJson = new JSONObject(errBody);
                if (errJson.has("error")) {
                    JSONObject errObj = errJson.getJSONObject("error");
                    parsedMsg = errObj.optString("message", "Kod błędu: " + responseCode);
                    parsedStatus = errObj.optString("status", "");
                }
            } catch (Exception ignored) {}

            if (parsedMsg != null) {
                throw new ApiException(responseCode, parsedStatus, formatFriendlyError(modelName, responseCode, parsedMsg));
            }
            throw new ApiException(responseCode, "", "Błąd serwera (" + responseCode + ") dla " + modelName);
        }

        JSONObject respJson = new JSONObject(sb.toString());
        if (respJson.has("candidates")) {
            JSONArray candidates = respJson.getJSONArray("candidates");
            if (candidates.length() > 0) {
                JSONObject candidate = candidates.getJSONObject(0);
                if (candidate.has("content")) {
                    JSONObject content = candidate.getJSONObject("content");
                    if (content.has("parts")) {
                        JSONArray parts = content.getJSONArray("parts");
                        StringBuilder replyBuilder = new StringBuilder();
                        for (int p = 0; p < parts.length(); p++) {
                            JSONObject part = parts.getJSONObject(p);
                            if (part.optBoolean("thought", false)) {
                                continue; // Do not render or speak internal model thoughts
                            }
                            if (part.has("text")) {
                                replyBuilder.append(part.getString("text"));
                            }
                        }
                        if (replyBuilder.length() > 0) {
                            return replyBuilder.toString().trim();
                        }
                    }
                }
            }
        }

        return "Gemini nie zwróciło odpowiedzi.";
    }

    private static JSONObject buildThinkingConfig(String modelName, int thinkingBudget) throws Exception {
        if (ModelConfig.usesThinkingLevel(modelName)) {
            if (thinkingBudget <= ModelConfig.THINKING_OFF) {
                // Gemini 4 rejects MINIMAL; omitting thinkingConfig gives fastest behavior cleanly
                return null;
            }
            JSONObject cfg = new JSONObject();
            if (thinkingBudget <= ModelConfig.THINKING_LOW) {
                cfg.put("thinkingLevel", "LOW");
            } else if (thinkingBudget <= ModelConfig.THINKING_MEDIUM) {
                cfg.put("thinkingLevel", "MEDIUM");
            } else {
                cfg.put("thinkingLevel", "HIGH");
            }
            return cfg;
        }

        if (thinkingBudget <= ModelConfig.THINKING_OFF && ModelConfig.rejectsZeroThinkingBudget(modelName)) {
            // Avoid 400 INVALID_ARGUMENT on flash-lite models when THINKING_OFF is chosen
            return null;
        }

        if (thinkingBudget >= 0) {
            JSONObject cfg = new JSONObject();
            cfg.put("thinkingBudget", thinkingBudget);
            return cfg;
        }
        return null;
    }

    private static String formatFriendlyError(String modelName, int code, String rawMsg) {
        String name = ModelConfig.getModelDisplayName(modelName);
        if (code == 429) {
            if (rawMsg.contains("limit: 0")) {
                return name + ": limit 0 w planie Free Tier (wymaga płatnego klucza API).";
            }
            return name + ": przekroczono limit zapytań (429). Spróbuj za chwilę.";
        }
        if (code == 503) {
            return name + ": model chwilowo przeciążony (503).";
        }
        if (code == 404) {
            return name + ": model niedostępny lub wycofany (404).";
        }
        if (rawMsg.length() > 160) {
            rawMsg = rawMsg.substring(0, 160) + "...";
        }
        return "Błąd API (" + code + ") [" + name + "]: " + rawMsg;
    }
}
