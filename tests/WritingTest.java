package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.time.Instant;

public final class WritingTest {
    static final String ORIGIN = "https://insider.example";
    static final String COLLECTION = ORIGIN + "/api/v1/publications";
    static final String VERSION = "2026-12-19T10:12:34.123456Z";

    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    static void fails(Insider.Save action, String message) throws Exception {
        try { action.run(); }
        catch (Exception e) {
            if (e.getMessage().contains(message)) return;
            throw e;
        }
        throw new AssertionError("Expected " + message);
    }

    static final class Server implements Api.Transport {
        final JSONObject session, article;
        final Insider api;
        int creates, updates;
        boolean reject, loseReply;

        Server() throws Exception {
            session = new JSONObject().put("insider", ORIGIN).put("token", "writer")
                    .put("name", "Taylor Kim").put("person", "me")
                    .put("account", Manuscript.digest(ORIGIN + "\nme"))
                    .put("scopes", new JSONArray().put("insider:read").put("insider:review").put("insider:write"));
            article = new JSONObject().put("kind", "article").put("status", "draft").put("id", "sample")
                    .put("title", "An article").put("subtitle", "").put("markdown", "First line.")
                    .put("created_at", VERSION).put("updated_at", VERSION).put("version", VERSION)
                    .put("authors", new JSONArray().put(new JSONObject().put("id", "me").put("name", "Taylor Kim")))
                    .put("permissions", new JSONObject().put("edit_draft", true));
            api = new Insider(session, this);
        }

        public JSONObject request(String url, String token, String body, boolean form, String version) throws Exception {
            check(token.equals("writer") && !form);
            if (url.equals(COLLECTION + "/sample/reviews") && body == null)
                return new JSONObject().put("data", new JSONObject().put("suggestions", new JSONArray()));
            if (url.startsWith(COLLECTION + "?")) {
                check(body == null && version == null);
                JSONObject summary = new JSONObject(article.toString());
                summary.remove("markdown");
                return new JSONObject().put("data", new JSONObject().put("items", new JSONArray().put(summary)));
            }
            if (url.equals(COLLECTION)) {
                check(body != null && version == null && new JSONObject(body).getString("kind").equals("article"));
                creates++;
            } else {
                check(url.equals(COLLECTION + "/sample"));
                if (body != null) {
                    check(article.getString("version").equals(version));
                    updates++;
                    if (reject) throw new Api.HttpError(412, false);
                }
            }
            if (body != null) {
                JSONObject text = new JSONObject(body);
                check(text.length() == (version == null ? 4 : 3));
                for (String field : new String[]{"title","subtitle","markdown"})
                    article.put(field, text.getString(field));
                String now = Instant.parse(VERSION).plusSeconds(creates + updates).toString();
                article.put("updated_at", now).put("version", now);
                if (loseReply) throw new IOException("lost response");
            }
            return new JSONObject().put("data", article);
        }
    }

    public static void main(String[] args) throws Exception {
        Server s = new Server();
        JSONObject first = Writing.pending(Writing.blank(s.session), " My article ", "A subtitle", "Draft 🙂");
        JSONObject draft = s.api.saveDraft(first);
        check(s.creates == 1 && s.updates == 0 && draft.getString("title").equals("My article"));
        check(draft.getBoolean("mine") && draft.getBoolean("editable"));
        JSONObject text = Writing.pending(draft, "Retitled", "", "**New** text\n");
        s.reject = true;
        fails(() -> s.api.saveDraft(text), "changed");
        s.reject = false;
        s.loseReply = true;
        fails(() -> s.api.saveDraft(text), "lost response");
        s.loseReply = false;
        JSONObject current = s.api.saveDraft(text);
        check(s.updates == 2 && Insider.sameText(text, current));
        fails(() -> s.api.saveDraft(draft), "changed");

        JSONObject newText = Writing.pending(current, "Another title", "", "Work");
        JSONArray cached = new JSONArray().put(current);
        s.article.put("has_pending_revision", true);
        fails(() -> s.api.saveDraft(newText), "locked");
        check(!s.api.drafts(cached).getJSONObject(0).getBoolean("editable"));
        s.article.put("has_pending_revision", false);
        s.article.getJSONObject("permissions").put("edit_draft", false);
        fails(() -> s.api.saveDraft(newText), "locked");
        s.article.getJSONObject("permissions").put("edit_draft", true);
        s.article.getJSONArray("authors").getJSONObject(0).put("id", "same-name");
        fails(() -> s.api.saveDraft(newText), "changed its authors");
        JSONObject other = s.api.drafts(cached).getJSONObject(0);
        check(!other.getBoolean("mine") && !other.getBoolean("editable") && current.getBoolean("mine"));
        s.article.getJSONArray("authors").put(new JSONObject().put("id","me").put("name","T. Kim"));
        check(s.api.drafts(cached).getJSONObject(0).getBoolean("editable"));
        s.article.put("status","published");
        fails(() -> s.api.saveDraft(newText), "changed");
        s.session.remove("scopes");
        fails(() -> s.api.saveDraft(first), "Approve");
        fails(() -> s.api.saveDraft(newText), "Approve");
        check(s.creates == 1 && s.updates == 2);

        JSONObject cache = new JSONObject().put("drafts", cached);
        String id = current.getString("id");
        Writing.store(cache, id, newText, null, () -> {});
        Writing.store(cache, id, new JSONObject(newText.toString()).put("local_modified","later"), null,
                () -> { throw new AssertionError("Unchanged working copy written again"); });
        DraftList grid = new DraftList(cache);
        check(grid.items.size() == 1 && grid.items.get(0).title.equals("Another title"));
        fails(() -> Writing.store(cache, id, null, current, () -> { throw new IOException("disk full"); }), "disk full");
        check(cache.getJSONArray("drafts") == cached && cache.getJSONObject("writing").get(id) == newText);
        cache.put("drafts", new JSONArray());
        check(new DraftList(cache).items.size() == 1);
        Writing.store(cache, id, null, current, () -> {});
        check(!cache.has("writing") && new DraftList(cache).items.get(0).draft == current);
        Writing.store(cache, id, null, new JSONObject(current.toString()),
                () -> { throw new AssertionError("Unchanged snapshot written again"); });
        JSONObject locked = new JSONObject(current.toString()).put("editable",false);
        Writing.store(cache, id, null, locked, () -> {});
        check(cache.getJSONArray("drafts").getJSONObject(0) == locked);
        System.out.println("Author tests passed (creation, conditional updates, recovery, permissions, refresh and cache).");
    }
}
