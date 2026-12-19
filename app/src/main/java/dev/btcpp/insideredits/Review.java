package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

final class Review {
    static boolean locked(JSONObject review) {
        return review.optBoolean("submitted") || review.optInt("sent") > 0 || review.has("attempt");
    }

    // Discard legacy pen data on opening this workspace. Keep text and upload
    // checkpoints until Insider has acknowledged every command.
    static boolean pruneReviews(JSONObject cache) throws JSONException {
        boolean changed = cache.remove("private_ink") != null;
        JSONObject reviews = cache.getJSONObject("reviews");
        JSONArray keys = reviews.names(); // Includes older snapshots filed under a review UUID.
        if (keys == null) return changed;
        for (int i = 0; i < keys.length(); i++) {
            String key = keys.getString(i);
            JSONObject item = reviews.optJSONObject(key);
            if (item == null) continue;
            if (item.optBoolean("submitted")) {
                reviews.remove(key);
                changed = true;
            } else if (item.remove("strokes") != null) {
                if (!locked(item) && notes(item).length() == 0) reviews.remove(key);
                changed = true;
            }
        }
        return changed;
    }

    static JSONArray notes(JSONObject review) {
        JSONArray result = new JSONArray();
        // Older local workspaces can also contain confirmed transcriptions.
        for (String key : new String[]{"notes", "converted_notes"}) {
            JSONArray source = review.optJSONArray(key);
            if (source != null) {
                for (int i = 0; i < source.length(); i++) result.put(source.optJSONObject(i));
            }
        }
        return result;
    }

    // Older reviews have no note IDs. Assign them locally before opening any
    // editors, including for converted notes and identical insertions.
    static void identifyNotes(JSONArray notes) throws JSONException {
        HashSet<String> seen = new HashSet<>();
        for (int i = 0; i < notes.length(); i++) {
            JSONObject note = notes.getJSONObject(i);
            String id = note.optString("local_id");
            if (id.isEmpty() || !seen.add(id)) {
                id = UUID.randomUUID().toString();
                note.put("local_id", id);
                seen.add(id);
            }
        }
    }

    static boolean sameNote(JSONObject a, JSONObject b) {
        if (a == null || b == null) return false;
        String id = a.optString("local_id");
        return a == b || (!id.isEmpty() && id.equals(b.optString("local_id")));
    }

    static List<Manuscript.Row> layout(JSONObject review) throws JSONException {
        String source = review.getString("markdown");
        List<Manuscript.Row> rows = Manuscript.rows(source);
        if (!Manuscript.LAYOUT.equals(review.optString("layout"))) {
            JSONArray notes = notes(review);
            for (int i = 0; i < notes.length(); i++)
                locate(notes.getJSONObject(i), source, rows);
            review.put("layout", Manuscript.LAYOUT);
        }
        return rows;
    }

    static void locate(JSONObject note, String source, List<Manuscript.Row> rows) throws JSONException {
        int line = note.optInt("line", 1);
        int start = note.optInt("start", -1);
        if (start < 0 && !note.optString("quote").isEmpty()) {
            try { start = Manuscript.anchor(source, line, note.optString("quote")); }
            catch (Exception ignored) { /* Unconfirmed wording can still point to a source line. */ }
        }
        int row = Manuscript.rowFor(rows, line, start);
        note.put("page", Math.max(0, row) / Manuscript.ROWS);
    }

    static boolean changesText(String kind) {
        return kind.equals("Insert") || kind.equals("Replace") || kind.equals("Delete");
    }

    static boolean atEnd(JSONObject note) {
        return "Insert".equals(note.optString("kind")) && "end".equals(note.optString("position"));
    }

    static JSONObject appendNote(String source, String wording, String message, boolean confirm) throws Exception {
        if (confirm && wording.trim().isEmpty()) throw new Exception("Write some text before confirming.");
        int line = 1;
        for (int i = 0; i < source.length(); i++) if (source.charAt(i) == '\n') line++;
        return new JSONObject().put("kind", "Insert").put("position", "end")
                .put("start", source.length()).put("line", line).put("quote", "")
                .put("replacement", wording).put("text", message.trim()).put("confirmed", confirm);
    }

    // Supply only the missing paragraph breaks, preserving the author's Markdown and typed spacing.
    private static String paragraphBreak(StringBuilder draft, String text) {
        int breaks = 0;
        int i = draft.length();
        while (i > 0 && Character.isWhitespace(draft.charAt(i - 1))) {
            if (draft.charAt(--i) == '\n') breaks++;
        }
        if (i == 0) return "";
        for (i = 0; i < text.length() && Character.isWhitespace(text.charAt(i)); i++)
            if (text.charAt(i) == '\n') breaks++;
        return breaks >= 2 ? "" : breaks == 1 ? "\n" : "\n\n";
    }

