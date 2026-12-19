package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.List;

public final class InsiderTest {
    private static final String ROOT = "https://insider.example";
    private static final String BASE = "/api/v1/publications";
    private static final String VERSION = "2026-12-18T08:24:05.123456Z";
    private static final String ORIGINAL = "🙂 first word\r\nsecond line\r\n";
    private static final Insider.Save NOOP = () -> {};

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    private static void fails(Insider.Save run, String expected) {
        try { run.run(); }
        catch (Exception e) {
            if (!e.getMessage().contains(expected)) throw new AssertionError(e);
            return;
        }
        throw new AssertionError("Expected failure containing " + expected);
    }

    private static JSONObject note(String kind, int line, String quote, String next, String text) throws Exception {
        return new JSONObject().put("kind", kind).put("line", line).put("quote", quote)
                .put("replacement", next).put("text", text).put("confirmed", true);
    }

    private static JSONObject review() throws Exception {
        return new JSONObject().put("title", "Headline").put("subtitle", "Deck").put("draft_id", "abc")
                .put("publication_version", VERSION).put("markdown", ORIGINAL)
                .put("notes", new JSONArray()
                        .put(note("Delete", 2, " line", "", "Tighter"))
                        .put(note("Fact-check", 2, "second", "", "Source?"))
                        .put(note("Replace", 1, "first", "opening", "Clarity"))
                        .put(note("Insert", 1, "word", "word here", ""))
                        .put(note("Stet", 1, "🙂", "", "")));
    }

    private static final class Server implements Api.Transport {
        final JSONObject session, article, history;
        final Insider api;
        int details, writes, loseReply, reject, pageCount;
        boolean readOnly;
        String next = BASE + "?cursor=abc&kind=article";

        Server() throws Exception {
            session = new JSONObject().put("insider", ROOT).put("token", "secret");
            api = new Insider(session, this);
            article = new JSONObject().put("id", "abc").put("title", "Headline").put("subtitle", "Deck")
                    .put("created_at", "2026-10-01T12:00:00Z")
                    .put("updated_at", VERSION).put("version", "\"" + VERSION + "\"")
                    .put("markdown", ORIGINAL).put("kind", "article").put("status", "in_review")
                    .put("authors", new JSONArray().put(new JSONObject().put("name", "One"))
                            .put(new JSONObject().put("name", "Two")));
            history = new JSONObject().put("comments", new JSONArray()).put("suggestions", new JSONArray());
        }

        @Override public JSONObject request(String url, String token, String body, boolean form, String version) throws Exception {
            check(url.startsWith(ROOT + "/api/v1") && !form);
            String path = url.substring(ROOT.length());
            check(token.equals(path.equals("/api/v1") ? "" : "secret"));
            JSONObject result = new JSONObject();
            if (body != null) {
                check(path.equals(BASE + "/abc/reviews"));
                writes++;
                if (writes == reject) throw new Api.HttpError(412, false);
                check(!body.contains("private ink") && !body.contains("strokes") && !body.contains("notify"));
                JSONObject command = new JSONObject(body);
                boolean edit = command.getString("action").equals("suggest");
                JSONObject entry = new JSONObject().put("author", new JSONObject().put("id", "reviewer"));
                if (edit) {
                    check(VERSION.equals(command.getString("publication_version")));
                    entry.put("note", command.getString("note")).put("proposed", command.getJSONObject("content"));
                } else {
                    check(command.getString("action").equals("comment"));
                    entry.put("field", command.getString("field")).put("quote", command.getString("quote"))
                            .put("body", command.getString("body"));
                }
                history.getJSONArray(edit ? "suggestions" : "comments").put(entry);
                if (writes == loseReply) throw new IOException("lost response");
                result.put("review", history);
            } else if (path.equals("/api/v1")) {
                result.put("version", "v1").put("publications", BASE);
            } else if (path.equals("/api/v1/me")) {
                JSONArray scopes = new JSONArray().put("insider:read");
                if (!readOnly) scopes.put("insider:review");
                result.put("id", "reviewer").put("name", "R").put("scopes", scopes);
            } else if (path.startsWith(BASE + "?")) {
                pageCount++;
                if (path.contains("cursor=")) {
                    result.put("items", new JSONArray().put(article)).put("next", "");
                } else {
                    check(path.contains("kind=article") && path.contains("status=draft,in_review"));
                    JSONObject item = new JSONObject(article.toString());
                    item.remove("markdown");
                    result.put("items", new JSONArray().put(item)
                            .put(new JSONObject(item.toString()).put("id","published").put("status","published"))
                            .put(new JSONObject(item.toString()).put("id","other").put("kind","video"))).put("next", next);
                }
            } else if (path.equals(BASE + "/abc")) {
                details++;
                result = article;
            } else if (path.equals(BASE + "/abc/reviews")) result = history;
            else throw new AssertionError(url);
            return new JSONObject().put("data", new JSONObject(result.toString()));
        }
    }

