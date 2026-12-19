package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.time.Instant;

import static dev.btcpp.insideredits.WritingTest.*;

public final class SuggestionsTest {
    static JSONObject content(String title, String subtitle, String body) throws Exception {
        return new JSONObject().put("title", title).put("subtitle", subtitle).put("markdown", body);
    }

    static JSONObject proposal(String id, String author, JSONObject base, JSONObject proposed) throws Exception {
        return new JSONObject().put("id", id).put("state", "open").put("version", 4)
                .put("author", new JSONObject().put("name", author)).put("base", base).put("proposed", proposed);
    }

    static final class Reviews implements Api.Transport {
        final Server writer = new Server();
        final Insider api = new Insider(writer.session, this);
        final JSONArray entries = new JSONArray();
        final JSONArray comments = new JSONArray();
        final JSONArray versions = new JSONArray();
        final JSONObject history = new JSONObject().put("suggestions", entries).put("comments", comments).put("versions", versions);
        int posts, conflict;
        boolean loseReply, noChange, failReadback;
        String merged;

        Reviews() throws Exception {
            JSONObject base = content("An article", "", "First line.");
            entries.put(proposal("first", "Alex", base, content("Updated title", "Subtitle", "New opening.")));
            entries.put(proposal("second", "Lou", base, content("Alternative", "", "More.")));
            entries.put(proposal("old", "Sam", base, base).put("state", "accepted"));
            comments.put(new JSONObject().put("body", "A comment").put("suggestion_id", "first")
                    .put("id", "c1").put("thread_id", "c1").put("author", new JSONObject().put("id", "other")));
            writer.article.getJSONObject("permissions").put("review", true);
        }

        private void advance() throws Exception {
            String now = Instant.parse(VERSION).plusSeconds(120 + posts).toString();
            writer.article.put("updated_at", now).put("version", now);
        }

        private JSONObject response() throws Exception {
            if (loseReply) throw new IOException("lost response");
            return new JSONObject().put("data", new JSONObject().put("review", new JSONObject(history.toString()))
                    .put("publication_version", writer.article.getString("updated_at")));
        }

        public synchronized JSONObject request(String url, String token, String body, boolean form, String version) throws Exception {
            if (url.equals(COLLECTION + "/sample/review")) {
                check("POST".equals(Api.method(url, body, version)) && "{}".equals(body) && !form);
                check(writer.article.getString("version").equals(version));
                posts++;
                if (conflict > 0) throw new Api.HttpError(conflict, false);
                if (!noChange) { writer.article.put("status","in_review"); advance(); }
                if (loseReply) throw new IOException("lost response");
                return new JSONObject().put("data", writer.article);
            }
            if (!url.equals(COLLECTION + "/sample/reviews")) {
                if (failReadback && posts > 0) throw new IOException("lost snapshot");
                return writer.request(url, token, body, form, version);
            }
            check(token.equals("writer") && !form && version == null);
            if (body == null) {
                if (failReadback && loseReply && posts > 0) throw new IOException("lost readback");
                return new JSONObject().put("data", new JSONObject(history.toString()));
            }
            posts++;
            if (conflict > 0) throw new Api.HttpError(conflict, false);
            JSONObject command = new JSONObject(body);
            String action = command.getString("action");
            if (action.equals("comment")) {
                check(command.length() == (command.has("thread_id") ? 3 : 2));
                String id = "c" + (comments.length()+1);
                JSONObject reply = new JSONObject().put("id", id).put("thread_id", command.optString("thread_id",id))
                        .put("body",command.getString("body")).put("created_at", VERSION)
                        .put("author", new JSONObject().put("name","Taylor Kim").put("id","me"));
                if (!noChange) comments.put(reply);
                return response();
            }
            if (action.equals("resolve") || action.equals("reopen")) {
                check(command.length() == 2 && command.getString("id").equals("c1"));
                if (!noChange) comments.getJSONObject(0).put("resolved",action.equals("resolve"));
                return response();
            }
            if (action.equals("restore")) {
                check(command.length() == 3 && command.has("publication_version"));
                if (!writer.article.getString("updated_at").equals(command.getString("publication_version")))
                    throw new Api.HttpError(412,false);
                for (int i=0; i<versions.length(); i++) {
                    JSONObject entry = versions.getJSONObject(i);
                    if (!entry.getString("id").equals(command.getString("id"))) continue;
                    if (!noChange) {
                        for (String key : new String[]{"title","subtitle","markdown"})
                            writer.article.put(key,entry.getJSONObject("content").getString(key));
                        advance();
                    }
                    return response();
                }
                throw new AssertionError("unknown version");
            }
            boolean accept = command.getString("action").equals("accept");
            check(accept || command.getString("action").equals("reject"));
            check(command.length() == (accept ? 4 : 3));
            JSONObject target = entries.getJSONObject(command.getString("id").equals("first") ? 0 : 1);
            check(target.getString("id").equals(command.getString("id")));
            if (!target.getString("state").equals("open") || command.getLong("version") != target.getLong("version"))
                throw new Api.HttpError(412, false);
            if (accept && !command.getString("publication_version").equals(writer.article.getString("updated_at")))
                throw new Api.HttpError(412, false);
            if (!noChange) {
                target.put("state", accept ? "accepted" : "rejected").put("version", target.getLong("version")+1);
                if (accept) {
                    JSONObject proposed = target.getJSONObject("proposed");
                    for (String key : new String[]{"title","subtitle","markdown"})
                        writer.article.put(key, proposed.getString(key));
                    if (merged != null) writer.article.put("markdown", merged);
                    String now = Instant.parse(VERSION).plusSeconds(120).toString();
                    writer.article.put("updated_at", now).put("version", now);
                }
            }
            return response();
        }
    }