    // Joining wraps is explicit. Otherwise keep line breaks and Markdown exactly as entered.
    static String oneLine(String value) {
        return value.replaceAll("[ \\t]*[\\r\\n][\\r\\n \\t]*", " ");
    }

    static String insertion(String quote, String added, boolean before) {
        String left = before ? added : quote, right = before ? quote : added;
        boolean space = !left.isEmpty() && !right.isEmpty()
                && (Character.isLetterOrDigit(left.codePointBefore(left.length()))
                    || "*_`~)]".indexOf(left.charAt(left.length() - 1)) >= 0)
                && (Character.isLetterOrDigit(right.codePointAt(0))
                    || "*_`~[(".indexOf(right.charAt(0)) >= 0);
        return left + (space ? " " : "") + right;
    }

    // The input method commits ordinary text. Keep just that text in a local
    // note, including the fragment needed to reopen a before/after insertion.
    static JSONObject prepareNote(JSONObject previous, String source, int line, String quote,
                                  String kind, String wording, String position, String message,
                                  boolean confirm) throws Exception {
        JSONObject note = new JSONObject(previous.toString());
        if (line != previous.optInt("line") || !quote.equals(previous.optString("quote"))) note.remove("start");
        Manuscript.anchor(source, line, confirm ? quote : "", note.optInt("start", -1));
        note.remove("position");
        note.remove("fragment");
        String next = "";
        if (kind.equals("Replace") || kind.equals("Insert")) {
            next = wording;
            if (kind.equals("Insert") && !position.equals("full")) {
                note.put("position", position).put("fragment", wording);
                next = insertion(quote, wording, position.equals("before"));
            }
        }
        message = message.trim();
        if (confirm) {
            if (changesText(kind) && quote.isEmpty()) throw new Exception("Select the passage to change.");
            if ((kind.equals("Replace") || kind.equals("Insert")) && (wording.isEmpty() || next.equals(quote)))
                throw new Exception("Write the new wording before confirming.");
            if (!changesText(kind) && !kind.equals("Stet") && message.isEmpty())
                throw new Exception("Write a comment for the author.");
        }
        return note.put("kind", kind).put("line", line).put("quote", quote)
                .put("replacement", next).put("text", message).put("question", "").put("confirmed", confirm);
    }

    static final class Plan {
        final List<JSONObject> commands = new ArrayList<>();
        final StringBuilder diff = new StringBuilder();
    }

    static final class Edit {
        final JSONObject note;
        int start, end;
        final String replacement;
        int newStart;

        Edit(JSONObject note, int start) throws Exception {
            this.note = note;
            String quote = note.getString("quote");
            String next = note.getString("kind").equals("Delete") ? "" : note.getString("replacement");
            if (quote.isEmpty() || (next.isEmpty() && !note.getString("kind").equals("Delete")))
                throw new Exception("Check the quoted passage and replacement on line " + note.optInt("line") + ".");
            if (next.equals(quote)) throw new Exception("The proposed wording on line " + note.optInt("line") + " is unchanged.");
            int end = start + quote.length();
            // An insertion only owns the new characters. The anchor word stays editable.
            if ("Insert".equals(note.optString("kind"))) {
                if ("before".equals(note.optString("position")) && next.endsWith(quote)) {
                    end = start;
                    next = next.substring(0, next.length() - quote.length());
                } else if ("after".equals(note.optString("position")) && next.startsWith(quote)) {
                    start = end;
                    next = next.substring(quote.length());
                }
            }
            this.start = start;
            this.end = end;
            this.replacement = next;
        }

        int newEnd() { return newStart + replacement.length(); }
        int textStart() { return atEnd(note) ? newEnd() - note.optString("replacement").length() : newStart; }
        boolean strike() { return note.optBoolean("strike") && "Delete".equals(note.optString("kind")); }

        Edit(JSONObject note, int end, String separator) throws Exception {
            this.note = note;
            this.start = this.end = end;
            String text = note.getString("replacement");
            if (note.optInt("start", -1) != end || !note.getString("quote").isEmpty() || text.trim().isEmpty())
                throw new Exception("Check the text added at the end of the article.");
            replacement = separator + text;
        }
    }

    static final class Hunk {
        final int line, start, newStart;
        final String before, after;
        final List<Edit> edits;

        Hunk(int start, int newStart, String before, String after, List<Edit> edits) {
            this.start = start;
            this.newStart = newStart;
            this.before = before;
            this.after = after;
            this.edits = edits;
            this.line = edits.get(0).note.optInt("line");
        }
    }

