package com.antigravity.geminiwear;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

final class ApiHttp {
    record Response(int code, String body) {
        boolean isSuccessful() {
            return code >= 200 && code < 300;
        }
    }

    static Response request(URL url, Map<String, String> headers, JSONObject payload, int readTimeout)
            throws IOException {
        return request(url, headers, payload, readTimeout, 1_000_000);
    }

    static Response request(URL url, Map<String, String> headers, JSONObject payload, int readTimeout,
                            int maxResponseChars) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(readTimeout);
            conn.setRequestProperty("Accept", "application/json");
            headers.forEach(conn::setRequestProperty);
            if (payload != null) {
                byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(bytes);
                }
            }

            int code = conn.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            if (stream == null) return new Response(code, "");

            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                StringBuilder body = new StringBuilder();
                char[] buffer = new char[4096];
                int count;
                while ((count = reader.read(buffer)) != -1) {
                    body.append(buffer, 0, count);
                    if (body.length() > maxResponseChars) throw new IOException("Odpowiedź API jest za duża.");
                }
                return new Response(code, body.toString());
            }
        } finally {
            conn.disconnect();
        }
    }
}
