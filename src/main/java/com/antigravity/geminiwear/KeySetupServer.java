package com.antigravity.geminiwear;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.Function;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

final class KeySetupServer implements AutoCloseable {
    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_KEY_LENGTH = 1024;
    private static final int MAX_FORM_BYTES = 32768;
    private static final int MAX_INSTRUCTION_FORM_BYTES = 640_000;
    private static final int MAX_HEADERS = 64;

    private final SSLServerSocket server;
    private final String authority;
    private final String code;
    private final byte[] form;
    private final Predicate<String> validKey;
    private final byte[] script;
    private final Function<String, byte[]> catalog;
    private final InstructionEditor instructionEditor;

    record InstructionEditor(Supplier<byte[]> read, Predicate<String> save) {}

    record Setup(String key, String model, String favorites, boolean apply) {}
    private SSLSocket client;
    private int rejectedCodes;

    KeySetupServer(SSLContext tls, InetAddress address, byte[] form, Predicate<String> validKey)
            throws IOException {
        this(tls, address, form, validKey, null, null);
    }

    KeySetupServer(SSLContext tls, InetAddress address, byte[] form, Predicate<String> validKey,
                   byte[] script, Function<String, byte[]> catalog) throws IOException {
        this(tls, address, form, validKey, script, catalog, null);
    }

    KeySetupServer(SSLContext tls, InetAddress address, byte[] form, Predicate<String> validKey,
                   byte[] script, Function<String, byte[]> catalog, InstructionEditor instructionEditor)
            throws IOException {
        this.instructionEditor = instructionEditor;
        this.script = script;
        this.catalog = catalog;
        this.form = form;
        this.validKey = validKey;
        code = String.format(Locale.ROOT, "%08d", new SecureRandom().nextInt(100_000_000));
        server = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket(0, 4, address);
        server.setEnabledProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
        authority = address.getHostAddress() + ":" + server.getLocalPort();
    }

    String url() {
        return "https://" + authority;
    }

    String code() {
        return code;
    }

    // A valid submission is returned once. The caller expires the session by closing the socket.
    String receive() throws IOException {
        Setup setup = receiveSetup();
        return setup == null ? null : setup.key();
    }

    Setup receiveSetup() throws IOException {
        try {
            while (rejectedCodes < MAX_ATTEMPTS) {
                try (SSLSocket connection = (SSLSocket) server.accept()) {
                    synchronized (this) {
                        if (server.isClosed()) return null;
                        client = connection;
                    }
                    try {
                        connection.setSoTimeout(3500);
                        Setup setup = handle(connection);
                        if (setup != null) return setup;
                    } catch (IOException ignored) {
                        // Browsers can drop speculative connections or reject the local certificate.
                    }
                } finally {
                    synchronized (this) {
                        client = null;
                    }
                }
            }
            return null;
        } finally {
            close();
        }
    }

    private Setup handle(SSLSocket socket) throws IOException {
        InputStream input = new BufferedInputStream(socket.getInputStream());
        OutputStream output = socket.getOutputStream();
        try {
            String[] request = readLine(input).split(" ", -1);
            if (request.length != 3 || !request[2].equals("HTTP/1.1")) throw new BadRequest();
            Map<String, String> headers = readHeaders(input);
            if (!authority.equals(headers.get("host"))) throw new BadRequest();
            String method = request[0];
            String path = request[1];
            if ("/".equals(path) && "GET".equals(method)) {
                respond(output, "200 OK", form);
            } else if (("/models.js".equals(path) && catalog != null
                    || "/instructions.js".equals(path) && instructionEditor != null) && "GET".equals(method) && script != null) {
                respond(output, "200 OK", "application/javascript", script);
            } else if ("POST".equals(method) && (("/".equals(path) && instructionEditor == null)
                    || ("/models".equals(path) && catalog != null)
                    || ("/instructions".equals(path) && instructionEditor != null))) {
                return acceptForm(input, output, headers, path);
            } else if ("/".equals(path)) {
                respond(output, "405 Method Not Allowed", new byte[0]);
            } else {
                respond(output, "404 Not Found", new byte[0]);
            }
        } catch (BadRequest | IllegalArgumentException e) {
            respond(output, "400 Bad Request", message("Nieprawidłowy formularz. Otwórz ponownie adres z zegarka."));
        }
        return null;
    }

