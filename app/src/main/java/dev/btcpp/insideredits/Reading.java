package dev.btcpp.insideredits;

import org.json.JSONObject;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A local, source-mapped reading view. Unknown Markdown remains visible verbatim. */
final class Reading {
    static final int BOLD = 1, ITALIC = 2, LINK = 4, CODE = 8, STRIKE = 16, HEADING = 32;
    private static final Pattern BLOCK = Pattern.compile("^( {0,3})(#{1,6}|>|[-+*])[ \\t]+");
    private static final Pattern INLINE = Pattern.compile(
            "(`+)(.+?)\\1|!?\\[([^\\]\\n]+)\\]\\([^()\\n]+\\)|" +
            "(\\*\\*|~~|(?<!\\w)__|\\*|(?<!\\w)_)(?!\\s)(.+?)(?<!\\s)\\4");
    final Review.Revision revision;
    final String text;
    final List<Manuscript.Row> rows;
    final boolean rendered;
    private final int[] offsets;
    private final byte[] styles;

    Reading(Review.Revision revision, boolean rendered) {
        this.revision = revision;
        this.rendered = rendered;
        String source = revision.markdown;
        if (rendered) {
            offsets = new int[source.length() + 1];
            styles = new byte[source.length()];
            StringBuilder out = new StringBuilder();
            String fence = null;
            for (int start = 0; start < source.length();) {
                int end = source.indexOf('\n', start);
                if (end == -1) end = source.length();
                String line = source.substring(start, end);
                if (fence != null) {
                    if (line.trim().startsWith(fence)) fence = null;
                    else copy(out, source, start, end, CODE);
                } else if (line.startsWith("```") || line.startsWith("~~~")) {
                    fence = line.substring(0, 3);
                } else {
                    Matcher block = BLOCK.matcher(line);
                    int from = start, style = 0;
                    if (block.find()) {
                        String mark = block.group(2);
                        from += block.end();
                        if (mark.startsWith("#")) style = BOLD | HEADING;
                        else {
                            offsets[out.length()] = start + block.start(2);
                            out.append(mark.equals(">") ? '│' : '•');
                            offsets[out.length()] = from - 1;
                            out.append(' ');
                            if (mark.equals(">")) style = ITALIC;
                        }
                    }
                    inline(out, source, from, end, style, 0);
                }
                if (end < source.length()) copy(out, source, end, end + 1, 0);
                start = end + 1;
            }
            offsets[out.length()] = source.length();
            text = out.toString();
        } else {
            offsets = null;
            styles = null;
            text = source;
        }
        rows = Manuscript.rows(text);
    }

    private void copy(StringBuilder out, String source, int start, int end, int style) {
        for (int i = start; i < end; i++) {
            offsets[out.length()] = i;
            styles[out.length()] = (byte) style;
            out.append(source.charAt(i));
        }
    }

    private void inline(StringBuilder out, String source, int start, int end, int style, int depth) {
        Matcher m = INLINE.matcher(source).region(start, end);
        while (depth < 3 && m.find()) {
            copy(out, source, start, m.start(), style);
            if (m.group(1) != null) copy(out, source, m.start(2), m.end(2), style | CODE);
            else if (m.group(3) != null) inline(out, source, m.start(3), m.end(3), style | LINK, depth + 1);
            else {
                String mark = m.group(4);
                int extra = mark.equals("~~") ? STRIKE : mark.length() == 2 ? BOLD : ITALIC;
                inline(out, source, m.start(5), m.end(5), style | extra, depth + 1);
            }
            start = m.end();
        }
        copy(out, source, start, end, style);
    }

    JSONObject editAt(int at) {
        int pos = draft(at);
        return revision.touched(pos, pos + 1);
    }

