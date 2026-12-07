package com.antigravity.geminiwear;

import java.util.List;

public class ChatMessage {
    public static final String ROLE_USER = "user";
    public static final String ROLE_MODEL = "model";

    private String role;
    private String text;
    private String base64Image;
    private long timestamp;

    public ChatMessage(String role, String text) {
        this(role, text, null);
    }

    public ChatMessage(String role, String text, String base64Image) {
        this.role = role;
        this.text = text;
        this.base64Image = base64Image;
        this.timestamp = System.currentTimeMillis();
    }

    public String getRole() {
        return role;
    }

    public String getText() {
        return text;
    }

    public String getBase64Image() {
        return base64Image;
    }

    public boolean hasImage() {
        return base64Image != null && !base64Image.isEmpty();
    }

    public boolean isUser() {
        return ROLE_USER.equals(role);
    }

    String getPromptText() {
        if (text != null && !text.isEmpty()) return text;
        return hasImage() ? "Przeanalizuj to zdjęcie." : "";
    }

    static int contextStart(List<ChatMessage> history) {
        int start = Math.max(0, history.size() - 10);
        while (start < history.size() && !history.get(start).isUser()) {
            start++;
        }
        return start;
    }

    static int latestImageIndex(List<ChatMessage> history, int start) {
        for (int i = history.size() - 1; i >= start; i--) {
            if (history.get(i).hasImage()) return i;
        }
        return -1;
    }
}
