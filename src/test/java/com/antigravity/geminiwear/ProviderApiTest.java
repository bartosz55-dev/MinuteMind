package com.antigravity.geminiwear;

import com.sun.net.httpserver.HttpServer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class ProviderApiTest {
    public static void main(String[] args) throws Exception {
        List<ChatMessage> history = List.of(
                new ChatMessage(ChatMessage.ROLE_USER, "", "older"),
                new ChatMessage(ChatMessage.ROLE_MODEL, "Pierwsza odpowiedź"),
                new ChatMessage(ChatMessage.ROLE_USER, "", "latest"));

        for (AiProvider provider : List.of(AiProvider.OPENAI, AiProvider.OPENROUTER, AiProvider.CUSTOM)) {
            JSONObject body = ProviderApiClient.requestBody(provider, "test-model", history);
            JSONArray messages = body.getJSONArray("messages");
            check("test-model".equals(body.getString("model")), "selected model");
            check("system".equals(messages.getJSONObject(0).getString("role")), "system prompt");
            check(messages.getJSONObject(1).get("content") instanceof String, "older image omitted");
            check("assistant".equals(messages.getJSONObject(2).getString("role")), "assistant role");
            JSONArray parts = messages.getJSONObject(3).getJSONArray("content");
            check("data:image/jpeg;base64,latest".equals(
                    parts.getJSONObject(0).getJSONObject("image_url").getString("url")), "inline JPEG");
            check(!parts.getJSONObject(1).getString("text").isEmpty(), "image-only prompt");
            String limitName = provider == AiProvider.CUSTOM ? "max_tokens" : "max_completion_tokens";
            check(body.getInt(limitName) == 4096, "output cap");
            check("Bearer dummy".equals(ProviderApiClient.headers(provider, "dummy").get("Authorization")),
                    "bearer key");
        }
        check(ProviderApiClient.headers(AiProvider.CUSTOM, "").isEmpty(), "optional custom key");
        check("OK".equals(ProviderApiClient.responseText(AiProvider.OPENROUTER, new JSONObject(
                "{\"choices\":[{\"message\":{\"content\":\"OK\",\"reasoning\":\"hidden\"}}]}"))),
                "chat completion");
        check("".equals(ProviderApiClient.responseText(AiProvider.OPENAI, new JSONObject(
                "{\"choices\":[{\"message\":{\"content\":null}}]}"))), "null response");

        JSONObject claude = ProviderApiClient.requestBody(AiProvider.ANTHROPIC, "claude-test", history);
        check(!claude.getString("system").isEmpty(), "Claude top-level prompt");
        check(claude.getInt("max_tokens") == 4096, "Claude output cap");
        JSONObject image = claude.getJSONArray("messages").getJSONObject(2)
                .getJSONArray("content").getJSONObject(0).getJSONObject("source");
        check("base64".equals(image.getString("type")) && "image/jpeg".equals(image.getString("media_type"))
                && "latest".equals(image.getString("data")), "Claude base64 block");
        check("dummy".equals(ProviderApiClient.headers(AiProvider.ANTHROPIC, "dummy").get("x-api-key")),
                "Claude API key");
        check("2023-06-01".equals(ProviderApiClient.headers(AiProvider.ANTHROPIC, "dummy").get("anthropic-version")),
                "Claude API version");
        check("Dwa zdania".equals(ProviderApiClient.responseText(AiProvider.ANTHROPIC, new JSONObject(
                "{\"content\":[{\"type\":\"thinking\",\"thinking\":\"hidden\"},"
                        + "{\"type\":\"text\",\"text\":\"Dwa\"},{\"type\":\"text\",\"text\":\" zdania\"}]}"))),
                "Claude text blocks");

        List<ChatMessage> longHistory = new ArrayList<>();
        longHistory.add(new ChatMessage(ChatMessage.ROLE_USER, "old user"));
        longHistory.add(new ChatMessage(ChatMessage.ROLE_MODEL, "old assistant"));
        for (int i = 0; i < 9; i++) {
            longHistory.add(new ChatMessage(ChatMessage.ROLE_USER, "question " + i));
        }
        JSONArray claudeTail = ProviderApiClient.requestBody(AiProvider.ANTHROPIC, "test", longHistory)
                .getJSONArray("messages");
        check(claudeTail.length() == 9 && "user".equals(claudeTail.getJSONObject(0).getString("role")),
                "history window starts with a user message");

        check("https://example.com/v1/chat/completions".equals(
                AiProvider.normalizeCustomEndpoint("https://example.com/v1/")), "base endpoint");
        check("https://example.com:8443/chat/completions".equals(
                AiProvider.normalizeCustomEndpoint("https://example.com:8443/chat/completions")), "full endpoint");
        for (String invalid : List.of("http://example.com", "https://user@example.com", "https://example.com?q=x",
                "https://example.com#fragment", "https://example.com:65536/v1", "https:/missing-host", "invalid")) {
            try {
                AiProvider.normalizeCustomEndpoint(invalid);
                throw new AssertionError("accepted invalid endpoint: " + invalid);
            } catch (IllegalArgumentException expected) {
                // Invalid input is rejected before storing credentials.
            }
        }

        check("https://api.openai.com/v1/chat/completions".equals(AiProvider.OPENAI.endpoint("")), "OpenAI URL");
        check("https://openrouter.ai/api/v1/chat/completions".equals(AiProvider.OPENROUTER.endpoint("")), "OpenRouter URL");
        check("https://api.anthropic.com/v1/messages".equals(AiProvider.ANTHROPIC.endpoint("")), "Anthropic URL");

        testRouting(history);
        testInstructions(history);
        testThinkingEffort(history);
        check(ProviderApiClient.describeOpenRouterKey(new ApiHttp.Response(401, ""))
                .contains("Klucz odrzucony (401)"), "invalid OpenRouter key");
        check(ProviderApiClient.describeOpenRouterKey(new ApiHttp.Response(200, "{\"data\":{\"limit_remaining\":null}}"))
                .contains("zaakceptował"), "valid key without custom spending cap");
        check(ProviderApiClient.describeOpenRouterKey(new ApiHttp.Response(200, "{\"data\":{\"limit_remaining\":0}}"))
                .contains("Wyczerpano"), "valid key with exhausted custom spending cap");
        check(ProviderApiClient.describeOpenRouterKey(new ApiHttp.Response(200, "{\"data\":{\"is_management_key\":true}}"))
                .contains("klucz zarządzania"), "management key should not be used for chat");
        testTransport(history);
        System.out.println("Provider API tests passed.");
    }

    private static void testInstructions(List<ChatMessage> history) throws Exception {
        InstructionProfile profile = InstructionProfile.parse("""
                {"agents":"Zasada ogólna","skills":[
                  {"name":"Mój skill","markdown":"Ulubiona instrukcja","favorite":true},
                  {"name":"Archiwum","markdown":"Wyłączona instrukcja","favorite":false}
                ]}
                """);
        for (AiProvider provider : List.of(AiProvider.OPENAI, AiProvider.OPENROUTER,
                AiProvider.ANTHROPIC, AiProvider.CUSTOM)) {
            JSONObject request = ProviderApiClient.requestBody(provider, "test-model", history,
                    OpenRouterRouting.AUTO, profile);
            String prompt = provider == AiProvider.ANTHROPIC ? request.getString("system")
                    : request.getJSONArray("messages").getJSONObject(0).getString("content");
            check(prompt.contains("Zasada ogólna") && prompt.contains("Mój skill")
                    && prompt.contains("Ulubiona instrukcja") && !prompt.contains("Wyłączona instrukcja"),
                    "only AGENTS.md and favorites accompany " + provider);
        }
        try {
            InstructionProfile.parse(new JSONObject().put("agents", "a".repeat(16001))
                    .put("skills", new JSONArray()).toString());
            throw new AssertionError("Oversized Markdown accepted");
        } catch (IllegalArgumentException expected) {
            // Profile is rejected before storing any data.
        }
    }

    private static void testThinkingEffort(List<ChatMessage> history) throws Exception {
        for (AiProvider provider : List.of(AiProvider.OPENAI, AiProvider.OPENROUTER,
                AiProvider.ANTHROPIC, AiProvider.CUSTOM)) {
            JSONObject defaults = ProviderApiClient.requestBody(provider, provider.defaultModel, history);
            check(!defaults.has("thinking") && !defaults.has("reasoning_effort") && !defaults.has("reasoning"),
                    "default leaves thinking to " + provider);
        }
        JSONObject router = ProviderApiClient.requestBody(AiProvider.OPENROUTER, "deepseek/model", history,
                new OpenRouterRouting(OpenRouterRouting.Mode.ENDPOINT, "cohere/fp8"),
                InstructionProfile.EMPTY, ThinkingEffort.HIGH);
        check("high".equals(router.getJSONObject("reasoning").getString("effort"))
                && "cohere/fp8".equals(router.getJSONObject("provider").getJSONArray("only").getString(0)),
                "OpenRouter reasoning coexists with provider routing");

        for (AiProvider provider : List.of(AiProvider.OPENAI, AiProvider.CUSTOM)) {
            JSONObject compatible = ProviderApiClient.requestBody(provider, "test-model", history,
                    OpenRouterRouting.AUTO, InstructionProfile.EMPTY, ThinkingEffort.LOW);
            check("low".equals(compatible.getString("reasoning_effort")), "Chat Completions effort for " + provider);
        }
        JSONObject legacy = ProviderApiClient.requestBody(AiProvider.ANTHROPIC, "claude-haiku-4-5-20251001", history,
                OpenRouterRouting.AUTO, InstructionProfile.EMPTY, ThinkingEffort.EXTENDED);
        JSONObject thinking = legacy.getJSONObject("thinking");
        check("enabled".equals(thinking.getString("type")) && thinking.getInt("budget_tokens") == 16384
                && legacy.getInt("max_tokens") > thinking.getInt("budget_tokens"), "Claude manual budget");

        JSONObject adaptive = ProviderApiClient.requestBody(AiProvider.ANTHROPIC, "claude-opus-4-6", history,
                OpenRouterRouting.AUTO, InstructionProfile.EMPTY, ThinkingEffort.MEDIUM);
        check("adaptive".equals(adaptive.getJSONObject("thinking").getString("type"))
                && "medium".equals(adaptive.getJSONObject("output_config").getString("effort")), "Claude adaptive effort");

        JSONObject off = ProviderApiClient.requestBody(AiProvider.ANTHROPIC, "claude-sonnet-5-5", history,
                OpenRouterRouting.AUTO, InstructionProfile.EMPTY, ThinkingEffort.OFF);
        check("between_tools".equals(off.getJSONObject("thinking").getString("type")), "Sonnet 5.5 without up-front thinking");
        check(ProviderApiClient.errorMessage(AiProvider.OPENAI, 400, "unknown reasoning_effort", ThinkingEffort.HIGH)
                .contains("API odrzuciło poziom myślenia"), "unsupported effort error suggests an alternative");
    }

    private static void testRouting(List<ChatMessage> history) throws Exception {
        String model = "deepseek/deepseek-v4.1-flash-1017";
        JSONObject automatic = ProviderApiClient.requestBody(AiProvider.OPENROUTER, model + ":nitro", history);
        check(!automatic.has("provider") && automatic.getString("model").endsWith(":nitro"),
                "automatic routing uses the model ID as entered");
        for (OpenRouterRouting.Mode mode : List.of(OpenRouterRouting.Mode.THROUGHPUT,
                OpenRouterRouting.Mode.LATENCY, OpenRouterRouting.Mode.PRICE)) {
            JSONObject request = ProviderApiClient.requestBody(AiProvider.OPENROUTER, model + ":floor",
                    history, new OpenRouterRouting(mode, ""));
            check(mode.sort.equals(request.getJSONObject("provider").getString("sort"))
                    && model.equals(request.getString("model")), "explicit sort overrides model suffix");
        }
        OpenRouterRouting endpoint = new OpenRouterRouting(OpenRouterRouting.Mode.ENDPOINT, "cohere/fp8");
        JSONObject preferences = ProviderApiClient.requestBody(AiProvider.OPENROUTER, model, history, endpoint)
                .getJSONObject("provider");
        check("cohere/fp8".equals(preferences.getJSONArray("only").getString(0))
                && !preferences.getBoolean("allow_fallbacks"), "pin only the selected endpoint");
        check(!ProviderApiClient.requestBody(AiProvider.OPENAI, "gpt-5.4-mini", history, endpoint)
                .has("provider"), "routing never reaches other vendors");
        check(OpenRouterRouting.validEndpoint("baseten/fp4/us/priority")
                && !OpenRouterRouting.validEndpoint("https://cohere/fp8")
                && !OpenRouterRouting.validEndpoint("cohere/"), "provider slug validation");
    }

    private static void testTransport(List<ChatMessage> history) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger redirectedRequests = new AtomicInteger();
        server.createContext("/chat/completions", exchange -> {
            try (exchange) {
                boolean valid = "POST".equals(exchange.getRequestMethod())
                        && "Bearer dummy".equals(exchange.getRequestHeaders().getFirst("Authorization"));
                JSONObject body = new JSONObject(new String(exchange.getRequestBody().readAllBytes(),
                        StandardCharsets.UTF_8));
                valid &= "test-model".equals(body.getString("model"));
                byte[] reply = "{\"choices\":[{\"message\":{\"content\":\"Zażółć\"}}]}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(valid ? 200 : 400, reply.length);
                exchange.getResponseBody().write(reply);
            }
        });
        server.createContext("/redirect", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().add("Location", "/unexpected");
                exchange.sendResponseHeaders(307, -1);
            }
        });
        server.createContext("/unexpected", exchange -> {
            try (exchange) {
                redirectedRequests.incrementAndGet();
                exchange.sendResponseHeaders(200, -1);
            }
        });

        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            JSONObject payload = ProviderApiClient.requestBody(AiProvider.OPENAI, "test-model", history);
            var headers = ProviderApiClient.headers(AiProvider.OPENAI, "dummy");
            ApiHttp.Response response = ApiHttp.request(URI.create(base + "/chat/completions").toURL(),
                    headers, payload, 2000);
            check(response.isSuccessful(), "POST sends the selected model and bearer header");
            check("Zażółć".equals(ProviderApiClient.responseText(AiProvider.OPENAI,
                    new JSONObject(response.body()))), "UTF-8 response");

            ApiHttp.Response redirect = ApiHttp.request(URI.create(base + "/redirect").toURL(),
                    headers, payload, 2000);
            check(redirect.code() == 307 && redirectedRequests.get() == 0, "credentials never follow redirects");
        } finally {
            server.stop(0);
        }
    }

    private static void check(boolean condition, String scenario) {
        if (!condition) throw new AssertionError(scenario);
    }
}