    private static void authAndDrafts() throws Exception {
        fails(() -> Api.origin("https://user@host/"), "HTTPS");
        fails(() -> Api.origin("http://host/"), "HTTPS");
        fails(() -> Api.origin("https://host/login"), "HTTPS");
        Server s = new Server();
        s.readOnly = true;
        fails(s.api::connect, "insider:review");
        check(!s.session.has("person"));
        s.readOnly = false;
        s.api.connect();
        JSONObject cache = new JSONObject();
        var details = ConnectionInfo.details(s.session, cache);
        check(details.containsValue("Personal API token") && details.containsValue("reviewer"));
        check(details.containsValue(ROOT + "/api/v1") && details.containsValue("R"));
        check(details.get("Permissions at sign-in").contains("insider:review"));
        check(!details.toString().contains("secret") && !details.toString().contains(s.session.getString("account")));
        check(!details.containsKey("Sign-in server"));
        String missing = details.get("Last draft refresh");
        check("Not recorded".equals(missing));
        cache.put("drafts_refreshed_at", 1700000000000L);
        check(!missing.equals(ConnectionInfo.details(s.session, cache).get("Last draft refresh")));
        JSONObject legacySession = new JSONObject(s.session.toString());
        legacySession.remove("scopes");
        legacySession.put("insider", "https://private-value@insider.example");
        details = ConnectionInfo.details(legacySession, cache);
        check(details.containsValue("Read drafts and submit reviews") && !details.toString().contains("private-value"));
        s.api.ready(Manuscript.digest(ROOT + "\nreviewer"), NOOP);
        fails(() -> s.api.ready("other", NOOP), "sign in again");
        check(Insider.needsSignIn(new Api.HttpError(401, false)));
        check(Insider.needsSignIn(new Api.HttpError(400, true, "invalid_grant")));
        check(!Insider.needsSignIn(new Api.HttpError(400, true, "authorization_pending")));
        check(!Insider.needsSignIn(new Api.HttpError(403, false)));
        check(!Insider.needsSignIn(new Api.HttpError(503, false)));
        check(!Insider.needsSignIn(new IOException("offline")));
        JSONArray drafts = s.api.drafts(new JSONArray());
        check(drafts.length() == 1 && s.pageCount == 2);
        JSONObject post = drafts.getJSONObject(0);
        check(post.getString("authors_label").equals("One, Two"));
        check(post.getString("markdown").equals(ORIGINAL));
        check(post.getString("publication_version").equals(VERSION));
        check(post.getString("created_at").equals(s.article.getString("created_at")));
        check(s.api.drafts(drafts).length() == 1 && s.details == 1);
        JSONObject legacy = new JSONObject(post.toString());
        legacy.remove("created_at");
        JSONObject upgraded = s.api.drafts(new JSONArray().put(legacy)).getJSONObject(0);
        check(upgraded.getString("created_at").equals(s.article.getString("created_at")));
        check(!legacy.has("created_at") && s.details == 1);
        check(upgraded.getString("publication_version").equals(VERSION));
        s.article.put("updated_at", "later").put("subtitle", "New deck");
        check(s.api.drafts(drafts).getJSONObject(0).getString("subtitle").equals("New deck"));
        check(post.getString("subtitle").equals("Deck"));
        s.next = "https://elsewhere.example/api/v1";
        fails(() -> s.api.drafts(drafts), "pagination");
        s.next = BASE + "?kind=article&status=draft,in_review&limit=100";
        fails(() -> s.api.drafts(drafts), "pagination");
    }

