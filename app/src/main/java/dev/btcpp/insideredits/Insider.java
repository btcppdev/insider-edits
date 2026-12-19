package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Client for the existing bitcoin++ Insider editorial API. All paths stay on the selected origin. */
final class Insider {
    static final String DEFAULT_ORIGIN = "https://beta.btcpp.dev";
    static final String SCOPES = "insider:read insider:review insider:write offline_access";
    static final String STALE = "The article changed or is no longer a draft. Refresh drafts and review the new version. Your original notes remain available for export.";
    private static final String PUBLICATIONS = "/api/v1/publications";

    interface Save { void run() throws Exception; }

    private final Api.Transport http;
    private final String origin;
    private final JSONObject session;

    Insider(JSONObject session, Api.Transport http) throws Exception {
        this.session = session;
        this.http = http;
        origin = Api.origin(session.getString("insider"));
    }

    static String enc(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    static JSONObject exchange(JSONObject pending, String code, String redirect, Api.Transport http) throws Exception {
        String identity = Api.origin(pending.getString("identity"));
        String client = pending.getString("client");
        String form = "grant_type=authorization_code&code=" + enc(code) + "&client_id=" + enc(client)
                + "&redirect_uri=" + enc(redirect) + "&code_verifier=" + enc(pending.getString("verifier"));
        JSONObject tokens = http.request(identity + "/oauth/token", "", form, true);
        JSONObject credentials = new JSONObject().put("insider", pending.getString("insider"))
                .put("identity", identity).put("client", client).put("login_method", "browser");
        storeTokens(credentials, tokens);
        return credentials;
    }

    static void storeTokens(JSONObject credentials, JSONObject tokens) throws Exception {
        String access = tokens.getString("access_token");
        long expiry = System.currentTimeMillis() + tokens.getLong("expires_in") * 1000L;
        credentials.put("token", access).put("expires_at", expiry);
        if (!tokens.isNull("refresh_token")) credentials.put("refresh_token", tokens.getString("refresh_token"));
        else credentials.remove("refresh_token");
    }

    // Only new sign-ins reach this path. Do not send credentials to an HTML landing page.
    void connect() throws Exception {
        JSONObject index = http.request(origin + "/api/v1", "", null, false).getJSONObject("data");
        if (!"v1".equals(index.optString("version")) || !PUBLICATIONS.equals(index.optString("publications")))
            throw new Exception("This server does not advertise the Insider v1 publications API.");
        JSONObject me = data("/api/v1/me", null);
        Set<String> scopes = new HashSet<>();
        JSONArray granted = me.getJSONArray("scopes");
        for (int i = 0; i < granted.length(); i++) scopes.add(granted.getString(i));
        if (!scopes.contains("insider:read") || !scopes.contains("insider:review"))
            throw new Exception("Sign in with both insider:read and insider:review permissions.");
        String person = me.getString("id");
        if (person.isEmpty()) throw new Exception("Insider did not return an account ID.");
        session.put("account", Manuscript.digest(origin + "\n" + person))
                .put("person", person).put("name", me.getString("name")).put("scopes", granted);
    }

    private static final class InvalidSession extends Exception {
        InvalidSession() {
            super("Please sign in again to use the Insider v1 API. Your saved reviews are still available.");
        }
    }

    // Only offer reconnection when credentials are unusable. Connectivity and
    // publication permission failures must leave the signed-in workspace alone.
    static boolean needsSignIn(Exception failure) {
        if (failure instanceof InvalidSession) return true;
        if (!(failure instanceof Api.HttpError)) return false;
        Api.HttpError http = (Api.HttpError) failure;
        return http.status == 401 || (http.status == 400 && "invalid_grant".equals(http.oauthError));
    }

    void ready(String account, Save save) throws Exception {
        if (!session.has("person") || !account.equals(Manuscript.digest(origin + "\n" + session.getString("person"))))
            throw new InvalidSession();
        if (session.has("refresh_token") && session.getLong("expires_at") <= System.currentTimeMillis() + 60000) {
            String form = "grant_type=refresh_token&client_id=" + enc(session.getString("client"))
                    + "&refresh_token=" + enc(session.getString("refresh_token"));
            JSONObject tokens = http.request(Api.origin(session.getString("identity")) + "/oauth/token", "", form, true);
            storeTokens(session, tokens);
            save.run(); // bitcoin++ invalidates the previous refresh token on use.
        }
    }

    private JSONObject data(String path, JSONObject body) throws Exception {
        return http.request(origin + path, session.getString("token"), body == null ? null : body.toString(), false)
                .getJSONObject("data");
    }

    private static String articlePath(String id) throws Exception {
        if (!id.matches("[a-zA-Z0-9_-]+")) throw new Exception("Invalid publication ID.");
        return PUBLICATIONS + "/" + id;
    }

    private static boolean isDraft(JSONObject post) {
        String status = post.optString("status");
        return "article".equals(post.optString("kind")) && ("draft".equals(status) || "in_review".equals(status));
    }

    // Summaries omit Markdown. Fetch only changed snapshots and commit the new list as a unit.
    JSONArray drafts(JSONArray previous) throws Exception {
        Map<String, JSONObject> cache = new HashMap<>();
        for (int i = 0; i < previous.length(); i++) {
            JSONObject item = previous.getJSONObject(i);
            cache.put(item.getString("id"), item);
        }
        JSONArray result = new JSONArray();
        Set<String> pages = new HashSet<>(), seen = new HashSet<>();
        String path = PUBLICATIONS + "?kind=article&status=draft,in_review&limit=100";
        while (!path.isEmpty()) {
            if (!path.startsWith(PUBLICATIONS + "?") || path.contains("#") || !pages.add(path))
                throw new Exception("Insider returned an invalid pagination link.");
            JSONObject page = data(path, null);
            JSONArray items = page.getJSONArray("items");
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                if (!isDraft(item)) continue;
                String id = item.getString("id");
                if (!seen.add(id)) continue;
                JSONObject old = cache.get(id);
                String version = item.getString("updated_at");
                if (old != null && version.equals(old.optString("publication_version"))) {
                    // The byline or permissions can change independently of the text.
                    JSONObject upgraded = new JSONObject();
                    for (var keys = old.keys(); keys.hasNext();) {
                        String key = keys.next().toString();
                        upgraded.put(key, old.get(key));
                    }
                    if (!item.isNull("created_at")) upgraded.put("created_at", item.get("created_at"));
                    authorship(upgraded, item);
                    result.put(upgraded);
                    continue;
                }
                JSONObject post = data(articlePath(id), null);
                if (!id.equals(post.getString("id"))) throw new Exception("Insider returned the wrong article.");
                if (isDraft(post)) result.put(snapshot(post));
            }
            path = page.isNull("next") ? "" : page.getString("next");
        }
        return result;
    }

