package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A live review snapshot. Never store other authors' proposals in the writing cache. */
final class Suggestions {
    final JSONObject draft;
    final List<JSONObject> open;
    final List<JSONObject> comments = new ArrayList<>();
    final Map<String, List<JSONObject>> threads = new LinkedHashMap<>();
    final List<JSONObject> versions = new ArrayList<>();

    static boolean available(JSONObject draft) {
        return draft.optBoolean("mine") && draft.optBoolean("editable")
                && draft.optBoolean("can_review", true)
                && !draft.optString("id").startsWith("local:") && draft.has("publication_version");
    }

    static List<JSONObject> pending(JSONObject history) throws Exception {
        List<JSONObject> open = new ArrayList<>();
        JSONArray entries = history.optJSONArray("suggestions");
        for (int i = 0; entries != null && i < entries.length(); i++) {
            JSONObject item = entries.getJSONObject(i);
            if ("open".equals(item.getString("state"))) open.add(item);
        }
        return open;
    }

    Suggestions(JSONObject draft, JSONObject history) throws Exception {
        this.draft = draft;
        open = pending(history);
        JSONArray entries = history.optJSONArray("comments");
        for (int i = 0; entries != null && i < entries.length(); i++) {
            JSONObject item = entries.getJSONObject(i);
            comments.add(item);
            String id = item.optString("id"), root = item.optString("thread_id", id);
            List<JSONObject> thread = threads.computeIfAbsent(root, key -> new ArrayList<>());
            if (root.equals(id)) thread.add(0, item);
            else thread.add(item);
        }
        entries = history.optJSONArray("versions");
        // Preserve the server's sequence even for saves with equal timestamps.
        if (entries != null) for (int i = entries.length() - 1; i >= 0; i--)
            versions.add(entries.getJSONObject(i));
    }

    static boolean canSubmit(JSONObject draft) {
        return available(draft) && !draft.has("local_modified") && "draft".equals(draft.optString("status"))
                && !draft.optString("version").isEmpty();
    }

    static boolean sameContent(JSONObject first, JSONObject second) throws Exception {
        for (String field : new String[]{"title", "subtitle", "markdown"})
            if (!Comparison.normalize(first.getString(field)).equals(Comparison.normalize(second.getString(field))))
                return false;
        return true;
    }

    boolean canResolve(JSONObject root, String person) {
        JSONObject author = root.optJSONObject("author");
        return draft.optBoolean("manage_comments") || (author != null && !person.isEmpty()
                && person.equals(author.optString("id")));
    }

    JSONObject commentCommand(String rootId, String text, String person) throws Exception {
        JSONObject root = null;
        if (!rootId.isEmpty()) {
            List<JSONObject> thread = threads.get(rootId);
            if (thread == null || !rootId.equals(thread.get(0).optString("id")))
                throw new Exception("Refresh comments to find this thread.");
            root = thread.get(0);
        }
        if (text == null) {
            if (root == null || !canResolve(root, person)) throw new Exception("You can’t resolve this thread.");
            return new JSONObject().put("action", root.optBoolean("resolved") ? "reopen" : "resolve").put("id", rootId);
        }
        // Match the server's Unicode whitespace handling for handwriting input.
        String body = text.replaceAll("^[\\p{Z}\\s\\u0085]+|[\\p{Z}\\s\\u0085]+$", "");
        if (body.isEmpty()) throw new Exception("Write a comment first.");
        if (body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 10000)
            throw new Exception("Shorten this comment to send it.");
        JSONObject command = new JSONObject().put("action", "comment").put("body", body);
        if (root != null) command.put("thread_id", rootId);
        return command;
    }

    boolean confirms(JSONObject command, String person, Suggestions before) throws Exception {
        if (!"comment".equals(command.getString("action"))) {
            String id = command.getString("id");
            List<JSONObject> thread = threads.get(id);
            return thread != null && id.equals(thread.get(0).optString("id"))
                    && thread.get(0).getBoolean("resolved") == "resolve".equals(command.getString("action"));
        }
        String root = command.optString("thread_id");
        for (JSONObject comment : comments) {
            String id = comment.optString("id");
            if (id.isEmpty() || !(root.isEmpty() ? id : root).equals(comment.optString("thread_id"))
                    || !command.getString("body").equals(comment.optString("body"))
                    || !person.equals(comment.getJSONObject("author").optString("id"))) continue;
            boolean existing = false;
            for (JSONObject old : before.comments) if (id.equals(old.optString("id"))) { existing = true; break; }
            if (!existing) return true;
        }
        return false;
    }

