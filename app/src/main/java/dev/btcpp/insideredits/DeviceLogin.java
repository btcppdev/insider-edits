package dev.btcpp.insideredits;

import org.json.JSONObject;
import java.net.SocketTimeoutException;
import java.util.Base64;

/** One short-lived OAuth device authorization. Never save the device code to disk. */
final class DeviceLogin {
    static final String CLIENT = "btcpp_insider_edits";
    static final String GRANT = "urn:ietf:params:oauth:grant-type:device_code";
    static final String EXPIRED = "The pairing code expired. Start sign-in again for a new code.";
    final String userCode, verificationUri;
    final byte[] qr;
    final long expiresAt;
    private final String identity, insider, deviceCode;
    private final Api.Transport transport;
    private long interval;

    DeviceLogin(String identity, String insider, Api.Transport transport, long startTime) throws Exception {
        this.identity = Api.origin(identity);
        this.insider = Api.origin(insider);
        this.transport = transport;
        String form = "client_id=" + CLIENT + "&scope=" + Insider.enc(Insider.SCOPES);
        JSONObject response;
        try {
            response = transport.request(this.identity + "/oauth/device_authorization", "", form, true);
        } catch (Api.HttpError e) {
            if (e.status == 404 || e.status == 405 || e.status == 401 || e.oauthError.equals("unauthorized_client"))
                throw new Exception("Pairing is unavailable. Try again later.");
            throw e;
        }
        deviceCode = response.getString("device_code");
        userCode = response.getString("user_code");
        verificationUri = response.getString("verification_uri");
        long ttl = response.getLong("expires_in");
        long seconds = response.optLong("interval", 5);
        if (!verificationUri.equals(this.identity + "/device")
                || !userCode.matches("[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}")
                || !deviceCode.matches("[A-Za-z0-9_-]{43}")
                || ttl < 1 || ttl > 3600 || seconds < 1 || seconds > ttl)
            throw new Exception("Unexpected pairing response from bitcoin++.");
        expiresAt = startTime + ttl * 1000;
        interval = seconds * 1000;
        // bitcoin++ includes the QR image so the Supernote never sends the code
        // to a separate image service. Manual verification works without it.
        String complete = response.optString("verification_uri_complete");
        String png = response.optString("verification_qr_png");
        byte[] image = null;
        if (complete.equals(verificationUri + "?user_code=" + userCode) && !png.isEmpty() && png.length() <= 65536) {
            try { image = Base64.getDecoder().decode(png); }
            catch (IllegalArgumentException ignored) { /* Use the short code. */ }
        }
        qr = image;
    }

    long delay(long now) { return Math.min(interval, Math.max(0, expiresAt - now)); }

    // The UI schedules the next request only after this one returns. A null
    // result is the only signal to continue waiting.
    JSONObject poll(long now) throws Exception {
        if (now >= expiresAt) throw new Exception(EXPIRED);
        String form = "client_id=" + CLIENT + "&grant_type=" + Insider.enc(GRANT)
                + "&device_code=" + Insider.enc(deviceCode);
        JSONObject tokens;
        try {
            tokens = transport.request(identity + "/oauth/token", "", form, true);
        } catch (SocketTimeoutException timeout) {
            interval = Math.min(interval * 2, 3600000L);
            return null;
        } catch (Api.HttpError e) {
            switch (e.oauthError) {
                case "authorization_pending": return null;
                case "slow_down": interval += 5000; return null;
                case "access_denied": throw new Exception("Sign-in was declined. No account was connected.");
                case "expired_token": throw new Exception(EXPIRED);
                case "invalid_grant": throw new Exception("This code is no longer valid. Start sign-in again.");
                default: throw e;
            }
        }
        JSONObject session = new JSONObject().put("identity", identity).put("insider", insider)
                .put("client", CLIENT).put("login_method", "device");
        Insider.storeTokens(session, tokens);
        return session;
    }
}
