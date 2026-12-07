package com.antigravity.geminiwear;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ModelConfig {
    private static final String PREF_NAME = "gemini_wear_prefs";
    private static final String KEY_SELECTED_MODEL = "selected_model";
    private static final String KEY_THINKING_BUDGET = "thinking_budget";
    private static final String KEY_AUTO_UPDATE = "auto_update_models";
    private static final String KEY_LATEST_DISCOVERED = "latest_discovered_model";
    private static final String KEY_DISCOVERED_MODELS = "discovered_models_json";
    private static final String KEY_DEFAULT_APPLIED_V2 = "default_hydrogen_low_applied";

    public static final String MODEL_AUTO = "auto";

    // Curated Gemini 4 & 3.x models verified against generativelanguage.googleapis.com/v1beta/models
    public static final String MODEL_GEMINI_4_HYDROGEN = "gemini-4-hydrogen";
    public static final String MODEL_GEMINI_3_8_FLASH = "gemini-3.8-flash";
    public static final String MODEL_GEMINI_3_7_FLASH = "gemini-3.7-flash";
    public static final String MODEL_GEMINI_3_6_FLASH = "gemini-3.6-flash";
    public static final String MODEL_GEMINI_3_5_FLASH = "gemini-3.5-flash";
    public static final String MODEL_GEMINI_3_5_FLASH_LITE = "gemini-3.5-flash-lite";
    public static final String MODEL_GEMINI_3_1_FLASH_LITE = "gemini-3.1-flash-lite";
    public static final String MODEL_GEMINI_3_FLASH_PREVIEW = "gemini-3-flash-preview";

    // Advanced / Paid-tier (limit:0 on Free Tier, available if user supplies Tier 1+ key)
    public static final String MODEL_GEMINI_4_ARGON = "gemini-4-argon";
    public static final String MODEL_GEMINI_4_CARBON = "gemini-4-carbon";
    public static final String MODEL_GEMINI_4_NEON = "gemini-4-neon";
    public static final String MODEL_GEMINI_3_1_PRO = "gemini-3.1-pro-preview";

    // Thinking Budget values in tokens
    public static final int THINKING_OFF = 0;           // Instant response (no thinking)
    public static final int THINKING_LOW = 1024;        // Fast thinking
    public static final int THINKING_MEDIUM = 4096;     // Balanced thinking (default)
    public static final int THINKING_HIGH = 8192;       // Deep reasoning
    public static final int THINKING_EXTENDED = 16384;  // Extended reasoning

    public static class ModelOption {
        public final String id;
        public final String displayName;
        public final String description;
        public final boolean freeTierReady;

        public ModelOption(String id, String displayName, String description, boolean freeTierReady) {
            this.id = id;
            this.displayName = displayName;
            this.description = description;
            this.freeTierReady = freeTierReady;
        }
    }

    private static final List<ModelOption> CURATED_MODELS = new ArrayList<>();
    private static final Map<String, ModelOption> CURATED_MAP = new LinkedHashMap<>();

    static {
        addCurated(MODEL_GEMINI_4_HYDROGEN, "Gemini 4 Hydrogen", "Najnowszy Gemini 4 • Free Tier", true);
        addCurated(MODEL_GEMINI_3_8_FLASH, "Gemini 3.8 Flash", "Nowy Flash 3.8 • Wszechstronny", true);
        addCurated(MODEL_GEMINI_3_6_FLASH, "Gemini 3.6 Flash", "Bardzo stabilny i szybki (~1s)", true);
        addCurated(MODEL_GEMINI_3_5_FLASH, "Gemini 3.5 Flash", "Stabilny i dokładny (~1.3s)", true);
        addCurated(MODEL_GEMINI_3_5_FLASH_LITE, "Gemini 3.5 Flash-Lite", "Ultra szybki na zegarek (~0.5s)", true);
        addCurated(MODEL_GEMINI_3_1_FLASH_LITE, "Gemini 3.1 Flash-Lite", "Lekki i niezawodny", true);
        addCurated(MODEL_GEMINI_3_7_FLASH, "Gemini 3.7 Flash", "Flash 3.7", true);
        addCurated(MODEL_GEMINI_3_FLASH_PREVIEW, "Gemini 3 Flash Preview", "Flash 3 Preview", true);
        addCurated(MODEL_GEMINI_4_ARGON, "Gemini 4 Argon", "Gemini 4 Pro/Argon • Płatne API", false);
        addCurated(MODEL_GEMINI_4_CARBON, "Gemini 4 Carbon", "Gemini 4 Carbon • Płatne API", false);
        addCurated(MODEL_GEMINI_4_NEON, "Gemini 4 Neon", "Gemini 4 Neon • Płatne API", false);
        addCurated(MODEL_GEMINI_3_1_PRO, "Gemini 3.1 Pro", "Zaawansowany Pro • Płatne API", false);
    }

    private static void addCurated(String id, String name, String desc, boolean freeTierReady) {
        ModelOption opt = new ModelOption(id, name, desc, freeTierReady);
        CURATED_MODELS.add(opt);
        CURATED_MAP.put(id, opt);
    }

    /**
     * Returns true if a model ID is retired (404) or specialized for non-chat modalities
     * (TTS, image generation, live bidirectional audio, embeddings, robotics, etc.).
     */
    public static boolean isDeprecatedOrNonChat(String modelId) {
        if (modelId == null || modelId.trim().isEmpty()) return true;
        String id = modelId.toLowerCase(Locale.ROOT);
        if (id.startsWith("models/")) {
            id = id.substring(7);
        }

        // Retired / 404 models
        if (id.startsWith("gemini-1.") || id.startsWith("gemini-2.0") || id.startsWith("gemini-2.5")
                || id.equals("gemini-pro") || id.equals("gemini-pro-vision")) {
            return true;
        }

        // Non-chat / incompatible modalities
        return id.contains("-tts")
                || id.contains("-image")
                || id.contains("nano-banana")
                || id.contains("lyria")
                || id.contains("-live")
                || id.contains("transcribe")
                || id.contains("robotics")
                || id.contains("computer-use")
                || id.contains("deep-research")
                || id.contains("antigravity")
                || id.contains("customtools")
                || id.contains("embedding")
                || id.equals("aqa")
                || id.equals("genie-4")
                || id.contains("decision");
    }

    public static boolean isPaidOnlyPreset(String modelId) {
        if (modelId == null) return false;
        ModelOption opt = CURATED_MAP.get(modelId);
        if (opt != null) return !opt.freeTierReady;
        String lower = modelId.toLowerCase(Locale.ROOT);
        return lower.contains("-pro") || lower.contains("argon") || lower.contains("carbon")
                || lower.contains("neon") || lower.contains("omni");
    }

    public static boolean usesThinkingLevel(String modelId) {
        if (modelId == null) return false;
        return modelId.toLowerCase(Locale.ROOT).startsWith("gemini-4-");
    }

    public static boolean rejectsZeroThinkingBudget(String modelId) {
        if (modelId == null) return false;
        String lower = modelId.toLowerCase(Locale.ROOT);
        // 3.5-flash-lite and flash-lite-latest return 400 INVALID_ARGUMENT for thinkingBudget=0
        return lower.contains("3.5-flash-lite") || lower.contains("flash-lite-latest");
    }

    public static boolean isGemmaModel(String modelId) {
        return modelId != null && modelId.toLowerCase(Locale.ROOT).startsWith("gemma-");
    }

    private static SharedPreferences getPrefs(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_DEFAULT_APPLIED_V2, false)) {
            prefs.edit()
                    .putString(KEY_SELECTED_MODEL, MODEL_GEMINI_4_HYDROGEN)
                    .putInt(KEY_THINKING_BUDGET, THINKING_LOW)
                    .putBoolean(KEY_DEFAULT_APPLIED_V2, true)
                    .apply();
        }
        return prefs;
    }

    public static String getSelectedModel(Context context) {
        if (context == null) return MODEL_GEMINI_4_HYDROGEN;
        SharedPreferences prefs = getPrefs(context);
        String saved = prefs.getString(KEY_SELECTED_MODEL, MODEL_GEMINI_4_HYDROGEN);
        if (!MODEL_AUTO.equals(saved) && isDeprecatedOrNonChat(saved)) {
            prefs.edit().putString(KEY_SELECTED_MODEL, MODEL_GEMINI_4_HYDROGEN).apply();
            return MODEL_GEMINI_4_HYDROGEN;
        }
        return saved;
    }

    public static void setSelectedModel(Context context, String model) {
        if (context == null) return;
        getPrefs(context).edit().putString(KEY_SELECTED_MODEL, model).apply();
    }

    public static String getLatestDiscoveredModel(Context context) {
        if (context == null) return MODEL_GEMINI_4_HYDROGEN;
        SharedPreferences prefs = getPrefs(context);
        String saved = prefs.getString(KEY_LATEST_DISCOVERED, MODEL_GEMINI_4_HYDROGEN);
        if (isDeprecatedOrNonChat(saved) || isPaidOnlyPreset(saved)) {
            prefs.edit().putString(KEY_LATEST_DISCOVERED, MODEL_GEMINI_4_HYDROGEN).apply();
            return MODEL_GEMINI_4_HYDROGEN;
        }
        return saved;
    }

    public static void setLatestDiscoveredModel(Context context, String model) {
        if (context == null || isDeprecatedOrNonChat(model)) return;
        getPrefs(context).edit().putString(KEY_LATEST_DISCOVERED, model).apply();
    }

    public static boolean isAutoUpdateEnabled(Context context) {
        if (context == null) return true;
        return getPrefs(context).getBoolean(KEY_AUTO_UPDATE, true);
    }

    public static void setAutoUpdateEnabled(Context context, boolean enabled) {
        if (context == null) return;
        getPrefs(context).edit().putBoolean(KEY_AUTO_UPDATE, enabled).apply();
    }

    public static String getEffectiveModel(Context context) {
        String selected = getSelectedModel(context);
        if (MODEL_AUTO.equals(selected)) {
            return getLatestDiscoveredModel(context);
        }
        return selected;
    }

    public static int getThinkingBudget(Context context) {
        if (context == null) return THINKING_LOW;
        return getPrefs(context).getInt(KEY_THINKING_BUDGET, THINKING_LOW);
    }

    public static void setThinkingBudget(Context context, int budget) {
        if (context == null) return;
        getPrefs(context).edit().putInt(KEY_THINKING_BUDGET, budget).apply();
    }

    public static String getThinkingLevelName(Context context) {
        return getThinkingLevelName(getThinkingBudget(context));
    }

    static String getThinkingLevelName(int budget) {
        switch (budget) {
            case THINKING_OFF:
                return "Błyskawiczne";
            case THINKING_LOW:
                return "Niskie";
            case THINKING_MEDIUM:
                return "Średnie";
            case THINKING_HIGH:
                return "Wysokie";
            case THINKING_EXTENDED:
                return "Rozszerzone";
            default:
                return budget + " tok.";
        }
    }

    public static String getModelDisplayName(String modelId) {
        if (modelId == null) return "Gemini 4 Hydrogen";
        if (MODEL_AUTO.equals(modelId)) return "Auto (Najnowszy)";
        ModelOption curated = CURATED_MAP.get(modelId);
        if (curated != null) return curated.displayName;

        if (modelId.startsWith("gemini-")) {
            return "Gemini " + formatWords(modelId.substring(7));
        }
        if (modelId.startsWith("gemma-")) {
            return "Gemma " + formatWords(modelId.substring(6));
        }
        return modelId;
    }

    private static String formatWords(String raw) {
        String[] parts = raw.split("-");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            if (Character.isLetter(p.charAt(0))) {
                sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
            } else {
                sb.append(p);
            }
        }
        return sb.toString();
    }

    /**
     * Returns curated models plus any new chat models discovered dynamically from the API.
     */
    public static List<ModelOption> getSelectableModels(Context context) {
        List<ModelOption> list = new ArrayList<>();
        String latest = getLatestDiscoveredModel(context);
        list.add(new ModelOption(
                MODEL_AUTO,
                "Auto (Najnowszy)",
                "Aktualnie: " + getModelDisplayName(latest).replace("Gemini ", ""),
                true
        ));
        list.addAll(CURATED_MODELS);

        if (context != null) {
            SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            String jsonStr = prefs.getString(KEY_DISCOVERED_MODELS, null);
            if (jsonStr != null && !jsonStr.isEmpty()) {
                try {
                    JSONArray arr = new JSONArray(jsonStr);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        String id = o.optString("id", "");
                        String title = o.optString("name", getModelDisplayName(id));
                        if (!id.isEmpty() && !CURATED_MAP.containsKey(id) && !isDeprecatedOrNonChat(id) && !isGemmaModel(id)) {
                            boolean freeGuess = !isPaidOnlyPreset(id);
                            list.add(new ModelOption(id, title, "Wykryto automatycznie z API", freeGuess));
                        }
                    }
                } catch (Exception ignored) {}
            }
        }
        return list;
    }

    /**
     * Returns curated healthy fallback chain ordered for reliability and speed on Wear OS.
     */
    public static List<String> getFallbackCandidates(String primaryModel) {
        List<String> candidates = new ArrayList<>();
        if (primaryModel != null && !primaryModel.trim().isEmpty() && !isDeprecatedOrNonChat(primaryModel)) {
            candidates.add(primaryModel);
        }

        String[] healthyOrder = new String[]{
                MODEL_GEMINI_4_HYDROGEN,
                MODEL_GEMINI_3_8_FLASH,
                MODEL_GEMINI_3_6_FLASH,
                MODEL_GEMINI_3_5_FLASH,
                MODEL_GEMINI_3_5_FLASH_LITE,
                MODEL_GEMINI_3_1_FLASH_LITE,
                MODEL_GEMINI_3_7_FLASH
        };
        for (String m : healthyOrder) {
            if (!candidates.contains(m)) {
                candidates.add(m);
            }
        }
        return candidates;
    }

    /**
     * Saves all newly discovered chat models that support generateContent into SharedPreferences.
     */
    public static void saveDiscoveredModels(Context context, JSONArray modelsArray) {
        if (context == null || modelsArray == null) return;
        JSONArray discovered = new JSONArray();
        for (int i = 0; i < modelsArray.length(); i++) {
            JSONObject modelObj = modelsArray.optJSONObject(i);
            if (modelObj == null || !supportsGenerateContent(modelObj)) continue;

            String name = stripModelsPrefix(modelObj.optString("name", ""));
            if (isDeprecatedOrNonChat(name) || isGemmaModel(name)) continue;
            // Skip generic alias entries in UI selector
            if (name.endsWith("-latest")) continue;

            if (!CURATED_MAP.containsKey(name)) {
                try {
                    JSONObject item = new JSONObject();
                    item.put("id", name);
                    item.put("name", modelObj.optString("displayName", getModelDisplayName(name)));
                    discovered.put(item);
                } catch (Exception ignored) {}
            }
        }
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_DISCOVERED_MODELS, discovered.toString()).apply();
    }

    /**
     * Inspects the models array from Google API and returns the newest Free-Tier-compatible
     * chat model (supports Gemini 4 series such as gemini-4-hydrogen as well as 3.x/future Flash).
     */
    public static String extractNewestChatModel(JSONArray modelsArray) {
        String bestModel = MODEL_GEMINI_4_HYDROGEN;
        double bestScore = -1.0;

        if (modelsArray == null) return bestModel;

        Pattern verPattern = Pattern.compile("^gemini-(\\d+(?:\\.\\d+)?)(?:-|$)");

        for (int i = 0; i < modelsArray.length(); i++) {
            JSONObject modelObj = modelsArray.optJSONObject(i);
            if (modelObj == null || !supportsGenerateContent(modelObj)) continue;

            String name = stripModelsPrefix(modelObj.optString("name", ""));
            if (isDeprecatedOrNonChat(name) || isGemmaModel(name)) continue;
            if (name.endsWith("-latest") || isPaidOnlyPreset(name)) continue;

            // Only pick general chat Flash / Hydrogen models for Auto mode (skip lite & omni over full tiers unless higher gen)
            boolean isMainChat = name.equals(MODEL_GEMINI_4_HYDROGEN)
                    || name.endsWith("-flash")
                    || name.endsWith("-flash-preview");
            if (!isMainChat) continue;

            Matcher m = verPattern.matcher(name);
            if (m.find()) {
                try {
                    double ver = Double.parseDouble(m.group(1));
                    // Prefer stable over preview within same version
                    double score = ver * 10.0 + (name.contains("preview") ? 0.0 : 0.5);
                    if (score > bestScore) {
                        bestScore = score;
                        bestModel = name;
                    }
                } catch (Exception ignored) {}
            }
        }
        return bestModel;
    }

    private static boolean supportsGenerateContent(JSONObject modelObj) {
        JSONArray methods = modelObj.optJSONArray("supportedGenerationMethods");
        if (methods == null) return false;
        for (int j = 0; j < methods.length(); j++) {
            if ("generateContent".equals(methods.optString(j))) {
                return true;
            }
        }
        return false;
    }

    private static String stripModelsPrefix(String name) {
        if (name != null && name.startsWith("models/")) {
            return name.substring(7);
        }
        return name != null ? name : "";
    }
}