    JSONObject decision(int index, boolean accept) throws Exception {
        JSONObject item = open.get(index);
        String id = item.getString("id");
        long version = item.getLong("version");
        if (!available(draft) || id.isEmpty() || version < 1 || !"open".equals(item.getString("state")))
            throw new Exception("Refresh suggestions before deciding.");
        JSONObject command = new JSONObject().put("action", accept ? "accept" : "reject")
                .put("id", id).put("version", version);
        if (accept) command.put("publication_version", draft.getString("publication_version"));
        return command;
    }

    static String name(JSONObject item) {
        JSONObject author = item.optJSONObject("author");
        String name = author == null ? "" : author.optString("name").trim();
        return name.isEmpty() ? "Reviewer" : name;
    }

    static final class Change {
        final String label, before, after;
        Change(String label, String before, String after) {
            this.label = label;
            this.before = before;
            this.after = after;
        }
    }

    static final class Comparison {
        final List<Change> changes = new ArrayList<>();
        boolean older;
        Comparison(JSONObject current, JSONObject suggestion) throws Exception {
            this(current, suggestion.getJSONObject("base"), suggestion.getJSONObject("proposed"));
        }

        Comparison(JSONObject current, JSONObject base, JSONObject proposed) throws Exception {
            for (String field : new String[]{"title", "subtitle", "markdown"}) {
                String before = normalize(base.getString(field)), after = normalize(proposed.getString(field));
                if (!before.equals(normalize(current.getString(field)))) older = true;
                if (before.equals(after)) continue;
                if ("markdown".equals(field)) compareLines(before.split("\n", -1), after.split("\n", -1));
                else changes.add(new Change("title".equals(field) ? "Title" : "Subtitle", before, after));
            }
        }

        private static String normalize(String text) { return text.replace("\r\n", "\n"); }

        // Use the same line alignment and limit as Insider. A large replacement
        // is still shown in full, without allocating a quadratic table for it.
        private void compareLines(String[] a, String[] b) {
            int start = 0, end = a.length, next = b.length;
            while (start < end && start < next && a[start].equals(b[start])) start++;
            while (end > start && next > start && a[end-1].equals(b[next-1])) { end--; next--; }
            int n = end-start, m = next-start;
            if (n == 0 || m == 0 || (long)n*m > 1_000_000) {
                block(a, start, end, b, start, next);
                return;
            }
            int width = m + 1;
            int[] lengths = new int[(n+1)*width];
            for (int i = n-1; i >= 0; i--) {
                for (int j = m-1; j >= 0; j--) {
                    int pos = i*width+j;
                    lengths[pos] = a[start+i].equals(b[start+j]) ? lengths[pos+width+1]+1
                            : Math.max(lengths[pos+1], lengths[pos+width]);
                }
            }
            int i = 0, j = 0;
            while (i < n || j < m) {
                if (i < n && j < m && a[start+i].equals(b[start+j])) { i++; j++; continue; }
                int left = i, right = j;
                while (i < n || j < m) {
                    if (i < n && j < m && a[start+i].equals(b[start+j])) break;
                    int pos = i*width+j;
                    if (j < m && (i == n || lengths[pos+1] > lengths[pos+width])) j++;
                    else i++;
                }
                block(a, start+left, start+i, b, start+right, start+j);
            }
        }

        private void block(String[] a, int from, int to, String[] b, int start, int end) {
            String label = from == to ? (from == a.length ? "End of article" : "Before line " + (from+1))
                    : to == from+1 ? "Line " + to : "Lines " + (from+1) + "–" + to;
            changes.add(new Change(label, lines(a, from, to), lines(b, start, end)));
        }

        // Distinguish an inserted/removed blank line from an absent side.
        private static String lines(String[] source, int start, int end) {
            if (start == end) return null;
            StringBuilder result = new StringBuilder(source[start]);
            for (int i = start+1; i < end; i++) result.append('\n').append(source[i]);
            return result.toString();
        }
    }
}