    /** One projection for the reader, the diff and the Insider payload. Never change the saved source. */
    static final class Revision {
        final String source, markdown;
        final List<Edit> edits = new ArrayList<>();
        final List<Hunk> hunks = new ArrayList<>();

        Revision(String source, JSONArray notes) throws Exception {
            this.source = source;
            List<JSONObject> additions = new ArrayList<>();
            for (int i = 0; i < notes.length(); i++) {
                JSONObject note = notes.getJSONObject(i);
                if (!note.optBoolean("confirmed") || !changesText(note.optString("kind"))) continue;
                if (atEnd(note)) {
                    additions.add(note);
                    continue;
                }
                int start = Manuscript.anchor(source, note.getInt("line"), note.getString("quote"), note.optInt("start", -1));
                edits.add(new Edit(note, start));
            }
            edits.sort(Comparator.comparingInt((Edit e) -> e.start).thenComparingInt(e -> e.end));
            joinStrikes();
            int cursor = 0;
            StringBuilder proposed = new StringBuilder();
            for (int i = 0; i < edits.size();) {
                int first = i;
                int begin = source.lastIndexOf('\n', edits.get(i).start - 1) + 1;
                proposed.append(source, cursor, begin);
                int after = proposed.length();
                cursor = begin;
                int end;
                do {
                    Edit edit = edits.get(i++);
                    if (edit.start < cursor) throw new Exception("Two edits overlap. Edit the existing change in Notes or select a shorter passage.");
                    proposed.append(source, cursor, edit.start);
                    edit.newStart = proposed.length();
                    proposed.append(edit.replacement);
                    cursor = edit.end;
                    end = source.indexOf('\n', cursor);
                    if (end < 0) end = source.length();
                } while (i < edits.size() && edits.get(i).start <= end);
                proposed.append(source, cursor, end);
                cursor = end;
                hunks.add(new Hunk(begin, after, source.substring(begin, end), proposed.substring(after),
                        new ArrayList<>(edits.subList(first, i))));
            }
            proposed.append(source, cursor, source.length());
            // Apply after anchored edits, even when the last word was changed or removed.
            for (JSONObject note : additions) {
                String text = note.getString("replacement");
                Edit edit = new Edit(note, source.length(), paragraphBreak(proposed, text));
                edit.newStart = proposed.length();
                proposed.append(edit.replacement);
                edits.add(edit);
                hunks.add(new Hunk(edit.start, edit.textStart(), "", text, Collections.singletonList(edit)));
            }
            markdown = proposed.toString();
        }

        // Choose separators after sorting, so adjacent strikes can be undone independently.
        // Keep the stored quote verbatim in case a deletion is changed to a replacement.
        private void joinStrikes() {
            for (int i = 0; i < edits.size(); i++) {
                Edit first = edits.get(i);
                if (!first.strike()) continue;
                int left = i == 0 ? 0 : edits.get(i - 1).end;
                Edit last = first;
                while (i + 1 < edits.size()) {
                    Edit next = edits.get(i + 1);
                    if (!next.strike() || next.start != last.end + 1 || source.charAt(last.end) != ' ') break;
                    last.end++;
                    last = next;
                    i++;
                }
                int right = i + 1 == edits.size() ? source.length() : edits.get(i + 1).start;
                if (last.end < right && source.charAt(last.end) == ' ' &&
                        (first.start == 0 || Character.isWhitespace(source.charAt(first.start - 1)))) {
                    last.end++;
                } else if (first.start > left && source.charAt(first.start - 1) == ' ' &&
                        (last.end == source.length() || "\r\n.,!?;:".indexOf(source.charAt(last.end)) >= 0)) {
                    first.start--;
                }
            }
        }

        int toDraft(int original) {
            int delta = 0;
            for (Edit e : edits) {
                if (original < e.start) break;
                if (original < e.end) return e.newStart;
                delta = e.newEnd() - e.end;
            }
            return original + delta;
        }

        int toSource(int draft) {
            int delta = 0;
            for (Edit e : edits) {
                if (draft < e.newStart) break;
                if (draft < e.newEnd()) return e.start;
                delta = e.end - e.newEnd();
            }
            return draft + delta;
        }

