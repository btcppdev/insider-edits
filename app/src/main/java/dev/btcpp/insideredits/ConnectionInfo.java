package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/** Display only known connection details from the active session, even while offline. */
final class ConnectionInfo {
    static Map<String, String> details(JSONObject session, JSONObject cache) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Account", session.optString("name", "Unavailable"));
        if (!session.isNull("person")) fields.put("Insider account ID", session.optString("person"));
        fields.put("Sign-in method", method(session));
        long refresh = cache.optLong("drafts_refreshed_at");
        fields.put("Last draft refresh", refresh > 0 ? localTime(refresh) : "Not recorded");
        fields.put("Insider API", endpoint(session, "insider", "/api/v1"));
        if (!session.isNull("identity")) fields.put("Sign-in server", endpoint(session, "identity", ""));
        if (!session.isNull("client")) fields.put("Public client ID", session.optString("client"));
        JSONArray scopes = session.optJSONArray("scopes");
        if (scopes != null && scopes.length() > 0) {
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < scopes.length(); i++) {
                if (i > 0) names.append("  ·  ");
                names.append(scopes.optString(i));
            }
            fields.put("Permissions at sign-in", names.toString());
        } else if (!session.isNull("person")) {
            // Older sessions only saved the identity after verifying both permissions.
            fields.put("Verified at sign-in", "Read drafts and submit reviews");
        }
        long expiry = session.optLong("expires_at");
        if (expiry > 0) fields.put("Access token expiry", localTime(expiry)
                + (session.isNull("refresh_token") ? "" : "  ·  Renews on demand"));
        return fields;
    }

    private static String method(JSONObject session) {
        switch (session.optString("login_method")) {
            case "device": return "Phone or computer pairing";
            case "browser": return "Browser";
            default:
                if (session.has("client") || session.has("identity")) return "bitcoin++ (OAuth)";
                return session.has("token") ? "Personal API token" : "Unavailable";
        }
    }

    private static String endpoint(JSONObject session, String key, String path) {
        try { return Api.origin(session.getString(key)) + path; }
        catch (Exception invalid) { return "Unavailable"; }
    }

    private static String localTime(long millis) {
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(millis));
    }

    private ConnectionInfo() {}
}