    private static void draftOrder() throws Exception {
        JSONObject a = new JSONObject().put("id", "a").put("authors_label", "Zoe, Bea")
                .put("created_at", "2026-10-24T11:18:00Z").put("publication_version", "2026-12-01T12:00:00+03:00");
        JSONObject b = new JSONObject().put("id", "b").put("authors_label", "alex")
                .put("created_at", "2026-10-01T12:00:00Z").put("publication_version", "2026-12-01T09:00:00.000001Z");
        JSONObject c = new JSONObject().put("id", "c").put("publication_version", "unknown");
        JSONArray original = new JSONArray().put(c).put(a).put(b);
        JSONObject cache = new JSONObject().put("drafts", original);
        DraftList list = new DraftList(cache);
        check(list.sort == DraftList.Sort.MODIFIED && !list.ascending);
        check(list.items.get(0).draft == b && list.items.get(1).draft == a && list.items.get(2).draft == c);
        cache.put("draft_order", list.orderAfterTap(DraftList.Sort.MODIFIED));
        list = new DraftList(cache);
        check(list.ascending && list.items.get(0).draft == a && list.items.get(2).draft == c);
        cache.put("draft_order", list.orderAfterTap(DraftList.Sort.CREATED));
        list = new DraftList(cache);
        check(!list.ascending && list.items.get(0).draft == a && list.items.get(2).draft == c);
        cache.put("draft_order", list.orderAfterTap(DraftList.Sort.CREATED));
        list = new DraftList(cache);
        check(list.ascending && list.items.get(0).draft == b && list.items.get(2).draft == c);
        cache.put("draft_order", list.orderAfterTap(DraftList.Sort.AUTHOR));
        list = new DraftList(cache);
        check(list.ascending && list.items.get(0).draft == b && list.items.get(2).draft == c);
        cache.put("draft_order", list.orderAfterTap(DraftList.Sort.AUTHOR));
        list = new DraftList(new JSONObject(cache.toString()));
        check(!list.ascending && list.items.get(0).authors.equals("Zoe, Bea") && list.items.get(2).authors.isEmpty());
        check(original.getJSONObject(0) == c && original.getJSONObject(1) == a);
        check(new DraftList(new JSONObject().put("drafts", original)).sort == DraftList.Sort.MODIFIED);
    }