    private Setup acceptForm(InputStream input, OutputStream output, Map<String, String> headers,
                             String path)
            throws IOException, BadRequest {
        String origin = headers.get("origin");
        String mediaType = headers.getOrDefault("content-type", "").split(";", 2)[0].trim();
        if ((origin != null && !url().equals(origin)) || headers.containsKey("transfer-encoding")
                || !"application/x-www-form-urlencoded".equalsIgnoreCase(mediaType)) throw new BadRequest();
        String length = headers.getOrDefault("content-length", "");
        if (!length.matches("[0-9]{1,6}")) throw new BadRequest();
        int size = Integer.parseInt(length);
        boolean editInstructions = "/instructions".equals(path);
        int limit = editInstructions ? MAX_INSTRUCTION_FORM_BYTES : MAX_FORM_BYTES;
        if (size < 1 || size > limit) throw new BadRequest();
        byte[] body = new byte[size];
        int offset = 0;
        while (offset < size) {
            int read = input.read(body, offset, size - offset);
            if (read < 0) throw new BadRequest();
            offset += read;
        }
        Map<String, String> fields = new HashMap<>();
        for (String field : new String(body, StandardCharsets.US_ASCII).split("&", -1)) {
            String[] parts = field.split("=", 2);
            if (parts.length != 2 || fields.put(parts[0], URLDecoder.decode(parts[1], "UTF-8")) != null) {
                throw new BadRequest();
            }
        }
        if (!code.equals(fields.get("code"))) {
            rejectedCodes++;
            String error = rejectedCodes < MAX_ATTEMPTS ? "Błędny kod. Wróć do formularza i wpisz kod z zegarka."
                    : "Za dużo prób. Otwórz nową stronę z ustawień zegarka.";
            respond(output, "403 Forbidden", message(error));
            return null;
        }
        if (editInstructions) {
            String profile = fields.get("profile");
            if (profile == null) {
                respond(output, "200 OK", "application/json", instructionEditor.read().get());
            } else if (instructionEditor.save().test(profile)) {
                respond(output, "204 No Content", "application/json", new byte[0]);
            } else {
                respond(output, "500 Internal Server Error", "application/json", new byte[0]);
            }
            return null;
        }
        String key = fields.getOrDefault("key", "").trim();
        if (key.length() > MAX_KEY_LENGTH || (!key.isEmpty() && !validKey.test(key))) throw new BadRequest();
        if ("/models".equals(path)) {
            respond(output, "200 OK", "application/json", catalog.apply(key));
            return null;
        }
        String model = fields.getOrDefault("model", "");
        String favorites = fields.get("favorites");
        boolean apply = "1".equals(fields.get("apply"));
        if (catalog == null && (key.isEmpty() || fields.size() != 2)) throw new BadRequest();
        if ((!model.isEmpty() && !validModel(model)) || !validFavorites(favorites)
                || (apply && model.isEmpty()) || (key.isEmpty() && model.isEmpty() && favorites == null)) {
            throw new BadRequest();
        }
        try {
            respond(output, "200 OK", message(catalog == null ? "Klucz odebrany. Na zegarku wybierz Zapisz i użyj."
                    : apply ? "Przesłano ustawienia modelu."
                    : "Przesłano dane. Na zegarku wybierz Zapisz i użyj."));
        } catch (IOException ignored) {
            // The complete key was received even if the browser closed before the confirmation.
        }
        return new Setup(key, model, favorites, apply);
    }

    static boolean validModel(String id) {
        return id.matches("[a-zA-Z0-9][a-zA-Z0-9_./:+@~-]{0,199}");
    }

    private static boolean validFavorites(String favorites) {
        if (favorites == null || favorites.isEmpty()) return true;
        String[] ids = favorites.split("\n", -1);
        if (ids.length > 40) return false;
        for (String id : ids) if (!validModel(id)) return false;
        return true;
    }

    private static Map<String, String> readHeaders(InputStream input) throws IOException, BadRequest {
        Map<String, String> headers = new HashMap<>();
        for (int i = 0; i < MAX_HEADERS; i++) {
            String line = readLine(input);
            if (line.isEmpty()) return headers;
            int separator = line.indexOf(':');
            if (separator <= 0) throw new BadRequest();
            String name = line.substring(0, separator).toLowerCase(Locale.ROOT);
            if (!name.matches("[a-z0-9-]+")) throw new BadRequest();
            String old = headers.put(name, line.substring(separator + 1).trim());
            if (old != null && (name.equals("host") || name.equals("content-length") || name.equals("origin")
                    || name.equals("content-type") || name.equals("transfer-encoding"))) throw new BadRequest();
        }
        throw new BadRequest();
    }

    private static String readLine(InputStream input) throws IOException, BadRequest {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < 2048; i++) {
            int next = input.read();
            if (next == '\r' && input.read() == '\n') return line.toString();
            if (next < 32 || next > 126) throw new BadRequest();
            line.append((char) next);
        }
        throw new BadRequest();
    }

    private static byte[] message(String text) {
        return ("<!doctype html><html lang=\"pl\"><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>MinuteMind</title><main><p>" + text + "</p></main></html>")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static void respond(OutputStream output, String status, byte[] body) throws IOException {
        respond(output, status, "text/html", body);
    }

    private static void respond(OutputStream output, String status, String mediaType, byte[] body) throws IOException {
        String headers = "HTTP/1.1 " + status + "\r\nConnection: close\r\n"
                + "Content-Type: " + mediaType + "; charset=utf-8\r\nContent-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\nReferrer-Policy: same-origin\r\nX-Content-Type-Options: nosniff\r\n"
                + "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'self'; connect-src 'self'; "
                + "form-action 'self'; frame-ancestors 'none'; base-uri 'none'\r\n\r\n";
        output.write(headers.getBytes(StandardCharsets.US_ASCII));
        output.write(body);
        output.flush();
    }

    @Override
    public synchronized void close() {
        try {
            server.close();
        } catch (IOException ignored) {}
        if (client != null) {
            try {
                client.close();
            } catch (IOException ignored) {}
        }
    }

    private static final class BadRequest extends Exception {
        private static final long serialVersionUID = 1L;
    }
}
