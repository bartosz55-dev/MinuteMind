package com.antigravity.geminiwear;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class GeminiApiClient {
    private static final String TAG = "GeminiApiClient";
    private static final String MODELS_URL = "https://generativelanguage.googleapis.com/v1beta/models";

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface ModelsDiscoveryCallback {
        void onDiscovered(String newestModel, boolean isNewer);
    }

    private static class ApiException extends Exception {
        final int httpCode;
        final String apiMessage;
        private static final long serialVersionUID = 1L;

        ApiException(int httpCode, String apiMessage, String message) {
            super(message);
            this.httpCode = httpCode;
            this.apiMessage = apiMessage;
        }

        boolean isAuthOrKeyError() {
            String msg = apiMessage.toLowerCase(java.util.Locale.ROOT);
            return httpCode == 401 || httpCode == 403
                    || (httpCode == 400 && (msg.contains("api key") || msg.contains("api_key")));
        }

        boolean isThinkingConfigUnsupported() {
            if (httpCode != 400) return false;
            String msg = apiMessage.toLowerCase(java.util.Locale.ROOT);
            return msg.contains("thinking") || msg.contains("invalid argument");
        }
    }

    public static void askGeminiHistory(final Context context, final String apiKey, final List<ChatMessage> chatHistory,
                                        final InstructionProfile instructions, final ChatApiClient.Callback callback) {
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
                boolean authenticationError = false;

                for (int idx = 0; idx < modelsToTry.size(); idx++) {
                    String model = modelsToTry.get(idx);
                    boolean isPrimary = (idx == 0);
                    int readTimeoutMs = isPrimary
                            ? (thinkingBudget >= ModelConfig.THINKING_HIGH ? 32000 : 25000)
                            : 15000;

                    try {
                        Log.d(TAG, "Calling Gemini model: " + model + " (budget=" + thinkingBudget + ")");
                        responseText = callWithThinkingFallback(apiKey, model, chatHistory, instructions, thinkingBudget, readTimeoutMs);
                        if (responseText != null && !responseText.isEmpty()) {
                            usedModel = model;
                            break;
                        }
                    } catch (ApiException ae) {
                        Log.w(TAG, "Model " + model + " API error (" + ae.httpCode + ")");
                        if (isPrimary) primaryError = ae.getMessage();
                        lastError = ae.getMessage();
                        if (ae.isAuthOrKeyError()) {
                            authenticationError = true;
                            break; // Bad key affects all models; fail immediately
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "Model " + model + " failed: " + e.getClass().getSimpleName());
                        String msg = "Google Gemini: błąd sieci lub nieprawidłowa odpowiedź.";
                        if (isPrimary) primaryError = msg;
                        lastError = msg;
                    }
                }

                final String finalResponse = responseText;
                final String finalUsedModel = usedModel;
                final boolean wasFallback = (usedModel != null && !usedModel.equals(requestedModel));
                final boolean rejectedKey = authenticationError;
                final String finalError = authenticationError || primaryError == null ? lastError : primaryError;

                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (finalResponse != null) {
                            callback.onSuccess(finalResponse, finalUsedModel, wasFallback);
                        } else if (rejectedKey) {
                            callback.onAuthenticationError(finalError);
                        } else {
                            callback.onError(finalError != null ? finalError : "Błąd połączenia z modelem Gemini.");
                        }
                    }
                });
            }
        });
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
                    ApiHttp.Response response = ApiHttp.request(
                            URI.create(MODELS_URL + "?pageSize=100").toURL(),
                            Map.of("x-goog-api-key", apiKey), null, 12000);
                    if (response.isSuccessful()) {
                        JSONObject json = new JSONObject(response.body());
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
                    Log.w(TAG, "Error checking for model updates: " + e.getClass().getSimpleName());
                }
            }
        });
    }

    private static String callWithThinkingFallback(String apiKey, String modelName, List<ChatMessage> chatHistory,
                                               InstructionProfile instructions, int thinkingBudget, int readTimeoutMs) throws Exception {
        try {
            return callModelWithHistory(apiKey, modelName, chatHistory, instructions, thinkingBudget, true, readTimeoutMs);
        } catch (ApiException ae) {
            if (!ae.isAuthOrKeyError() && ae.isThinkingConfigUnsupported()) {
                Log.i(TAG, "Retrying " + modelName + " without thinkingConfig due to 400 error");
                return callModelWithHistory(apiKey, modelName, chatHistory, instructions, thinkingBudget, false, readTimeoutMs);
            }
            throw ae;
        }
    }

    private static String callModelWithHistory(String apiKey, String modelName, List<ChatMessage> chatHistory,
                                               InstructionProfile instructions, int thinkingBudget, boolean includeThinkingConfig, int readTimeoutMs) throws Exception {
        JSONObject payload = new JSONObject();

        // System Instruction
        JSONObject systemInstruction = new JSONObject();
        JSONArray sysParts = new JSONArray();
        JSONObject sysPartText = new JSONObject();
        sysPartText.put("text", instructions.buildPrompt("Jesteś pomocnym asystentem MinuteMind na zegarku z Wear OS. " +
                "Prowadzisz naturalną rozmowę z użytkownikiem i pamiętasz kontekst. " +
                "Odpowiadaj po polsku w sposób wyczerpujący, ale zwięzły i naturalny na okrągłym ekranie zegarka. " +
                "Zawsze dokończ swoją odpowiedź i myśli w całości, nigdy nie ucinaj zdań w połowie."));
        sysParts.put(sysPartText);
        systemInstruction.put("parts", sysParts);
        payload.put("system_instruction", systemInstruction);

        int startIdx = ChatMessage.contextStart(chatHistory);
        int latestImageIdx = ChatMessage.latestImageIndex(chatHistory, startIdx);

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
            textPart.put("text", msg.getPromptText());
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

        ApiHttp.Response response = ApiHttp.request(
                URI.create(MODELS_URL + "/" + modelName + ":generateContent").toURL(),
                Map.of("x-goog-api-key", apiKey), payload, readTimeoutMs);
        if (!response.isSuccessful()) {
            JSONObject error = null;
            try {
                error = new JSONObject(response.body()).optJSONObject("error");
            } catch (org.json.JSONException ignored) {}
            String message = error == null ? "" : error.optString("message").replace(apiKey, "[klucz]");
            throw new ApiException(response.code(), message, formatFriendlyError(modelName, response.code(), message));
        }

        JSONObject respJson = new JSONObject(response.body());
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

        throw new IOException("Gemini nie zwróciło odpowiedzi.");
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
        if (code == 401 || code == 403
                || (code == 400 && (rawMsg.toLowerCase(java.util.Locale.ROOT).contains("api key")
                || rawMsg.toLowerCase(java.util.Locale.ROOT).contains("api_key")))) {
            return "Google Gemini (" + code + "): sprawdź klucz API i jego uprawnienia.";
        }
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
