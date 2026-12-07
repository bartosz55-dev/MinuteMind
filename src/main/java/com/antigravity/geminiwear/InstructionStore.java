package com.antigravity.geminiwear;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;

import java.nio.charset.StandardCharsets;

final class InstructionStore {
    private static final String EMPTY = "{\"agents\":\"\",\"skills\":[]}";
    private final SharedPreferences preferences;

    InstructionStore(Context context) {
        preferences = context.getSharedPreferences("assistant_instructions", Context.MODE_PRIVATE);
    }

    byte[] readDocument() {
        return document().getBytes(StandardCharsets.UTF_8);
    }

    boolean saveDocument(String document) {
        try {
            InstructionProfile.parse(document);
        } catch (JSONException | IllegalArgumentException invalid) {
            throw new IllegalArgumentException("Invalid profile", invalid);
        }
        if (!preferences.edit().putString("profile", document).commit()) return false;
        return true;
    }

    InstructionProfile read() {
        try {
            return InstructionProfile.parse(document());
        } catch (JSONException | IllegalArgumentException ignored) {
            return InstructionProfile.EMPTY;
        }
    }

    private String document() {
        return preferences.getString("profile", EMPTY);
    }
}