    private static void deviceLogin() throws Exception {
        String issuer = "https://accounts.example";
        String secret = "a".repeat(43);
        JSONObject grant = new JSONObject().put("device_code", secret).put("user_code", "ABCD-EF23")
                .put("verification_uri", issuer + "/device")
                .put("verification_uri_complete", issuer + "/device?user_code=ABCD-EF23")
                .put("verification_qr_png", "cXIA").put("expires_in", 600).put("interval", 5);
        int[] polls = {0};
        Api.Transport server = (url, token, body, form, version) -> {
            check(form && token.isEmpty() && body.contains("client_id=btcpp_insider_edits"));
            if (url.equals(issuer + "/oauth/device_authorization")) {
                check(body.contains("scope=insider%3Aread+insider%3Areview+insider%3Awrite+offline_access"));
                return grant;
            }
            check(url.equals(issuer + "/oauth/token") && body.contains("device_code=" + secret));
            check(body.contains("grant_type=" + Insider.enc(DeviceLogin.GRANT)) && !body.contains("ABCD"));
            switch (++polls[0]) {
                case 1: throw new Api.HttpError(400, true, "authorization_pending");
                case 2: throw new Api.HttpError(400, true, "slow_down");
                case 3: throw new java.net.SocketTimeoutException();
                case 4: return new JSONObject().put("access_token", "access").put("refresh_token", "refresh")
                        .put("expires_in", 3600);
                case 5: throw new Api.HttpError(400, true, "access_denied");
                case 6: throw new Api.HttpError(400, true, "expired_token");
                default: throw new Api.HttpError(400, true, "invalid_grant");
            }
        };
        DeviceLogin login = new DeviceLogin(issuer, ROOT, server, 1000);
        check(login.qr.length == 3 && login.userCode.equals("ABCD-EF23") && login.delay(1000) == 5000);
        check(login.poll(6000) == null && login.delay(6000) == 5000);
        check(login.poll(11000) == null && login.delay(11000) == 10000);
        check(login.poll(21000) == null && login.delay(21000) == 20000);
        JSONObject session = login.poll(41000);
        check(session.getString("token").equals("access") && session.getString("refresh_token").equals("refresh"));
        check(session.getString("insider").equals(ROOT) && session.getString("identity").equals(issuer));
        var fields = ConnectionInfo.details(session, new JSONObject());
        check(fields.containsValue("Phone or computer pairing") && fields.containsValue(DeviceLogin.CLIENT));
        check(fields.containsValue(issuer) && fields.containsKey("Access token expiry"));
        JSONObject saved = new JSONObject(session.toString());
        saved.remove("login_method");
        saved.put("token", "private-access").put("refresh_token", "private-renewal");
        var old = ConnectionInfo.details(saved, new JSONObject());
        check(old.containsValue("bitcoin++ (OAuth)") && !old.toString().contains("private-"));
        check(!session.toString().contains(secret) && !session.toString().contains("ABCD-EF23"));
        fails(() -> new DeviceLogin(issuer, ROOT, server, 0).poll(5000), "declined");
        fails(() -> new DeviceLogin(issuer, ROOT, server, 0).poll(5000), "expired");
        fails(() -> new DeviceLogin(issuer, ROOT, server, 0).poll(5000), "no longer valid");
        fails(() -> new DeviceLogin(issuer, ROOT, server, 0).poll(600000), "expired");
        check(polls[0] == 7);
        grant.remove("interval");
        grant.put("verification_uri_complete", "https://other.example/device");
        DeviceLogin manual = new DeviceLogin(issuer, ROOT, server, 0);
        check(manual.qr == null && manual.delay(0) == 5000 && manual.delay(599999) == 1);
        grant.put("verification_uri", "https://other.example/device");
        fails(() -> new DeviceLogin(issuer, ROOT, server, 0), "Unexpected");
    }

    private static void refreshToken() throws Exception {
        JSONObject pending = new JSONObject().put("identity", "https://accounts.example").put("insider", ROOT)
                .put("client", "insideredits").put("verifier", "pkce");
        Api.Transport tokenEndpoint = (url, token, body, form, version) -> {
            check(url.equals("https://accounts.example/oauth/token") && token.isEmpty() && form);
            boolean refreshing = body.contains("grant_type=refresh_token");
            check(body.contains("client_id=insideredits"));
            check(refreshing ? body.contains("refresh_token=rotate%2Bme") :
                    body.contains("code_verifier=pkce") && body.contains("code=abc%26def")
                    && body.contains("redirect_uri=dev.btcpp.insideredits%3A%2F%2Foauth%2Fcallback"));
            return new JSONObject().put("access_token", refreshing ? "new" : "old")
                    .put("refresh_token", refreshing ? "next" : "rotate+me").put("expires_in", refreshing ? 3600 : 15);
        };
        JSONObject session = Insider.exchange(pending, "abc&def", "dev.btcpp.insideredits://oauth/callback", tokenEndpoint);
        session.put("person", "one");
        Insider api = new Insider(session, tokenEndpoint);
        int[] saves = {0};
        String account = Manuscript.digest(ROOT + "\none");
        api.ready(account, () -> saves[0]++);
        api.ready(account, () -> saves[0]++);
        check(saves[0] == 1 && session.getString("token").equals("new") && session.getString("refresh_token").equals("next"));
        check(ConnectionInfo.details(session, new JSONObject()).containsValue("Browser"));
    }

