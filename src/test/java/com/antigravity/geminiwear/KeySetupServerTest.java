package com.antigravity.geminiwear;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

public final class KeySetupServerTest {
    public static void main(String[] args) throws Exception {
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true");
        char[] password = "test-password".toCharArray();
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(Path.of(args[0]))) {
            keys.load(input, password);
        }
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keys, password);
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(keys);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(managers.getKeyManagers(), trust.getTrustManagers(), null);

        byte[] form = Files.readAllBytes(Path.of("src/main/assets/key_setup.html"));
        try (KeySetupServer server = new KeySetupServer(tls, InetAddress.getByName("127.0.0.1"),
                form, key -> key.matches("[!-~]+"))) {
            FutureTask<String> result = new FutureTask<>(server::receive);
            new Thread(result).start();
            String url = server.url();

            HttpsURLConnection get = request(tls, url, null, null);
            try {
                check(get.getResponseCode() == 200, "form served over TLS");
                check("no-store".equals(get.getHeaderField("Cache-Control")), "page is not cached");
                try (var response = get.getInputStream()) {
                    String html = new String(response.readAllBytes(), StandardCharsets.UTF_8);
                    check(html.contains("method=\"post\"") && !html.contains(server.code()), "code only on watch");
                }
            } finally {
                get.disconnect();
            }
            String wrongCode = server.code().equals("00000000") ? "11111111" : "00000000";
            check(status(tls, url, url, "code=" + wrongCode + "&key=unused") == 403, "wrong code rejected");
            check(status(tls, url, "https://example.test", "code=" + server.code() + "&key=unused") == 400,
                    "cross-origin submit rejected");
            check(status(tls, url, url, "code=" + server.code() + "&key=invalid+key") == 400, "invalid key rejected");
            check(!result.isDone(), "invalid submissions don't set the key");
            check(status(tls, url, url, "code=" + server.code() + "&key=dummy%2Btest") == 200, "valid submission");
            check("dummy+test".equals(result.get(2, TimeUnit.SECONDS)), "key received exactly once");
            try {
                status(tls, url, url, "code=" + server.code() + "&key=replay");
                throw new AssertionError("Session stayed open after successful submission.");
            } catch (IOException expected) {
                // Successful submission closes the listener.
            }
        }
        try (KeySetupServer server = new KeySetupServer(tls, InetAddress.getByName("127.0.0.1"),
                form, key -> key.matches("[!-~]+"), new byte[]{' '}, key -> {
                    check("demo".equals(key), "catalog uses submitted key");
                    return "[]".getBytes(StandardCharsets.UTF_8);
                })) {
            FutureTask<KeySetupServer.Setup> result = new FutureTask<>(server::receiveSetup);
            new Thread(result).start();
            String url = server.url();
            String wrongCode = server.code().equals("00000000") ? "11111111" : "00000000";
            check(status(tls, url + "/models.js", null, null) == 200, "search script served");
            check(status(tls, url + "/models", url, "code=" + wrongCode + "&key=unused") == 403,
                    "catalog requires the pairing code");
            String codeField = "code=" + server.code();
            check(status(tls, url + "/models", url, codeField + "&key=demo") == 200, "catalog loaded");
            check(!result.isDone(), "catalog lookup leaves setup open");
            check(status(tls, url, url, codeField + "&apply=1&favorites=") == 400,
                    "automatic apply requires a model");
            check(status(tls, url, url, codeField + "&model=demo%2Ffast&favorites=demo%2Ffast%0Ademo%2Fslow&apply=1") == 200,
                    "model and favorites can be submitted without replacing the key");
            KeySetupServer.Setup setup = result.get(2, TimeUnit.SECONDS);
            check(setup.key().isEmpty() && setup.model().equals("demo/fast")
                    && setup.favorites().equals("demo/fast\ndemo/slow") && setup.apply(),
                    "model preferences reach the watch");
        }
        var stored = new java.util.concurrent.atomic.AtomicReference<>("{\"agents\":\"\"}");
        var editor = new KeySetupServer.InstructionEditor(
                () -> stored.get().getBytes(StandardCharsets.UTF_8), profile -> {
                    stored.set(profile);
                    return true;
                });
        try (KeySetupServer server = new KeySetupServer(tls, InetAddress.getByName("127.0.0.1"), form,
                key -> false, new byte[]{' '}, null, editor)) {
            var result = new FutureTask<>(server::receiveSetup);
            new Thread(result).start();
            String url = server.url();
            String wrongCode = server.code().equals("00000000") ? "11111111" : "00000000";
            check(status(tls, url + "/instructions", url, "code=" + wrongCode) == 403,
                    "instruction profile requires pairing code");
            String codeField = "code=" + server.code();
            check(status(tls, url + "/instructions", "https://example.test", codeField + "&profile=bad") == 400,
                    "instruction editing rejects cross-origin requests");
            check(status(tls, url + "/instructions", url, codeField) == 200, "authorized profile read");
            check(status(tls, url + "/instructions", url, codeField + "&profile=Za%C5%BC%C3%B3%C5%82%C4%87") == 204,
                    "UTF-8 profile stored through TLS");
            check(stored.get().equals("Zażółć") && !result.isDone(), "profile editor stays open");
        }
        System.out.println("Key setup HTTPS tests passed.");
    }

    private static int status(SSLContext tls, String url, String origin, String body) throws IOException {
        HttpsURLConnection connection = request(tls, url, origin, body);
        try {
            return connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }

    private static HttpsURLConnection request(SSLContext tls, String url, String origin, String body)
            throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) URI.create(url).toURL().openConnection();
        connection.setSSLSocketFactory(tls.getSocketFactory());
        connection.setConnectTimeout(2500);
        connection.setReadTimeout(2500);
        if (body != null) {
            byte[] data = body.getBytes(StandardCharsets.US_ASCII);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            connection.setRequestProperty("Origin", origin);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(data.length);
            try (var out = connection.getOutputStream()) {
                out.write(data);
            }
        }
        return connection;
    }

    private static void check(boolean condition, String scenario) {
        if (!condition) throw new AssertionError(scenario);
    }
}
