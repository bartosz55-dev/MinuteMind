package com.antigravity.geminiwear;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

record InstructionProfile(String agents, List<Skill> skills) {
    static final int MAX_FILES = 12;
    static final int MAX_FILE_LENGTH = 16_000;
    static final int MAX_TOTAL_LENGTH = 48_000;
    static final InstructionProfile EMPTY = new InstructionProfile("", List.of());

    record Skill(String name, String markdown, boolean favorite) {}

    static InstructionProfile parse(String document) throws JSONException {
        JSONObject json = new JSONObject(document);
        String agents = requiredText(json, "agents");
        JSONArray array = json.getJSONArray("skills");
        if (agents.length() > MAX_FILE_LENGTH || array.length() > MAX_FILES) {
            throw new IllegalArgumentException("Profile exceeds file limits");
        }
        List<Skill> skills = new ArrayList<>();
        int total = agents.length();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            String name = requiredText(item, "name").trim();
            String markdown = requiredText(item, "markdown");
            if (name.isEmpty() || name.length() > 80 || name.matches("(?s).*[\\r\\n].*")
                    || markdown.length() > MAX_FILE_LENGTH || markdown.trim().isEmpty()
                    || !(item.opt("favorite") instanceof Boolean favorite)) {
                throw new IllegalArgumentException("Invalid skill");
            }
            total += markdown.length();
            if (total > MAX_TOTAL_LENGTH) throw new IllegalArgumentException("Profile exceeds total size");
            skills.add(new Skill(name, markdown, favorite));
        }
        return new InstructionProfile(agents, List.copyOf(skills));
    }

    private static String requiredText(JSONObject json, String key) throws JSONException {
        if (json.get(key) instanceof String text) return text;
        throw new IllegalArgumentException("Expected text");
    }

    String buildPrompt(String base) {
        StringBuilder text = new StringBuilder(base);
        if (!agents.trim().isEmpty()) text.append("\n\n## AGENTS.md\n").append(agents);
        for (Skill skill : skills) {
            if (skill.favorite()) {
                text.append("\n\n## Skill: ").append(skill.name()).append('\n').append(skill.markdown());
            }
        }
        return text.toString();
    }
}