    private static void decisions() throws Exception {
        Reviews server = new Reviews();
        server.writer.session.put("scopes", new JSONArray().put("insider:read").put("insider:review"));
        check(!Insider.canWrite(server.writer.session));
        check(server.api.suggestionCount("sample") == 2);
        Suggestions pending = server.api.suggestions("sample");
        check(pending.comments.size() == 1 && pending.open.size() == 2);
        check(Suggestions.name(pending.open.get(0)).equals("Alex"));
        Suggestions left = server.api.decide(pending, 1, false);
        check(left.open.size() == 1 && left.draft.getString("markdown").equals("First line."));
        server.merged = "New opening.\n\nAnother edit survived.";
        server.loseReply = true;
        Suggestions accepted = server.api.decide(left, 0, true);
        check(accepted.draft.getString("markdown").equals(server.merged) && accepted.open.isEmpty());
        check(accepted.draft.getString("title").equals("Updated title"));
        check(server.posts == 2 && server.writer.updates == 0 && server.api.suggestionCount("sample") == 0);
        check(!accepted.draft.getString("version").equals(VERSION));
    }

    private static void conflicts() throws Exception {
        Reviews server = new Reviews();
        Suggestions pending = server.api.suggestions("sample");
        server.writer.article.put("updated_at","2026-12-19T13:02:06Z");
        fails(() -> server.api.decide(pending, 0, true), "changed");
        server.entries.getJSONObject(0).put("version", 5);
        fails(() -> server.api.decide(pending, 0, false), "changed");
        server.conflict = 409;
        fails(() -> server.api.decide(pending, 1, true), "conflict");
        server.conflict = 403;
        fails(() -> server.api.decide(pending, 1, false), "not allow");
        server.conflict = 0;
        server.noChange = true;
        fails(() -> server.api.decide(pending, 1, false), "unconfirmed");
        check(server.posts == 5 && server.api.suggestionCount("sample") == 2);
        server.noChange = false;
        server.failReadback = true;
        fails(() -> server.api.decide(pending, 1, false), "declined");
        server.failReadback = false;
        check(server.api.suggestionCount("sample") == 1);
        server.writer.article.getJSONObject("permissions").put("review", false);
        fails(() -> server.api.suggestions("sample"), "no longer available");
        server.writer.article.getJSONObject("permissions").put("review", true);
        server.writer.article.getJSONArray("authors").getJSONObject(0).put("id", "another");
        fails(() -> server.api.suggestions("sample"), "no longer available");
        fails(() -> server.api.suggestions("local:test"), "Invalid");
        check(!Suggestions.available(Writing.blank(server.writer.session)));
    }

    private static void diffs() throws Exception {
        JSONObject base = content("Original","Old","One\r\nTwo\r\nThree\r\nFour");
        JSONObject after = content("Heading","","One\n2\nThree\nFour\n");
        JSONObject item = proposal("a","A",base,after);
        var diff = new Suggestions.Comparison(base,item);
        check(!diff.older && diff.changes.size() == 4);
        check(diff.changes.get(0).label.equals("Title") && diff.changes.get(1).after.isEmpty());
        check(diff.changes.get(2).before.equals("Two") && diff.changes.get(2).after.equals("2"));
        check(diff.changes.get(3).before == null && diff.changes.get(3).after.isEmpty());
        check(new Suggestions.Comparison(after,item).older);
        JSONObject many = content("Heading","","old\n".repeat(1500));
        JSONObject replacement = content("Heading","","🙂\n".repeat(1500));
        diff = new Suggestions.Comparison(many, proposal("b","B",many,replacement));
        check(diff.changes.size() == 1 && diff.changes.get(0).after.contains("🙂"));
    }