        // Reopen a touched edit instead of guessing a new anchor in proposed text.
        JSONObject touched(int start, int end) {
            // Painting queries this for every character. Edits are in output
            // order and disjoint, including zero-length deletions.
            int lo = 0, hi = edits.size();
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (edits.get(mid).newEnd() <= start) lo = mid + 1;
                else hi = mid;
            }
            return lo < edits.size() && edits.get(lo).newStart < end ? edits.get(lo).note : null;
        }
    }

    private static void limit(String value, int bytes, String label) throws Exception {
        if (value.getBytes(StandardCharsets.UTF_8).length > bytes)
            throw new Exception(label + " exceeds Insider’s limit of " + bytes + " bytes.");
    }

    // Build and validate the complete plan before sending anything. Every offset refers
    // to the original Markdown. Insider takes complete proposed content in one suggestion.
    static List<JSONObject> commands(JSONObject review) throws Exception {
        return plan(review).commands;
    }

    static Plan plan(JSONObject review) throws Exception {
        String source = review.getString("markdown");
        Plan plan = new Plan();
        List<JSONObject> commands = plan.commands;
        StringBuilder explanation = new StringBuilder();
        JSONArray notes = notes(review);
        if (notes.length() == 0) throw new Exception("Add a comment or suggestion.");
        for (int i = 0; i < notes.length(); i++) {
            JSONObject note = notes.getJSONObject(i);
            if (!note.optBoolean("confirmed")) throw new Exception("Confirm each note before sending.");
            String kind = note.getString("kind"), quote = note.getString("quote");
            String message = note.getString("text").trim();
            int line = note.getInt("line");
            if (changesText(kind)) {
                if (!message.isEmpty()) {
                    if (explanation.length() > 0) explanation.append('\n');
                    if (atEnd(note)) explanation.append("End of article");
                    else explanation.append("Line ").append(line);
                    explanation.append(" · ").append(kind).append(" — ").append(message);
                }
            } else {
                Manuscript.anchor(source, line, quote, note.optInt("start", -1));
                if (!kind.equals("Stet") && message.isEmpty()) throw new Exception("Add a comment on line " + line + ".");
                String body = "Line " + line + " · " + kind + (message.isEmpty() ? "" : " — " + message);
                if (!note.optString("replacement").isEmpty()) body += "\nSuggested wording: " + note.optString("replacement");
                limit(body, 10000, "Comment on line " + line);
                limit(quote, 4000, "Quote on line " + line);
                commands.add(new JSONObject().put("action", "comment").put("field", "markdown")
                        .put("quote", normalize(quote)).put("body", body));
            }
        }
        Revision revision = new Revision(source, notes);
        if (!revision.edits.isEmpty()) {
            for (Hunk hunk : revision.hunks) {
                if (plan.diff.length() > 0) plan.diff.append("\n\n");
                if (hunk.before.isEmpty()) plan.diff.append("End of article");
                else plan.diff.append("Line ").append(hunk.line).append("\n− ").append(display(hunk.before, "− "));
                plan.diff.append("\n+ ").append(display(hunk.after, "+ "));
            }
            String markdown = normalize(revision.markdown);
            if (markdown.equals(normalize(source))) throw new Exception("Your combined edits leave the article unchanged.");
            limit(markdown, 512 << 10, "Proposed article");
            limit(explanation.toString(), 4000, "Combined suggestion notes");
            JSONObject content = new JSONObject().put("title", review.getString("title"))
                    .put("subtitle", review.optString("subtitle")).put("markdown", markdown);
            JSONObject suggestion = new JSONObject().put("action", "suggest")
                    .put("content", content).put("note", explanation.toString())
                    .put("publication_version", review.getString("publication_version"));
            limit(suggestion.toString(), 1 << 20, "Suggestion");
            commands.add(0, suggestion);
        }
        return plan;
    }

    private static String display(String lines, String prefix) {
        return normalize(lines).replace("\r", "").replace("\n", "\n" + prefix);
    }
    private static String normalize(String value) { return value.replace("\r\n", "\n"); }

    static int matches(JSONObject history, JSONObject command, String person) throws Exception {
        boolean suggest = command.getString("action").equals("suggest");
        JSONArray entries = history.getJSONArray(suggest ? "suggestions" : "comments");
        int count = 0;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            if (!person.equals(entry.getJSONObject("author").getString("id"))) continue;
            if (suggest) {
                JSONObject proposed = entry.getJSONObject("proposed"), content = command.getJSONObject("content");
                if (entry.optString("note").equals(command.getString("note"))
                        && proposed.getString("markdown").equals(content.getString("markdown"))
                        && proposed.getString("title").equals(normalize(content.getString("title")))
                        && proposed.getString("subtitle").equals(normalize(content.getString("subtitle")))) count++;
            } else if (entry.optString("suggestion_id").isEmpty() && "markdown".equals(entry.optString("field"))
                    && entry.optString("quote").equals(command.getString("quote"))
                    && entry.getString("body").equals(command.getString("body"))) count++;
        }
        return count;
    }

    private Review() {}
}