    static boolean canWrite(JSONObject session) {
        JSONArray scopes = session.optJSONArray("scopes");
        for (int i = 0; scopes != null && i < scopes.length(); i++)
            if ("insider:write".equals(scopes.optString(i))) return true;
        return false;
    }

    private void authorship(JSONObject draft, JSONObject post) throws Exception {
        StringBuilder byline = new StringBuilder();
        JSONArray authors = post.getJSONArray("authors");
        String person = session.getString("person");
        boolean mine = false;
        for (int i = 0; i < authors.length(); i++) {
            JSONObject author = authors.getJSONObject(i);
            if (i > 0) byline.append(", ");
            byline.append(author.getString("name"));
            if (!person.isEmpty() && person.equals(author.optString("id"))) mine = true;
        }
        JSONObject permissions = post.optJSONObject("permissions");
        draft.put("authors_label", byline.toString()).put("mine", mine)
                .put("manage_comments", permissions != null && permissions.optBoolean("review"))
                .put("can_review", mine && permissions != null && permissions.optBoolean("review", true))
                .put("editable", mine && permissions != null && permissions.optBoolean("edit_draft")
                        && !post.optBoolean("has_pending_revision"))
                .put("status", post.getString("status"))
                .put("version", post.optString("version", post.getString("updated_at")));
    }

    private JSONObject snapshot(JSONObject post) throws Exception {
        String markdown = post.getString("markdown");
        JSONObject draft = new JSONObject().put("id", post.getString("id")).put("title", post.getString("title"))
                .put("subtitle", post.getString("subtitle"))
                .put("markdown", markdown).put("revision", Manuscript.digest(markdown))
                .put("created_at", post.opt("created_at"))
                .put("publication_version", post.getString("updated_at"));
        authorship(draft, post);
        return draft;
    }

    static final String CHANGED = "This draft changed in Insider. Your writing is still on this device.";