    private static void proposals() throws Exception {
        JSONObject review = review().put("strokes", new JSONArray().put("private ink"));
        List<JSONObject> commands = Review.commands(review);
        check(commands.size() == 3);
        JSONObject content = commands.get(0).getJSONObject("content");
        check(content.getString("markdown").equals("🙂 opening word here\nsecond\n"));
        check(content.getString("title").equals("Headline") && content.getString("subtitle").equals("Deck"));
        check(commands.get(1).getString("quote").equals("second"));
        check(review.getString("markdown").equals(ORIGINAL));
        JSONArray notes = review.getJSONArray("notes");
        notes.put(note("Delete", 1, "first word", "", ""));
        fails(() -> Review.commands(review), "overlap");
        notes.getJSONObject(0).put("confirmed", false);
        fails(() -> Review.commands(review), "Confirm");
        review.put("notes", new JSONArray());
        fails(() -> Review.commands(review), "Add a comment or suggestion");
        review.getJSONArray("notes").put(note("Comment", 1, "first", "", "🙂".repeat(3000)));
        fails(() -> Review.commands(review), "limit");
    }

    private static void reflow() throws Exception {
        String source = "line\n".repeat(20) + "Bitcoin miners choose transactions carefully on busy days. " +
                "Compare fees on every block.";
        int at = source.indexOf("every");
        JSONObject change = note("Replace", 21, "every", "each", "").put("start", at).put("page", 0);
        JSONObject review = review().put("layout", "source-v1").put("markdown", source)
                .put("notes", new JSONArray().put(change)).put("strokes", new JSONArray().put("original ink"));
        String before = Review.commands(review).get(0).toString();
        JSONObject cache = new JSONObject().put("reviews", new JSONObject().put("review", review));
        check(Review.pruneReviews(cache) && !review.has("strokes"));
        var wrapped = Review.layout(review);
        check(wrapped.get(20).text.equals("Bitcoin miners choose transactions"));
        check(Manuscript.rowFor(wrapped, 21, at) == 22 && change.getInt("page") == 1);
        check(review.getString("layout").equals(Manuscript.LAYOUT));
        check(Review.commands(review).get(0).toString().equals(before));
        check(review.getString("markdown").equals(source));
        check(Review.layout(review).get(20).text.equals(wrapped.get(20).text));
    }

    private static void handwriting() throws Exception {
        String source = "A node and a node.\r\nNext line.\r\nClosing.";
        var row = Manuscript.rows(source).get(0);
        var selection = Manuscript.select(source, row, 14, row, 14, true);
        JSONObject original = note("Replace", 1, selection.quote, "", "").put("start", selection.start);
        JSONObject replace = Review.prepareNote(original, source, 1, "node", "Replace", "**wallet**",
                "full", "Make the distinction", true);
        check(original.getString("replacement").isEmpty());
        JSONObject insert = Review.prepareNote(original, source, 1, "and", "Insert", "also", "after", "", true);
        check(!insert.has("start") && insert.getString("fragment").equals("also"));
        check(insert.getString("replacement").equals("and also"));
        check(Review.insertion("node", "Bitcoin", true).equals("Bitcoin node"));
        check(Review.insertion("node", "?", false).equals("node?"));
        check(Review.insertion("node", "\n\n# New section", false).equals("node\n\n# New section"));
        check(Review.oneLine("one  \r\n two\n\nthree").equals("one two three"));
        JSONObject multiline = Review.prepareNote(original, source, 2, "Next line.\r\nClosing.", "Replace",
                "Hello\n\n* Goodbye", "full", "", true);
        JSONObject comment = Review.prepareNote(original, source, 1, "node", "Comment", "", "full", "Which one?", false);
        JSONObject review = review().put("markdown", source).put("notes", new JSONArray().put(multiline)
                .put(replace).put(insert).put(comment));
        fails(() -> Review.plan(review), "Confirm");
        comment.put("confirmed", true);
        Review.Plan plan = Review.plan(new JSONObject(review.toString()));
        check(plan.commands.size() == 2);
        String after = "A node and also a **wallet**.";
        check(plan.commands.get(0).getJSONObject("content").getString("markdown").equals(after + "\nHello\n\n* Goodbye"));
        check(plan.diff.toString().equals("Line 1\n− A node and a node.\n+ " + after
                + "\n\nLine 2\n− Next line.\n− Closing.\n+ Hello\n+ \n+ * Goodbye"));
        check(plan.commands.get(1).getString("body").endsWith("Which one?"));
        check(!plan.commands.toString().contains("fragment") && !plan.commands.toString().contains("private ink"));
        fails(() -> Review.prepareNote(original, source, 1, "node", "Insert", "", "before", "", true), "wording");
        fails(() -> Review.prepareNote(original, source, 1, "node", "Comment", "", "full", " ", true), "comment");
        check(plan.commands.get(0).getString("publication_version").equals(review.getString("publication_version")));
        review.remove("publication_version");
        fails(() -> Review.commands(review), "publication_version");

        Server s = new Server();
        s.api.connect();
        JSONObject real = review().put("notes", new JSONArray()
                .put(Review.prepareNote(original, ORIGINAL, 1, "first", "Insert", "draft", "after", "", true))
                .put(Review.prepareNote(original, ORIGINAL, 2, "second", "Comment", "", "full", "Source?", true)));
        Review.Plan outgoing = Review.plan(real);
        check(s.writes == 0 && outgoing.diff.toString().contains("+ 🙂 first draft word"));
        s.api.submit(real, outgoing.commands, NOOP);
        check(real.getBoolean("submitted") && s.writes == 2);
        check(s.history.getJSONArray("suggestions").getJSONObject(0).getJSONObject("proposed")
                .getString("markdown").equals("🙂 first draft word\nsecond line\n"));
    }

