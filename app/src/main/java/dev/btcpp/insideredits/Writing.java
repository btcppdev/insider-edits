package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONObject;
import java.time.Instant;
import java.util.UUID;

/** Unsent author text stays separate from downloaded snapshots and review notes. */
final class Writing {
    static JSONObject blank(JSONObject session) throws Exception {
        return new JSONObject().put("id", "local:" + UUID.randomUUID())
                .put("mine", true).put("editable", true).put("status", "draft")
                .put("created_at", Instant.now().toString()).put("authors_label", session.getString("name"))
                .put("title", "").put("subtitle", "").put("markdown", "");
    }

    static JSONObject pending(JSONObject base, String title, String subtitle, String markdown) throws Exception {
        return new JSONObject(base, new String[]{"id", "version", "publication_version", "created_at",
                "status", "mine", "editable", "can_review", "authors_label"})
                .put("title", title).put("subtitle", subtitle).put("markdown", markdown)
                .put("local_modified", Instant.now().toString());
    }

    // Both representations are flat records. A timestamp alone isn't a text
    // edit, but a permission or status change must still reach the vault.
    private static boolean unchanged(JSONObject previous, JSONObject next) throws Exception {
        if (previous == next) return true;
        if (previous == null || next == null || previous.length() != next.length()) return false;
        for (var keys = next.keys(); keys.hasNext();) {
            String field = keys.next().toString();
            if (!previous.has(field)) return false;
            if (!field.equals("local_modified") && !previous.get(field).equals(next.get(field))) return false;
        }
        return true;
    }

    // Replace the working copy and its server snapshot in one atomic vault write.
    static void store(JSONObject cache, String key, JSONObject local, JSONObject saved, Insider.Save save) throws Exception {
        JSONObject previous = cache.optJSONObject("writing");
        JSONArray drafts = cache.getJSONArray("drafts");
        if (unchanged(previous == null ? null : previous.optJSONObject(key), local)) {
            if (saved == null) return;
            for (int i = 0; i < drafts.length(); i++) {
                JSONObject entry = drafts.getJSONObject(i);
                if (key.equals(entry.optString("id")) && unchanged(entry, saved)) return;
            }
        }
        JSONObject writing = new JSONObject();
        if (previous != null) {
            for (var keys = previous.keys(); keys.hasNext();) {
                String existing = keys.next().toString();
                if (!existing.equals(key)) writing.put(existing, previous.get(existing));
            }
        }
        if (local != null) writing.put(local.getString("id"), local);
        JSONArray changed = null;
        if (saved != null) {
            changed = new JSONArray().put(saved);
            for (int i = 0; i < drafts.length(); i++) {
                JSONObject entry = drafts.getJSONObject(i);
                if (!saved.getString("id").equals(entry.getString("id"))) changed.put(entry);
            }
        }
        try {
            cache.put("writing", writing.length() == 0 ? null : writing);
            if (changed != null) cache.put("drafts", changed);
            save.run();
        } catch (Exception e) {
            cache.put("writing", previous).put("drafts", drafts);
            throw e;
        }
    }

    private Writing() {}
}
