package com.antigravity.geminiwear;

import org.json.JSONException;
import org.json.JSONObject;

enum ThinkingEffort {
    AUTO("Domyślne", "", 0),
    OFF("Wyłączone", "none", 0),
    LOW("Niskie", "low", 1024),
    MEDIUM("Średnie", "medium", 4096),
    HIGH("Wysokie", "high", 8192),
    EXTENDED("Rozszerzone", "xhigh", 16384);

    final String label;
    private final String effort;
    private final int budget;

    ThinkingEffort(String label, String effort, int budget) {
        this.label = label;
        this.effort = effort;
        this.budget = budget;
    }

    int apply(AiProvider provider, String model, JSONObject body) throws JSONException {
        if (this == AUTO) return 0;
        switch (provider) {
            case OPENROUTER -> body.put("reasoning", new JSONObject().put("effort", effort).put("exclude", true));
            case OPENAI, CUSTOM -> body.put("reasoning_effort", effort);
            case ANTHROPIC -> {
                if (this == OFF) {
                    String mode = model.startsWith("claude-sonnet-5-5") ? "between_tools" : "disabled";
                    body.put("thinking", new JSONObject().put("type", mode));
                } else if (model.matches("claude-(haiku|sonnet|opus)-4(-[0-5])?(-[0-9]{8})?")) {
                    body.put("thinking", new JSONObject().put("type", "enabled").put("budget_tokens", budget));
                } else {
                    body.put("thinking", new JSONObject().put("type", "adaptive"));
                    String outputEffort = this == EXTENDED ? "max" : effort;
                    body.put("output_config", new JSONObject().put("effort", outputEffort));
                }
            }
            case GEMINI -> throw new IllegalArgumentException("Gemini uses the native thinking budget");
        }
        // Keep room for the visible answer when the API bills thinking against the same token cap.
        return provider == AiProvider.CUSTOM ? 0 : budget;
    }
}