    private static void threads() throws Exception {
        Reviews server = new Reviews();
        Suggestions start = server.api.suggestions("sample");
        fails(() -> server.api.comment(start, "c1", " "), "first");
        fails(() -> server.api.comment(start, "c1", "🙂".repeat(2501)), "Shorten");
        fails(() -> server.api.comment(start, "wrong", "Reply"), "Refresh");
        check(server.posts == 0);
        server.loseReply = true;
        server.failReadback = true;
        fails(() -> server.api.comment(start, "c1", "  Thanks!\u3000"), "confirm");
        server.failReadback = false;
        Suggestions replied = server.api.comment(start, "c1", "  Thanks!\u3000", true);
        check(replied.threads.get("c1").size() == 2 && server.posts == 1);
        check(replied.comments.get(1).getString("body").equals("Thanks!"));
        server.noChange = true;
        fails(() -> server.api.comment(replied, "c1", "Thanks!"), "confirm");
        server.noChange = false;
        Suggestions resolved = server.api.comment(replied, "c1", null);
        check(resolved.comments.get(0).getBoolean("resolved"));
        Suggestions reopened = server.api.comment(resolved, "c1", null);
        check(!reopened.comments.get(0).getBoolean("resolved"));
        check(server.api.comment(reopened, "", "New thread").threads.size() == 2);
        server.writer.article.getJSONArray("authors").getJSONObject(0).put("id","another");
        server.writer.article.getJSONObject("permissions").put("review",false);
        Suggestions discussion = server.api.discussion("sample");
        fails(() -> server.api.comment(discussion, "c1", null), "resolve");
        check(server.api.comment(discussion, "c1", "More").threads.get("c1").size() == 3);
        check(server.posts == 6);
    }

    private static void versionsAndSubmission() throws Exception {
        Reviews server = new Reviews();
        JSONObject original = content("Old headline", "Subtitle", "Original body.");
        server.versions.put(new JSONObject().put("id","old").put("content",original));
        server.versions.put(new JSONObject().put("id","now").put("content",content("An article","","First line.")));
        server.writer.article.put("version","2026-12-19T10:12:34.123456000Z");
        Suggestions shown = server.api.suggestions("sample");
        check(shown.versions.get(0).getString("id").equals("now"));
        fails(() -> server.api.restore(shown, shown.versions.get(0)), "matches");
        fails(() -> server.api.submitForReview(Writing.pending(shown.draft,"Edit","","New")), "Save");
        check(server.posts == 0);
        check("PATCH".equals(Api.method(COLLECTION + "/review","{}",VERSION)));
        server.conflict = 412;
        fails(() -> server.api.submitForReview(shown.draft), "changed");
        fails(() -> server.api.restore(shown, shown.versions.get(1)), "changed");
        server.conflict = 0;
        server.noChange = true;
        fails(() -> server.api.submitForReview(shown.draft), "unconfirmed");
        fails(() -> server.api.restore(shown, shown.versions.get(1)), "unconfirmed");
        server.noChange = false;
        server.loseReply = true;
        JSONObject restored = server.api.restore(shown, shown.versions.get(1));
        check(Suggestions.sameContent(original,restored));
        fails(() -> server.api.restore(shown, shown.versions.get(1)), "changed");
        fails(() -> server.api.submitForReview(shown.draft), "changed");
        JSONObject submitted = server.api.submitForReview(restored);
        check(submitted.getString("status").equals("in_review") && Suggestions.sameContent(restored,submitted));
        check(!Suggestions.canSubmit(submitted));
        check(server.posts == 7 && server.writer.updates == 0);
    }

    public static void main(String[] args) throws Exception {
        diffs();
        decisions();
        conflicts();
        threads();
        versionsAndSubmission();
        System.out.println("Incoming suggestions passed (diffs, decisions, permissions, stale versions, response recovery).");
        System.out.println("Editorial workflow passed (threads, history, restore, conditional submission and response recovery).");
    }
}