    private static void recovery() throws Exception {
        for (int lost = 1; lost <= 3; lost++) {
            Server s = new Server();
            s.api.connect();
            s.loseReply = lost;
            JSONObject review = review();
            String[] disk = {""};
            fails(() -> s.api.submit(review, Review.commands(review), () -> disk[0] = review.toString()), "lost response");
            JSONObject restored = new JSONObject(disk[0]);
            check(Review.locked(restored) && restored.optInt("sent") == lost - 1);
            s.api.submit(restored, Review.commands(restored), NOOP);
            s.api.submit(restored, Review.commands(restored), NOOP);
            check(s.writes == 3 && restored.getBoolean("submitted"));
            check(s.history.getJSONArray("suggestions").length() == 1 && s.history.getJSONArray("comments").length() == 2);
        }
        Server s = new Server();
        s.api.connect();
        JSONObject review = review();
        s.article.put("updated_at", "later");
        fails(() -> s.api.submit(review, Review.commands(review), NOOP), "article changed");
        check(s.writes == 0 && !Review.locked(review));
        s.article.put("updated_at", VERSION).put("has_pending_revision", true);
        fails(() -> s.api.submit(review, Review.commands(review), NOOP), "pending revision");
        s.article.put("has_pending_revision", false);
        s.reject = 1;
        fails(() -> s.api.submit(review, Review.commands(review), NOOP), "article changed");
        check(!Review.locked(review));
        s.reject = 3;
        fails(() -> s.api.submit(review, Review.commands(review), NOOP), "article changed");
        check(review.getInt("sent") == 1 && Review.locked(review));
        s.api.submit(review, Review.commands(review), NOOP);
        check(s.history.getJSONArray("suggestions").length() == 1 && review.getBoolean("submitted"));
    }

    private static void legacyReviewCleanup() throws Exception {
        JSONArray strokes = new JSONArray().put("private ink");
        JSONObject archive = new JSONObject().put("old", new JSONObject().put("ink_only", true).put("strokes", strokes));
        JSONObject empty = new JSONObject().put("reviews", new JSONObject()).put("private_ink", archive);
        check(Review.pruneReviews(empty) && !empty.has("private_ink") && !Review.pruneReviews(empty));

        JSONObject unsent = review(), partial = review().put("sent", 1), uncertain = review().put("attempt", 0);
        JSONObject converted = review().put("notes", new JSONArray()).put("converted_notes",
                new JSONArray().put(note("Comment", 2, "second", "", "Check this")));
        List<JSONObject> pending = List.of(unsent, partial, uncertain, converted);
        String before = pending.toString();
        for (JSONObject item : pending) item.put("strokes", strokes);
        JSONObject old = review().put("submitted", true).put("strokes", new JSONArray());
        JSONObject withInk = review().put("strokes", strokes).put("submitted", true).put("sent", 3)
                .put("layout", "source-v1").put("converted_notes", new JSONArray().put(new JSONObject()));
        JSONObject saved = new JSONObject().put("abc:" + VERSION, old).put("archived-id", withInk)
                .put("ink-only", review().put("notes", new JSONArray()).put("strokes", strokes))
                .put("converted", converted)
                .put("unsent", unsent).put("partial", partial).put("uncertain", uncertain);
        JSONArray drafts = new JSONArray().put(new JSONObject().put("markdown", ORIGINAL));
        JSONObject cache = new JSONObject().put("reviews", saved).put("drafts", drafts).put("private_ink", archive);
        check(Review.pruneReviews(cache));
        check(!Review.pruneReviews(cache));
        check(saved.length() == 4 && !saved.has("abc:" + VERSION) && !saved.has("archived-id") && !saved.has("ink-only"));
        check(!cache.has("private_ink") && !saved.toString().contains("strokes"));
        check(pending.toString().equals(before) && saved.get("converted") == converted);
        check(Review.commands(converted).get(0).getString("quote").equals("second"));
        check(saved.get("unsent") == unsent && saved.get("partial") == partial && saved.get("uncertain") == uncertain);
        check(cache.getJSONArray("drafts") == drafts && drafts.length() == 1);
    }

