package com.antigravity.geminiwear;

import java.net.URI;
import java.net.URISyntaxException;

enum AiProvider {
    GEMINI("Google Gemini", "", ""),
    OPENROUTER("OpenRouter", "openai/gpt-5.4-mini", "https://openrouter.ai/api/v1/chat/completions"),
    OPENAI("OpenAI", "gpt-5.4-mini", "https://api.openai.com/v1/chat/completions"),
    ANTHROPIC("Anthropic (Claude)", "claude-haiku-4-5", "https://api.anthropic.com/v1/messages"),
    CUSTOM("Własny (OpenAI)", "", "");

    private static final String CHAT_PATH = "/chat/completions";

    final String label;
    final String defaultModel;
    private final String url;

    AiProvider(String label, String defaultModel, String url) {
        this.label = label;
        this.defaultModel = defaultModel;
        this.url = url;
    }

    String endpoint(String customEndpoint) {
        return this == CUSTOM ? normalizeCustomEndpoint(customEndpoint) : url;
    }

    static String normalizeCustomEndpoint(String value) {
        try {
            URI uri = new URI(value.trim()).normalize();
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getPort() <= 65535 && uri.getPort() != 0 && uri.getUserInfo() == null
                    && uri.getRawQuery() == null && uri.getRawFragment() == null) {
                String endpoint = uri.toASCIIString().replaceFirst("/+$", "");
                return endpoint.endsWith(CHAT_PATH) ? endpoint : endpoint + CHAT_PATH;
            }
        } catch (URISyntaxException ignored) {
            // Handled together with the other invalid endpoint forms.
        }
        throw new IllegalArgumentException("Podaj poprawny adres HTTPS bez loginu, parametrów i fragmentu.");
    }
}
