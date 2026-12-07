package com.antigravity.geminiwear;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

record OpenRouterRouting(Mode mode, String endpoint) {
    enum Mode {
        AUTO("Automatycznie", ""),
        THROUGHPUT("Najwięcej tokenów/s", "throughput"),
        LATENCY("Najszybszy początek", "latency"),
        PRICE("Najniższa cena", "price"),
        ENDPOINT("Konkretny endpoint", "");

        final String label;
        final String sort;

        Mode(String label, String sort) {
            this.label = label;
            this.sort = sort;
        }
    }

    static final OpenRouterRouting AUTO = new OpenRouterRouting(Mode.AUTO, "");

    static boolean validEndpoint(String endpoint) {
        return endpoint.length() <= 180 && endpoint.matches("[a-z0-9][a-z0-9-]*(/[a-z0-9][a-z0-9-]*){0,3}");
    }

    void apply(JSONObject body) throws JSONException {
        if (mode == Mode.AUTO) return;
        JSONObject preferences = new JSONObject();
        if (mode == Mode.ENDPOINT) {
            if (!validEndpoint(endpoint)) throw new IllegalArgumentException("Invalid OpenRouter endpoint");
            preferences.put("only", new JSONArray().put(endpoint));
            preferences.put("allow_fallbacks", false);
        } else {
            preferences.put("sort", mode.sort);
        }
        String model = body.getString("model").replaceFirst(":(nitro|floor)$", "");
        body.put("model", model);
        body.put("provider", preferences);
    }
}
