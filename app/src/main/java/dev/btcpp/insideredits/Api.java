package dev.btcpp.insideredits;

import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class Api {
    interface Transport {
        JSONObject request(String url, String token, String body, boolean form, String version) throws Exception;
        default JSONObject request(String url, String token, String body, boolean form) throws Exception {
            return request(url, token, body, form, null);
        }
    }

    static String origin(String value) throws Exception {
        URI uri = new URI(value.trim());
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
            || uri.getQuery() != null || uri.getFragment() != null
            || !(uri.getPath().isEmpty() || uri.getPath().equals("/"))) {
            throw new Exception("Enter an HTTPS origin, such as " + Insider.DEFAULT_ORIGIN);
        }
        return "https://" + uri.getRawAuthority();
    }

    static class HttpError extends Exception {
        final int status;
        final String oauthError;

        HttpError(int status, boolean form) {
            this(status, form, "");
        }

        HttpError(int status, boolean form, String oauthError) {
            super(message(status, form));
            this.status = status;
            this.oauthError = oauthError;
        }

        private static String message(int status, boolean form) {
            if (form && (status == 400 || status == 401 || status == 403))
                return "bitcoin++ could not authorize this session. Sign in again.";
            switch (status) {
                case 401: return "The token expired or was revoked. Sign in again to reconnect. Your notes are safe.";
                case 403: return "Use an Insider reporter or editor account with insider:read and insider:review permissions.";
                case 404: return "Insider could not find this draft or endpoint. Check the server and refresh drafts.";
                case 409: case 412: case 428: return Insider.STALE;
                case 413: return "This suggestion is too large for Insider.";
                case 422: return "Insider could not accept this review. Check your quotes and suggested text.";
                case 429: return "Too many requests. Please wait before trying again.";
                case 503: return "Insider is temporarily unavailable. Your offline work is safe.";
                default: return "Server returned HTTP " + status + ". Your local notes are safe.";
            }
        }
    }

    static String method(String url, String body, String version) {
        if (body == null) return "GET";
        // The workflow transition is a conditional POST. Only content saves use PATCH.
        return version != null && !url.matches(".*/publications/[^/]+/review") ? "PATCH" : "POST";
    }

    static JSONObject request(String url, String token, String body, boolean form, String version) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        connection.setRequestProperty("Accept", "application/json");
        if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
        try {
            if (body != null) {
                byte[] payload = body.getBytes(StandardCharsets.UTF_8);
                connection.setRequestMethod(method(url, body, version));
                if (version != null) connection.setRequestProperty("If-Match", "\"" + version + "\"");
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(payload.length);
                connection.setRequestProperty("Content-Type", form ? "application/x-www-form-urlencoded" : "application/json");
                try (var out = connection.getOutputStream()) { out.write(payload); }
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                String code = "";
                // Device polling reports pending, slow_down and terminal decisions via HTTP 400.
                if (form && status == 400) {
                    try (InputStream in = connection.getErrorStream()) {
                        if (in != null) code = readJson(in, 8192).optString("error");
                    } catch (Exception ignored) { /* Preserve the original HTTP failure. */ }
                }
                throw new HttpError(status, form, code);
            }
            String type = connection.getContentType();
            if (type == null || !"application/json".equalsIgnoreCase(type.split(";", 2)[0].trim()))
                throw new Exception("Expected JSON. Check the Insider and bitcoin++ server addresses.");
            try (InputStream in = connection.getInputStream()) { return readJson(in, 8 * 1024 * 1024); }
        } finally { connection.disconnect(); }
    }

    private static JSONObject readJson(InputStream in, int limit) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (bytes.size() + n > limit) throw new Exception("Server response exceeds the size limit.");
            bytes.write(buffer, 0, n);
        }
        return new JSONObject(bytes.toString("UTF-8"));
    }

    private Api() {}
}