    private static void localReviewCleanup() throws Exception {
        for (int lost = 0; lost <= 3; lost++) {
            Server server = new Server();
            server.api.connect();
            server.loseReply = lost;
            JSONObject item = review();
            JSONObject workspace = new JSONObject().put("reviews", new JSONObject().put("work", item));
            String[] disk = {workspace.toString()};
            Insider.Save checkpoint = () -> {
                boolean removed = Review.pruneReviews(workspace);
                check(removed == item.optBoolean("submitted"));
                check(removed || item.optInt("sent") < 3);
                disk[0] = workspace.toString();
            };
            if (lost != 0) {
                fails(() -> server.api.submit(item, Review.commands(item), checkpoint), "lost response");
                JSONObject pending = new JSONObject(disk[0]).getJSONObject("reviews").getJSONObject("work");
                check(pending.has("attempt") && pending.optInt("sent") == lost - 1);
            }
            server.api.submit(item, Review.commands(item), checkpoint);
            check(new JSONObject(disk[0]).getJSONObject("reviews").length() == 0);
            check(!workspace.has("private_ink") && server.writes == 3);
            check(server.history.getJSONArray("suggestions").length() == 1);
            check(server.history.getJSONArray("comments").length() == 2);
        }

        // A successful HTTP status without a matching review isn't confirmation.
        Server missing = new Server();
        missing.api.connect();
        Insider noMatch = new Insider(missing.session, (url, token, body, form, version) -> {
            if (body == null) return missing.request(url, token, null, form);
            return new JSONObject().put("data", new JSONObject().put("review", missing.history));
        });
        JSONObject waiting = review();
        JSONObject pendingCache = new JSONObject().put("reviews", new JSONObject().put("waiting", waiting));
        fails(() -> noMatch.submit(waiting, Review.commands(waiting), NOOP), "did not confirm");
        check(waiting.has("attempt") && !Review.pruneReviews(pendingCache));
        check(pendingCache.getJSONObject("reviews").has("waiting"));

        // If the final local write fails, the previous on-disk attempt can be
        // reconciled without a duplicate POST.
        Server interrupted = new Server();
        interrupted.api.connect();
        JSONObject sending = review();
        String[] disk = {""};
        fails(() -> interrupted.api.submit(sending, Review.commands(sending), () -> {
            if (sending.optBoolean("submitted")) throw new IOException("disk full");
            disk[0] = sending.toString();
        }), "disk full");
        JSONObject retry = new JSONObject(disk[0]);
        check(retry.has("attempt") && retry.getInt("sent") == 2);
        interrupted.api.submit(retry, Review.commands(retry), NOOP);
        check(retry.getBoolean("submitted") && interrupted.writes == 3);
    }

    public static void main(String[] args) throws Exception {
        authAndDrafts();
        draftOrder();
        deviceLogin();
        refreshToken();
        proposals();
        reflow();
        handwriting();
        recovery();
        legacyReviewCleanup();
        localReviewCleanup();
        System.out.println("Insider v1 tests passed (authentication, handwriting text, previews, reviews, conflicts and retries).");
    }
}