    // Use the highlighted character itself, even when two edits touch the same word.
    JSONObject editAt(int page, float x, float y) {
        int row = ProofMark.rowAt(y), column = ProofMark.columnAt(x);
        int index = page * Manuscript.ROWS + row;
        if (row < 0 || row >= Manuscript.ROWS || index < 0 || index >= rows.size()) return null;
        Manuscript.Row line = rows.get(index);
        return line.contains(column) ? editAt(line.at(column)) : null;
    }

    int style(int at) { return rendered ? styles[at] : 0; }
    private int draft(int at) { return rendered ? offsets[at] : at; }
    int sourceAt(int at) { return revision.toSource(draft(at)); }

    int rowAtSource(int start) {
        return rowAtDraft(revision.toDraft(start));
    }

    int pageFor(Reading previous, int page) {
        // Keep the middle passage in view even if it is part of a long insertion.
        int row = Math.min(previous.rows.size() - 1, page * Manuscript.ROWS + Manuscript.ROWS / 2);
        int at = previous.rows.get(row).at(0);
        return rowAtDraft(previous.draft(at)) / Manuscript.ROWS;
    }

    private int rowAtDraft(int at) {
        if (rendered) {
            at = Arrays.binarySearch(offsets, 0, text.length() + 1, at);
            if (at < 0) at = -1 - at;
        }
        int low = 0, high = rows.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (rows.get(mid).at(0) <= at) low = mid + 1;
            else high = mid;
        }
        return Math.max(0, low - 1);
    }

    int noteRow(JSONObject note) {
        for (Review.Edit edit : revision.edits) {
            if (Review.sameNote(note, edit.note)) return rowAtDraft(edit.textStart());
        }
        int start = note.optInt("start", -1);
        if (start < 0) {
            try { start = Manuscript.anchor(revision.source, note.optInt("line"), note.optString("quote")); }
            catch (Exception ignored) { return note.optInt("page") * Manuscript.ROWS; }
        }
        return rowAtSource(start);
    }

    JSONObject touched(Manuscript.Passage selection) {
        if (selection.start == selection.end) return null;
        return revision.touched(draft(selection.start), draft(selection.end - 1) + 1);
    }

    // A circle can include proposed wording. Insider comments quote the downloaded
    // draft, so include the full original anchor when either edge falls in an edit.
    private int commentEdge(int at, boolean end) throws Exception {
        int pos = draft(at);
        JSONObject edit = revision.touched(pos, pos + 1);
        if (edit == null) return revision.toSource(pos) + (end ? 1 : 0);
        if (Review.atEnd(edit)) return revision.source.length();
        String quote = edit.getString("quote");
        int start = Manuscript.anchor(revision.source, edit.getInt("line"), quote, edit.optInt("start", -1));
        return start + (end ? quote.length() : 0);
    }

    Manuscript.Passage passage(Manuscript.Passage selected, String kind, boolean strike) throws Exception {
        if (selected.quote.trim().isEmpty()) throw new Exception("Select a word on the page.");
        boolean comment = kind.equals("Comment");
        int start = comment ? commentEdge(selected.start, false) : sourceAt(selected.start);
        int end = comment ? commentEdge(selected.end - 1, true) : sourceAt(selected.end - 1) + 1;
        String src = revision.source;
        if (rendered && Review.changesText(kind) && !src.substring(start, end).equals(selected.quote))
            throw new Exception("This selection crosses Markdown formatting. Select it in Markdown to include the markup.");
        if (strike) {
            // Keep the original formatting intact when a whole marked word goes away.
            if (rendered) {
                for (String marker : new String[]{"**", "__", "~~", "*", "_", "`"}) {
                    if (src.startsWith(marker, start - marker.length()) && src.startsWith(marker, end)) {
                        start -= marker.length();
                        end += marker.length();
                        break;
                    }
                }
                if (src.startsWith("[", start - 1) && src.startsWith("](", end))
                    throw new Exception("Select the complete link in Markdown to delete it.");
            }
        }
        int line = 1;
        for (int i = 0; i < start; i++) if (src.charAt(i) == '\n') line++;
        return new Manuscript.Passage(src, line, start, end);
    }
}