    static final class DraftChanged extends Exception {
        DraftChanged(String message) { super(message); }
    }

    private JSONObject ownDraft(JSONObject post, String id) throws Exception {
        if (!isDraft(post) || (id != null && !id.equals(post.getString("id"))))
            throw new DraftChanged(CHANGED);
        JSONObject current = snapshot(post);
        if (!current.getBoolean("editable"))
            throw new DraftChanged("Insider has locked this draft or changed its authors. Your writing is still on this device.");
        return current;
    }

    // Both the live author check and the write refer to the same server version.
    // Editors can have edit_draft on other people's articles too.
    JSONObject saveDraft(JSONObject writing) throws Exception {
        if (!canWrite(session)) throw new Exception("Approve draft writing first.");
        String id = writing.getString("id");
        boolean create = id.startsWith("local:");
        String path = create ? PUBLICATIONS : articlePath(id);
        JSONObject changes = new JSONObject();
        String title = writing.getString("title").trim();
        if (title.isEmpty()) throw new Exception("Give this draft a title.");
        if (title.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 500)
            throw new Exception("The title is too long for Insider.");
        String version = null;
        try {
            if (create) {
                changes.put("kind", "article");
            } else {
                if (!writing.optBoolean("mine") || !writing.optBoolean("editable")) throw new DraftChanged(CHANGED);
                JSONObject current = ownDraft(data(path, null), id);
                // A previous save may have succeeded before its response was lost.
                if (sameText(writing, current)) return current;
                version = current.getString("version");
                if (!version.equals(writing.getString("version"))
                        || !current.getString("publication_version").equals(writing.getString("publication_version")))
                    throw new DraftChanged(CHANGED);
                java.time.OffsetDateTime.parse(version);
            }
            changes.put("title", title).put("subtitle", writing.getString("subtitle").trim())
                    .put("markdown", writing.getString("markdown"));
            JSONObject post = http.request(origin + path, session.getString("token"), changes.toString(), false, version)
                    .getJSONObject("data");
            JSONObject saved = ownDraft(post, create ? null : id);
            if (!sameText(writing, saved) || saved.getString("id").isEmpty())
                throw new Exception("Insider returned different text. Your writing is still on this device.");
            return saved;
        } catch (Api.HttpError error) {
            switch (error.status) {
                case 403: throw new Exception("Insider did not allow this save. Check your writing permissions.");
                case 409:
                    if (create) throw new Exception("This title may already be in use. Refresh drafts to check for a previous save, or change the title.");
                    throw new DraftChanged(CHANGED);
                case 404: case 412: case 428: throw new DraftChanged(CHANGED);
                case 413: throw new Exception("This draft is too large for Insider.");
                case 422: throw new Exception("Insider could not save this draft. Check the title and Markdown.");
                default: throw error;
            }
        }
    }

    static boolean sameText(JSONObject a, JSONObject b) throws Exception {
        return a.getString("title").trim().equals(b.getString("title").trim())
                && a.optString("subtitle").trim().equals(b.optString("subtitle").trim())
                && a.getString("markdown").equals(b.getString("markdown"));
    }

    int suggestionCount(String id) throws Exception {
        return Suggestions.pending(data(articlePath(id) + "/reviews", null)).size();
    }

    private JSONObject liveDraft(String id) throws Exception {
        JSONObject post = data(articlePath(id), null);
        if (isDraft(post) && id.equals(post.getString("id"))) return snapshot(post);
        throw new Exception("This draft is no longer available. Refresh drafts.");
    }

    private JSONObject reviewedDraft(String id) throws Exception {
        JSONObject draft = liveDraft(id);
        if (Suggestions.available(draft)) return draft;
        throw new Exception("This draft is no longer available for decisions. Refresh drafts.");
    }

    Suggestions suggestions(String id) throws Exception {
        return reviews(reviewedDraft(id));
    }

    Suggestions discussion(String id) throws Exception {
        return reviews(liveDraft(id));
    }

    private Suggestions reviews(JSONObject draft) throws Exception {
        return new Suggestions(draft, data(articlePath(draft.getString("id")) + "/reviews", null));
    }

    // Comment actions never change the manuscript. Keep the version the reader
    // actually saw for any subsequent decision or restore.
    Suggestions comment(Suggestions shown, String root, String text) throws Exception {
        return comment(shown, root, text, false);
    }

