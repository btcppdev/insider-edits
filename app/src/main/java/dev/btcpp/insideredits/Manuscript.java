package dev.btcpp.insideredits;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Shared paper coordinates for text, gestures and margin notes on Nomad and Manta. */
public final class Manuscript {
    public static final int WIDTH = 1000, HEIGHT = 1400, COLUMNS = 40, ROWS = 22;
    public static final int LEFT = 60, TOP = 90, LINE_HEIGHT = 50;
    public static final String LAYOUT = "source-v2";
    public static final class Row {
        public final int line;
        public final String text;
        // Each printed cell maps to a UTF-16 offset in the untouched Markdown.
        // A tab can span two rows, and a single cell may be a surrogate pair.
        private final int[] offsets;
        Row(int line, String text, int[] offsets) {
            this.line = line;
            this.text = text;
            this.offsets = offsets;
        }
        int at(int cell) { return offsets[Math.max(0, Math.min(cell, offsets.length - 1))]; }
        boolean contains(int cell) { return !text.isEmpty() && cell >= 0 && cell < offsets.length; }
    }
    private static boolean fits(String source, int start, int available) {
        for (int i = start; i < source.length();) {
            int cp = source.codePointAt(i);
            if (Character.isWhitespace(cp)) break;
            if (--available < 0) return false;
            i += Character.charCount(cp);
        }
        return true;
    }

    public static List<Row> rows(String markdown) {
        List<Row> rows = new ArrayList<>();
        int line = 1, cells = 0;
        int[] offsets = new int[COLUMNS];
        int[] text = new int[COLUMNS];
        for (int i = 0; i <= markdown.length();) {
            int cp = i == markdown.length() ? '\n' : markdown.codePointAt(i);
            if (cp == '\n') {
                rows.add(new Row(line++, new String(text, 0, cells), cells == 0 ? new int[]{i} : Arrays.copyOf(offsets, cells)));
                cells = 0;
            } else if (cp != '\r') {
                // Look ahead only at word starts. A long URL or hash can still
                // span full rows, with every cell pointing into the original text.
                if (cells > 0 && !Character.isWhitespace(cp)
                        && Character.isWhitespace(markdown.codePointBefore(i))
                        && !fits(markdown, i, COLUMNS - cells)) {
                    int visible = cells;
                    while (visible > 0 && markdown.charAt(offsets[visible - 1]) == ' ') visible--;
                    if (visible == 0) visible = cells; // Retain explicit indentation.
                    rows.add(new Row(line, new String(text, 0, visible), Arrays.copyOf(offsets, visible)));
                    cells = 0;
                }
                for (int j = 0; j < (cp == '\t' ? 4 : 1); j++) {
                    if (cells == COLUMNS) {
                        if (cp == ' ') break; // Separator after an exact fit.
                        rows.add(new Row(line, new String(text, 0, cells), offsets.clone()));
                        cells = 0;
                    }
                    offsets[cells] = i;
                    text[cells++] = cp == '\t' ? ' ' : cp;
                }
            }
            i += Character.charCount(cp);
        }
        return rows;
    }

    /** Find the displayed row containing a source offset, or the first row of the line. */
    public static int rowFor(List<Row> rows, int line, int start) {
        int low = 0, high = rows.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            Row row = rows.get(mid);
            if (row.line < line || (row.line == line && row.at(0) <= start)) low = mid + 1;
            else high = mid;
        }
        if (low > 0 && rows.get(low - 1).line == line) return low - 1;
        return low < rows.size() && rows.get(low).line == line ? low : -1;
    }
    public static final class Passage {
        public final int line, start, end;
        public final String quote;
        Passage(String source, int line, int start, int end) {
            this.line = line;
            this.start = start;
            this.end = end;
            this.quote = source.substring(start, end);
        }
    }
    static boolean word(int cp) {
        return Character.isLetterOrDigit(cp) || cp == '_' || Character.getType(cp) == Character.NON_SPACING_MARK;
    }
    public static Passage select(String source, Row first, int column, Row last, int lastColumn, boolean tap) {
        int a = first.at(column), b = tap ? a : last.at(lastColumn);
        int start = Math.min(a, b), end = Math.max(a, b);
        if (end < source.length() && source.charAt(end) != '\n') end += Character.charCount(source.codePointAt(end));
        if (tap && start < end && word(source.codePointAt(start))) {
            while (start > 0 && word(source.codePointBefore(start))) start -= Character.charCount(source.codePointBefore(start));
            while (end < source.length() && word(source.codePointAt(end))) end += Character.charCount(source.codePointAt(end));
        }
        return new Passage(source, Math.min(first.line, last.line), start, end);
    }
    public static int pages(List<Row> rows) { return Math.max(1, (rows.size() + ROWS - 1) / ROWS); }
    public static int anchor(String markdown, int line, String quote) throws Exception {
        return anchor(markdown, line, quote, -1);
    }
    public static int anchor(String markdown, int line, String quote, int selected) throws Exception {
        if (line < 1) throw new Exception("Source line does not exist.");
        int offset = 0;
        for (int i = 1; i < line; i++) {
            offset = markdown.indexOf('\n', offset) + 1;
            if (offset == 0) throw new Exception("Source line does not exist.");
        }
        if (quote.isEmpty()) return offset;
        int end = markdown.indexOf('\n', offset);
        if (end < 0) end = markdown.length();
        if (selected >= 0) {
            if (selected < offset || selected >= end || !markdown.startsWith(quote, selected))
                throw new Exception("The selection no longer matches the article. Select the words again.");
            return selected;
        }
        String first = quote.split("\n", 2)[0];
        String row = markdown.substring(offset, end);
        int at = row.indexOf(first);
        if (first.isEmpty() || at < 0 || row.indexOf(first, at + 1) >= 0 || !markdown.startsWith(quote, offset + at))
            throw new Exception("The quote must match one passage beginning on that source line.");
        return offset + at;
    }
    public static String digest(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte b : bytes) result.append(String.format("%02x", b & 255));
            return result.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    private Manuscript() {}
}
