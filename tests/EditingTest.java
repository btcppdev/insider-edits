package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONObject;

public final class EditingTest {
    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }

    private static Reading read(String source, JSONArray notes) throws Exception {
        return new Reading(new Review.Revision(source, notes), true);
    }

    private static JSONObject change(String source, int at, String quote, String kind, String text, String placement) throws Exception {
        int line = source.substring(0, at).split("\n", -1).length;
        JSONObject note = new JSONObject().put("line", line).put("start", at).put("quote", quote);
        return Review.prepareNote(note, source, line, quote, kind, text, placement, "", true);
    }

    static ProofMark.Stroke stroke(float... xy) {
        ProofMark.Stroke points = new ProofMark.Stroke();
        for (int i = 0; i < xy.length; i += 2)
            points.add(Manuscript.LEFT + xy[i] * ProofMark.CELL, Manuscript.TOP + xy[i+1], .5f);
        return points;
    }

    private static ProofMark.Stroke oval(float left, float right, float top, float bottom, double turns) {
        float[] xy = new float[66];
        for (int i = 0; i <= 32; i++) {
            double angle = i * turns * Math.PI / 16;
            xy[2 * i] = (float) (left + (right - left) * (1 + Math.cos(angle)) / 2);
            xy[2 * i + 1] = (float) (top + (bottom - top) * (1 + Math.sin(angle)) / 2);
        }
        return stroke(xy);
    }

    private static void circles() throws Exception {
        ProofMark.Stroke repeated = new ProofMark.Stroke();
        for (int i = 0; i < 10001; i++) repeated.add(i, i + 1, .7f);
        equal(10000, repeated.length());
        equal(9999f, repeated.x(9999));
        equal(10000f, repeated.y(9999));
        equal(.7f, repeated.pressure(9999));
        repeated.clear();
        equal(0, repeated.length());
        repeated.add(1, 2, .5f);
        equal(1f, repeated.x(0));
        equal(.5f, repeated.pressure(0));
        String source = "🙂 fish, two **fish**.";
        Reading r = read(source, new JSONArray());
        ProofMark.Stroke loop = oval(12, 16, -35, 9, 1);
        ProofMark mark = ProofMark.read(r, 0, loop);
        equal(true, mark.circled);
        equal("Comment", mark.kind);
        equal("fish", mark.selection.quote);
        equal(source.lastIndexOf("fish"), r.passage(mark.selection, mark.kind, false).start);
        // A slightly open loop in the other direction. Both partial words expand.
        mark = ProofMark.read(r, 0, oval(8.7f, 15, -33, 7, -.91));
        equal("two fish", mark.selection.quote);
        equal(false, ProofMark.read(r, 0, stroke(3,-10, 3,-10)).circled);
        equal(true, ProofMark.read(r, 0, oval(23, 30, -37, 10, 1)) == null);
        equal(true, ProofMark.read(r, 0, oval(2, 8, 2, 26, 1)) == null);
        equal(true, ProofMark.read(r, 0, stroke(2,-13, 5,-34, 8,-13, 5,-34, 2,-13)) == null);
        equal(true, ProofMark.read(r, 0, oval(2, 8, -30, 5, .65)) == null);
        // The bounding box includes "a" and "x", but the tilted outline misses both.
        r = read("a big dog\nx", new JSONArray());
        mark = ProofMark.read(r, 0, stroke(-1,-30, 6,-39, 10,42, 6,40, -1,-30));
        equal("big dog", mark.selection.quote);
        String lines = "A neat phrase\n\nlast few words";
        r = read(lines, new JSONArray());
        equal(lines, ProofMark.read(r, 0, oval(-2, 17, -43, 117, 1)).selection.quote);
        String wrap = "A miner building a block has a long list of transactions to choose from.";
        r = read(wrap, new JSONArray());
        equal(2, r.rows.size());
        equal(wrap, ProofMark.read(r, 0, oval(-3.5f, 43.5f, -38, 62, -1)).selection.quote);
        r = read("skip\n".repeat(Manuscript.ROWS) + "last page", new JSONArray());
        mark = ProofMark.read(r, 1, oval(0, 4, -34, 8, 1));
        equal(Manuscript.ROWS + 1, mark.selection.line);
        equal("last", mark.selection.quote);
    }

    private static void circleOnEdits() throws Exception {
        String source = "A blue sky.";
        for (String kind : new String[]{"Replace", "Insert"}) {
            JSONObject edit = change(source, 2, "blue", kind, "clear", "before");
            JSONArray notes = new JSONArray().put(edit);
            Reading r = read(source, notes);
            ProofMark mark = ProofMark.read(r, 0, oval(2, 7, -34, 8, 1));
            equal("clear", mark.selection.quote);
            Manuscript.Passage original = r.passage(mark.selection, mark.kind, false);
            equal("blue", original.quote);
            JSONObject comment = Review.prepareNote(new JSONObject(), source, original.line,
                    original.quote, mark.kind, "", "", "Why this word?", true);
            JSONObject review = new JSONObject().put("markdown", source).put("notes", notes.put(comment))
                    .put("title", "Sky").put("publication_version", "version");
            var commands = Review.commands(review);
            equal(2, commands.size());
            equal(r.revision.markdown, commands.get(0).getJSONObject("content").getString("markdown"));
            equal("comment", commands.get(1).getString("action"));
            equal("blue", commands.get(1).getString("quote"));
        }
    }

    private static void gestures() throws Exception {
        String source = "A short word, and one more.";
        Reading view = read(source, new JSONArray());
        ProofMark mark = ProofMark.read(view, 0, stroke(1,19, 2,-10, 3,21));
        equal("Insert", mark.kind);
        equal("before", mark.position);
        equal("short", mark.selection.quote);
        mark = ProofMark.read(view, 0, stroke(13,16, 12,-10, 11,11));
        equal("after", mark.position);
        equal("word", mark.selection.quote);
        mark = ProofMark.read(view, 0, stroke(5,-13, 5,-12));
        equal("Comment", mark.kind);
        equal("short", mark.selection.quote);
        mark = ProofMark.read(view, 0, stroke(11,-10, 9,-12, 3,-14));
        equal("Delete", mark.kind);
        equal("short word", mark.selection.quote);
        equal("short word", view.passage(mark.selection, "Delete", true).quote);
        mark = ProofMark.read(view, 0, stroke(2,-10, 6,-12));
        equal("short", view.passage(mark.selection, "Delete", true).quote);
        JSONObject first = change(source, 2, "short", "Delete", "", "full").put("strike", true);
        JSONObject second = change(source, 8, "word", "Delete", "", "full").put("strike", true);
        equal("A word, and one more.", read(source, new JSONArray().put(first)).text);
        equal("A short, and one more.", read(source, new JSONArray().put(second)).text);
        equal("A, and one more.", read(source, new JSONArray().put(second).put(first)).text);
        equal("short", first.optString("quote"));
        equal(true, ProofMark.read(view, 0, stroke(2,6, 8,7)) == null); // underline
        equal(true, ProofMark.read(view, 0, stroke(2,-10, 7,40)) == null); // diagonal
        equal(true, ProofMark.read(view, 0, stroke(2,-10, 3,10, 4,-9)) == null); // V
        equal(true, ProofMark.read(view, 0, stroke(30,-10, 34,-10)) == null);
        view = read("This isn't a half-truth.", new JSONArray());
        equal("isn't", ProofMark.read(view, 0, stroke(6,-8, 8,-9)).selection.quote);
        equal("half-truth", ProofMark.read(view, 0, stroke(14,-8, 16,-9)).selection.quote);
    }

    private static void mappedMarkdown() throws Exception {
        String src = "# Title\n\n- **Bold** [link](https://invalid.test) and *italic*.\n> A quote\n`code`\n```sh\n# literal\n```";
        Reading r = read(src, new JSONArray());
        equal("Title\n\n• Bold link and italic.\n│ A quote\ncode\n\n# literal\n", r.text);
        equal(Reading.BOLD, r.style(r.text.indexOf("Bold")));
        equal(Reading.ITALIC, r.style(r.text.indexOf("italic")));
        equal(Reading.LINK, r.style(r.text.indexOf("link")));
        equal(Reading.CODE, r.style(r.text.indexOf("# literal")));
        int a = r.text.indexOf("Bold"), b = r.text.indexOf("link");
        Manuscript.Passage bold = new Manuscript.Passage(r.text, 3, a, a + 4);
        equal(src.indexOf("Bold"), r.passage(bold, "Replace", false).start);
        equal("**Bold**", r.passage(bold, "Delete", true).quote);
        try {
            r.passage(new Manuscript.Passage(r.text, 3, a, b + 4), "Delete", true);
            throw new AssertionError("Deleted hidden formatting");
        } catch (Exception e) { equal(true, e.getMessage().contains("Markdown")); }
        equal(src, new Reading(r.revision, false).text);
    }

    private static void edits() throws Exception {
        String src = "🙂 node and node.\r\nA second line.\nThird.";
        int first = src.indexOf("node"), last = src.lastIndexOf("node");
        JSONObject before = change(src, first, "node", "Insert", "**new**", "before");
        JSONObject replace = change(src, first, "node", "Replace", "wallet", "full");
        JSONObject after = change(src, first, "node", "Insert", "here", "after");
        JSONArray notes = new JSONArray().put(after).put(replace).put(before)
                .put(change(src, src.indexOf("second"), "second", "Replace", "changed\nextra", "full"))
                .put(change(src, last, "node", "Delete", "", "full").put("confirmed", false));
        Reading r = read(src, notes);
        equal("🙂 new wallet here and node.\r\nA changed\nextra line.\nThird.", r.text);
        int still = r.text.lastIndexOf("node");
        Manuscript.Passage second = new Manuscript.Passage(r.text, 1, still, still + 4);
        equal(last, r.passage(second, "Replace", false).start);
        equal(true, r.touched(second) == null);
        int at = r.text.indexOf("wallet");
        equal(replace, r.touched(new Manuscript.Passage(r.text, 1, at, at + 6)));
        int third = r.text.indexOf("Third");
        equal(3, r.passage(new Manuscript.Passage(r.text, 4, third, third + 5), "Comment", false).line);
        equal(3, r.rowAtSource(src.indexOf("Third")));
        notes.remove(4);
        JSONObject review = new JSONObject().put("markdown", src).put("notes", notes)
                .put("title", "Headline").put("publication_version", "version");
        equal(r.revision.markdown.replace("\r\n", "\n"),
                Review.commands(review).get(0).getJSONObject("content").getString("markdown"));
        equal(src, review.getString("markdown"));
        equal(2, r.revision.hunks.size());
        equal(3, r.revision.hunks.get(0).edits.size());
        String many = "A line.\n".repeat(Manuscript.ROWS - 1) + "The last line.";
        Reading paged = read(many, new JSONArray().put(change(many, 0, "A", "Insert", "Earlier\n", "before")));
        equal(1, paged.rowAtSource(many.indexOf("The last")) / Manuscript.ROWS);
        equal("The", ProofMark.read(paged, 1, stroke(0,-10, 3,-11)).selection.quote);
    }

    private static void addAtEnd() throws Exception {
        for (String source : new String[]{"", "Last.", "Last.\n", "Last.\n\n", "Last.\r\n", "Last.\n\n\n"}) {
            JSONObject note = Review.appendNote(source, "New **paragraph**.\nMore.", "", true);
            Reading r = read(source, new JSONArray().put(note));
            String separator = source.isEmpty() || source.endsWith("\n\n") ? "" : source.endsWith("\n") ? "\n" : "\n\n";
            equal(source + separator + "New **paragraph**.\nMore.", r.revision.markdown);
            equal("New paragraph.", r.rows.get(r.noteRow(note)).text);
            equal(note, r.revision.touched(r.revision.markdown.indexOf("New"), r.revision.markdown.length()));
            equal(source.length(), r.revision.toSource(r.revision.markdown.length() - 1));
        }
        String source = "A repeated ending.\nA repeated ending.";
        JSONObject first = Review.appendNote(source, "## Details\n\nA Bitcoin note.", "Context", true);
        JSONObject second = Review.appendNote(source, "Another paragraph.", "", true);
        JSONObject lastWord = change(source, source.lastIndexOf("ending"), "ending", "Replace", "sentence", "full");
        JSONArray notes = new JSONArray().put(first).put(lastWord).put(second);
        JSONObject review = new JSONObject().put("markdown", source).put("notes", notes)
                .put("title", "Test").put("publication_version", "version");
        Review.Plan plan = Review.plan(new JSONObject(review.toString()));
        equal(1, plan.commands.size());
        equal("A repeated ending.\nA repeated sentence.\n\n## Details\n\nA Bitcoin note.\n\nAnother paragraph.",
                plan.commands.get(0).getJSONObject("content").getString("markdown"));
        equal(source, review.getString("markdown"));
        equal(true, plan.diff.toString().endsWith("End of article\n+ ## Details\n+ \n+ A Bitcoin note.\n\nEnd of article\n+ Another paragraph."));
        equal(lastWord, read(source, notes).revision.hunks.get(0).edits.get(0).note);
        notes.remove(0);
        equal("A repeated ending.\nA repeated sentence.\n\nAnother paragraph.", read(source, notes).text);

        String full = "Line\n".repeat(Manuscript.ROWS - 1) + "Full.";
        JSONObject more = Review.appendNote(full, "New page", "", true);
        Reading paged = read(full, new JSONArray().put(more));
        equal(1, paged.noteRow(more) / Manuscript.ROWS);
        equal("New page", paged.rows.get(paged.noteRow(more)).text);
        JSONObject unfinished = Review.appendNote(full, "Still writing", "", false);
        equal(full, read(full, new JSONArray().put(unfinished)).text);
        try {
            Review.appendNote(full, " \n\t", "", true);
            throw new AssertionError("Blank addition was accepted");
        } catch (Exception expected) { equal(true, expected.getMessage().contains("Write some text")); }
    }

    private static void reopenEdit() throws Exception {
        String source = "coin";
        JSONObject left = change(source, 0, "co", "Replace", "fi", "full");
        JSONObject right = change(source, 2, "in", "Replace", "at", "full");
        JSONObject first = Review.appendNote(source, "Same **addition**", "", true);
        JSONObject second = Review.appendNote(source, "Same **addition**", "", true);
        JSONObject review = new JSONObject().put("markdown", source).put("title", "Test")
                .put("publication_version", "one")
                .put("notes", new JSONArray().put(left).put(first).put(second))
                .put("converted_notes", new JSONArray().put(right));

        // Existing reviews can contain two edits at the same offset with identical text.
        JSONArray notes = Review.notes(review);
        Review.identifyNotes(notes);
        equal(false, Review.sameNote(first, second));
        JSONObject saved = new JSONObject(review.toString());
        JSONArray restored = Review.notes(saved);
        Review.identifyNotes(restored);
        for (int i = 0; i < notes.length(); i++)
            equal(true, Review.sameNote(notes.getJSONObject(i), restored.getJSONObject(i)));
        equal(false, Review.commands(saved).get(0).toString().contains("local_id"));

        Reading r = read(source, restored);
        equal("fiat\n\nSame addition\n\nSame addition", r.text);
        int x = Manuscript.LEFT + 5, y = Manuscript.TOP - 12;
        equal(true, Review.sameNote(left, r.editAt(0, x, y)));
        equal(true, Review.sameNote(right, r.editAt(0, x + 2 * ProofMark.CELL, y)));
        equal(true, r.editAt(0, x, y + Manuscript.LINE_HEIGHT) == null);
        equal(true, r.editAt(0, x - 10, y) == null);
        equal(true, r.editAt(1, x, y) == null);
        equal(4, r.noteRow(second));
        for (Reading view : new Reading[]{r, new Reading(r.revision, false)})
            equal(true, Review.sameNote(second, view.editAt(0, x + 8 * ProofMark.CELL, y + 4 * Manuscript.LINE_HEIGHT)));
    }

    private static void noteMarkers() throws Exception {
        // The extra Markdown characters push "end" onto the next page.
        String source = "A line.\n".repeat(Manuscript.ROWS - 1) + "**" + "word ".repeat(6) + "tail end**";
        JSONObject first = new JSONObject().put("start", source.indexOf("tail"));
        JSONObject second = new JSONObject().put("start", source.indexOf("end"));
        JSONArray notes = new JSONArray().put(first).put(second);
        Reading rendered = read(source, notes);
        NoteMarkers grouped = new NoteMarkers(rendered, notes);
        int last = Manuscript.ROWS - 1;
        int x = Manuscript.LEFT / 2, y = Manuscript.TOP - 13;
        int bottom = y + last * Manuscript.LINE_HEIGHT;
        equal("2+", grouped.label(last));
        equal(last, grouped.rowOf(0));
        equal(last, grouped.rowOf(1));
        equal(second, grouped.at(0, x, bottom));
        equal(true, grouped.at(0, Manuscript.LEFT, bottom) == null);
        equal(true, grouped.at(0, x, y) == null);

        Reading markdown = new Reading(rendered.revision, false);
        NoteMarkers separate = new NoteMarkers(markdown, notes);
        equal("1", separate.label(last));
        equal("2", separate.label(last + 1));
        equal(first, separate.at(0, x, bottom));
        equal(second, separate.at(1, x, y));
        equal(true, separate.at(0, x, bottom + Manuscript.LINE_HEIGHT) == null);
        equal(true, separate.at(1, x, y - Manuscript.LINE_HEIGHT) == null);
        equal(true, separate.at(1, x, y + Manuscript.LINE_HEIGHT) == null);
    }

    private static void manyEdits() throws Exception {
        String text = "word ".repeat(128);
        JSONArray notes = new JSONArray();
        for (int i = 0; i < 128; i++) {
            boolean delete = i % 4 == 0;
            notes.put(change(text, 5*i, "word", delete ? "Delete" : "Replace", delete ? "" : "text" + i, "full"));
        }
        Review.Revision draft = new Review.Revision(text, notes);
        for (int at = 0; at <= draft.markdown.length(); at++) {
            for (int length : new int[]{1, 7}) {
                JSONObject first = null;
                for (Review.Edit edit : draft.edits) {
                    if (edit.newStart < at + length && edit.newEnd() > at) { first = edit.note; break; }
                }
                equal(true, first == draft.touched(at, at + length));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        gestures();
        circles();
        circleOnEdits();
        mappedMarkdown();
        edits();
        addAtEnd();
        reopenEdit();
        noteMarkers();
        manyEdits();
        System.out.println("Reading, reopening edits, additions at end, margin notes, circle comments, proof marks, anchored edits and diff tests passed.");
    }
}