    Suggestions comment(Suggestions shown, String root, String text, boolean retry) throws Exception {
        String person = session.getString("person");
        JSONObject command = shown.commentCommand(root, text, person);
        String path = articlePath(shown.draft.getString("id")) + "/reviews";
        // After a timeout both the original response and the immediate readback
        // may have been lost. Reconcile against the original screen before a retry.
        if (retry) {
            Suggestions latest = reviews(shown.draft);
            if (latest.confirms(command, person, shown)) return latest;
        }
        String unconfirmed = "Couldn’t confirm this change. Check Comments before sending again.";
        JSONObject history;
        try {
            history = data(path, command).getJSONObject("review");
        } catch (Exception failure) {
            if (failure instanceof Api.HttpError) {
                int status = ((Api.HttpError) failure).status;
                if (status == 404 || status == 409) throw new Exception("Refresh comments to check this thread.");
                if (status == 422) throw new Exception("Insider could not accept this comment. Check the text and try again.");
                if (status < 500) throw failure;
            }
            try { history = data(path, null); }
            catch (Exception unavailable) { throw new Exception(unconfirmed); }
        }
        Suggestions result = new Suggestions(shown.draft, history);
        if (!result.confirms(command, person, shown)) throw new Exception(unconfirmed);
        return result;
    }

    JSONObject submitForReview(JSONObject shown) throws Exception {
        if (!Suggestions.canSubmit(shown)) throw new Exception("Save a draft before submitting it for review.");
        String id = shown.getString("id"), version = shown.getString("version");
        JSONObject current = reviewedDraft(id);
        String stale = "This draft changed. Refresh drafts and check the latest version before submitting.";
        if (!Suggestions.canSubmit(current) || !version.equals(current.getString("version"))
                || !shown.getString("publication_version").equals(current.getString("publication_version"))
                || !Suggestions.sameContent(shown, current)) throw new Exception(stale);
        java.time.OffsetDateTime.parse(version);
        String unconfirmed = "Submission unconfirmed. Refresh drafts to check the review status.";
        JSONObject saved;
        try {
            JSONObject post = http.request(origin + articlePath(id) + "/review", session.getString("token"),
                    "{}", false, version).getJSONObject("data");
            saved = snapshot(post);
        } catch (Exception failure) {
            if (failure instanceof Api.HttpError) {
                int status = ((Api.HttpError) failure).status;
                if (status == 409 || status == 412 || status == 428) throw new Exception(stale);
                if (status < 500) throw failure;
            }
            try { saved = liveDraft(id); }
            catch (Exception unavailable) { throw new Exception(unconfirmed); }
        }
        if (!id.equals(saved.getString("id")) || !"in_review".equals(saved.getString("status"))
                || !saved.optBoolean("mine") || !Suggestions.sameContent(shown, saved))
            throw new Exception(unconfirmed);
        return saved;
    }

    JSONObject restore(Suggestions shown, JSONObject version) throws Exception {
        JSONObject draft = shown.draft;
        if (!Suggestions.available(draft) || draft.has("local_modified") || !shown.versions.contains(version)
                || version.optString("id").isEmpty()) throw new Exception("Refresh history before restoring.");
        JSONObject target = version.getJSONObject("content");
        if (Suggestions.sameContent(draft, target)) throw new Exception("This version matches the current draft.");
        String id = draft.getString("id");
        JSONObject command = new JSONObject().put("action", "restore").put("id", version.getString("id"))
                .put("publication_version", draft.getString("publication_version"));
        try {
            data(articlePath(id) + "/reviews", command);
        } catch (Exception failure) {
            if (failure instanceof Api.HttpError) {
                int status = ((Api.HttpError) failure).status;
                if (status == 409 || status == 412 || status == 428 || status == 404)
                    throw new Exception("The draft changed. Refresh history and compare again.");
                if (status < 500) throw failure;
            }
            // A lost response may follow a successful restore. Check the actual draft once.
        }
        String unconfirmed = "Restore unconfirmed. Refresh history to check the current draft.";
        JSONObject restored;
        try { restored = reviewedDraft(id); }
        catch (Exception unavailable) { throw new Exception(unconfirmed); }
        if (!Suggestions.sameContent(restored, target)) throw new Exception(unconfirmed);
        return restored;
    }

    // The suggestion version belongs to the displayed proposal. The publication
    // version belongs to the draft the author saw, even if a newer one exists now.
    Suggestions decide(Suggestions shown, int index, boolean accept) throws Exception {
        String id = shown.draft.getString("id");
        String endpoint = articlePath(id) + "/reviews";
        JSONObject command = shown.decision(index, accept);
        JSONObject history;
        try {
            history = data(endpoint, command).getJSONObject("review");
        } catch (Exception failure) {
            if (failure instanceof Api.HttpError) {
                int status = ((Api.HttpError) failure).status;
                if (status == 409) throw new Exception("These changes conflict with the draft. Refresh suggestions and review the overlap.");
                if (status == 412 || status == 404 || status == 428)
                    throw new Exception("The draft or suggestion changed. Refresh suggestions before deciding.");
                if (status == 403) throw new Exception("Insider did not allow this decision. Check your review permissions.");
                if (status < 500) throw failure;
            }
            // A lost response can follow a successful decision. Read back the
            // state once, without submitting a second command.
            try { history = data(endpoint, null); }
            catch (Exception unavailable) { throw new Exception("Decision unconfirmed. Refresh suggestions to check its status."); }
        }
        JSONArray items = history.getJSONArray("suggestions");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (command.getString("id").equals(item.optString("id"))
                    && (accept ? "accepted" : "rejected").equals(item.optString("state"))
                    && item.optLong("version") == command.getLong("version") + 1) {
                // Insider merges non-overlapping edits. The proposal alone is
                // never a reliable copy of the resulting draft.
                try { return new Suggestions(reviewedDraft(id), history); }
                catch (Exception failure) {
                    throw new Exception("Suggestion " + (accept ? "accepted" : "declined")
                            + ". Refresh to download the current draft.", failure);
                }
            }
        }
        throw new Exception("Decision unconfirmed. Refresh suggestions to check its status.");
    }

    private void checkCurrent(String path, JSONObject review, boolean suggesting) throws Exception {
        JSONObject post = data(path, null);
        if (!isDraft(post) || !post.getString("id").equals(review.getString("draft_id"))
                || !post.getString("updated_at").equals(review.optString("publication_version"))
                || !post.getString("markdown").equals(review.getString("markdown"))
                || !post.getString("title").equals(review.getString("title"))
                || !post.getString("subtitle").equals(review.optString("subtitle"))) throw new Exception(STALE);
        if (suggesting && post.optBoolean("has_pending_revision"))
            throw new Exception("This article already has a pending revision. Wait until it is resolved before suggesting changes.");
    }

    // v1 takes one command per POST, with no idempotency key. Persist the position and
    // matching history count before each POST so an uncertain result can be checked on retry.
    void submit(JSONObject review, List<JSONObject> commands, Save save) throws Exception {
        if (review.optBoolean("submitted")) return;
        int sent = review.optInt("sent");
        if (commands.isEmpty() || sent < 0 || sent > commands.size()
                || (review.has("attempt") && sent == commands.size()))
            throw new Exception("Cannot verify upload progress. Your review is still on this device.");
        String path = articlePath(review.getString("draft_id"));
        String person = session.getString("person");
        String endpoint = path + "/reviews";
        JSONObject history = data(endpoint, null);
        if (review.has("attempt")) {
            JSONObject cmd = commands.get(sent);
            if (Review.matches(history, cmd, person) > review.getInt("attempt")) {
                review.put("sent", ++sent);
            }
            review.remove("attempt");
            if (sent < commands.size()) save.run();
        }
        if (sent < commands.size()) {
            checkCurrent(path, review, "suggest".equals(commands.get(sent).getString("action")));
        }
        while (sent < commands.size()) {
            JSONObject cmd = commands.get(sent);
            int before = Review.matches(history, cmd, person);
            review.put("attempt", before);
            save.run();
            try {
                history = data(endpoint, cmd).getJSONObject("review");
            } catch (Api.HttpError e) {
                if (e.status >= 400 && e.status < 500) {
                    review.remove("attempt");
                    save.run();
                }
                throw e;
            }
            if (Review.matches(history, cmd, person) <= before)
                throw new Exception("Insider did not confirm this review. Retry to check which notes were saved.");
            review.put("sent", ++sent);
            review.remove("attempt");
            if (sent < commands.size()) save.run();
        }
        // Make completion a single checkpoint. If it fails, the last saved
        // attempt can still be reconciled against Insider's review history.
        review.put("submitted", true);
        save.run();
    }
}
