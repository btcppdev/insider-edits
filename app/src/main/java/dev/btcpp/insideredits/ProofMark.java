package dev.btcpp.insideredits;

import java.util.Arrays;

/** Interpret a single stylus stroke in the same paper coordinates as the text. */
final class ProofMark {
    static final float CELL = 21.6f;
    private static final int CENTER_ABOVE_BASELINE = 13;
    final String kind, position;
    final Manuscript.Passage selection;
    final boolean circled;

    ProofMark(String kind, String position, Manuscript.Passage selection) {
        this(kind, position, selection, false);
    }

    private ProofMark(String kind, String position, Manuscript.Passage selection, boolean circled) {
        this.kind = kind;
        this.position = position;
        this.selection = selection;
        this.circled = circled;
    }

    static int rowAt(float y) { return Math.round((y - Manuscript.TOP + CENTER_ABOVE_BASELINE) / Manuscript.LINE_HEIGHT); }
    static int columnAt(float x) { return (int) Math.floor((x - Manuscript.LEFT) / CELL); }

    /** Reuse one bounded buffer for the active pen gesture, including pressure. */
    static final class Stroke {
        private static final int LIMIT = 10000;
        private float[] samples = new float[3 * 64];
        private int size;

        void add(float x, float y, float pressure) {
            if (size == LIMIT) return;
            int i = 3 * size;
            if (i == samples.length) samples = Arrays.copyOf(samples, Math.min(3 * LIMIT, 2 * i));
            samples[i] = x;
            samples[i+1] = y;
            samples[i+2] = pressure;
            size++;
        }

        int length() { return size; }
        float x(int i) { return samples[3*i]; }
        float y(int i) { return samples[3*i+1]; }
        float pressure(int i) { return samples[3*i+2]; }
        void clear() { size = 0; }
    }

    static ProofMark read(Reading view, int page, Stroke points) {
        if (points.length() < 2) return null;
        float x0 = points.x(0), y0 = points.y(0);
        float left = x0, right = x0, top = y0, bottom = y0, apex = x0, x = x0, y = y0;
        float sum = 0, travel = 0;
        double twiceArea = 0;
        for (int i = 0; i < points.length(); i++) {
            float prev = x, prevY = y;
            x = points.x(i);
            y = points.y(i);
            twiceArea += (prev - x0) * (y - y0) - (x - x0) * (prevY - y0);
            travel += Math.abs(x - prev);
            sum += y;
            if (y < top) { top = y; apex = x; }
            left = Math.min(left, x);
            right = Math.max(right, x);
            bottom = Math.max(bottom, y);
        }
        float width = right - left, height = bottom - top;
        // Measure the closing gap relative to each axis so a long, narrow oval
        // works as well as a circle. Signed area rejects backtracking and scribbles.
        if (points.length() >= 5 && width >= CELL * .8f && height >= 18
                && Math.hypot((x - x0) / width, (y - y0) / height) <= .5) {
            double coverage = Math.abs(twiceArea) / (2 * width * height);
            if (coverage >= .42 && coverage <= 1.15)
                return circle(view, page, points, top, bottom);
        }
        boolean tap = width <= 13 && height <= 13;
        boolean caret = width >= 13 && width <= 110 && height >= 15 && height <= 95
                && y0 - top >= height * .55f && y - top >= height * .55f
                && apex > left + width * .16f && apex < right - width * .16f
                && Math.abs(x - x0) >= width * .6f && travel <= width * 1.7f;
        float middle = sum / points.length();
        int row = rowAt(caret ? top : middle);
        int index = page * Manuscript.ROWS + row;
        if (row < 0 || row >= Manuscript.ROWS || index >= view.rows.size()) return null;
        Manuscript.Row line = view.rows.get(index);
        int cells = line.text.codePointCount(0, line.text.length());
        if (cells == 0) return null;
        if (tap) {
            int cell = columnAt(x0);
            if (!line.contains(cell)) return null;
            return new ProofMark("Comment", "", Manuscript.select(view.text, line, cell, line, cell, true));
        }
        if (caret) {
            float target = (apex - Manuscript.LEFT) / CELL;
            if (target < -1 || target > cells + 1) return null;
            // Snap the tip to the nearest word edge. Prefer the next word in a gap.
            int nearest = -1;
            boolean before = false;
            float distance = Float.MAX_VALUE;
            for (int i = 0; i < cells; i++) {
                if (!letter(view.text, line.at(i))) continue;
                boolean first = i == 0 || !letter(view.text, line.at(i - 1));
                boolean last = i == cells - 1 || !letter(view.text, line.at(i + 1));
                if (first && Math.abs(target - i) <= distance) {
                    nearest = i; before = true; distance = Math.abs(target - i);
                }
                if (last && Math.abs(target - i - 1) < distance) {
                    nearest = i; before = false; distance = Math.abs(target - i - 1);
                }
            }
            if (nearest < 0 || distance > 5) return null;
            return new ProofMark("Insert", before ? "before" : "after",
                    Manuscript.select(view.text, line, nearest, line, nearest, true));
        }

        float baseline = Manuscript.TOP + row * Manuscript.LINE_HEIGHT;
        if (width < CELL * .8f || height > Math.min(22, width * .32f)
                || bottom > baseline + 3 || middle < baseline - 25 || middle > baseline - 3
                || Math.abs(x - x0) < width * .7f || travel > width * 1.5f) return null;
        int from = Math.max(0, columnAt(left + CELL * .35f));
        int to = Math.min(cells - 1, columnAt(right - CELL * .35f));
        while (from <= to && !letter(view.text, line.at(from))) from++;
        while (from <= to && !letter(view.text, line.at(to))) to--;
        if (from > to) return null;
        return new ProofMark("Delete", "", words(view, line, from, line, to));
    }

    private static ProofMark circle(Reading view, int page, Stroke points, float top, float bottom) {
        Manuscript.Row first = null, last = null;
        int from = 0, to = 0;
        for (int row = 0; row < Manuscript.ROWS; row++) {
            int index = page * Manuscript.ROWS + row;
            if (index >= view.rows.size()) break;
            float center = Manuscript.TOP + row * Manuscript.LINE_HEIGHT - CENTER_ABOVE_BASELINE;
            if (center < top || center > bottom) continue;
            Manuscript.Row line = view.rows.get(index);
            if (line.text.isEmpty()) continue;

            // Cross the actual outline at the center of the letters. Each edge
            // changes the winding number at the first cell center to its right.
            int[] crossings = new int[Manuscript.COLUMNS];
            float x = points.x(points.length() - 1), y = points.y(points.length() - 1);
            for (int i = 0; i < points.length(); i++) {
                float nextX = points.x(i), nextY = points.y(i);
                if ((y > center) != (nextY > center)) {
                    float edge = x + (nextX - x) * (center - y) / (nextY - y);
                    int cell = Math.max(0, (int) Math.ceil((edge - Manuscript.LEFT) / CELL - .5f));
                    if (cell < crossings.length) crossings[cell] += nextY > y ? 1 : -1;
                }
                x = nextX;
                y = nextY;
            }
            int winding = 0;
            for (int c = 0; line.contains(c); c++) {
                winding += crossings[c];
                if (winding == 0 || Character.isWhitespace(view.text.codePointAt(line.at(c)))) continue;
                if (first == null) { first = line; from = c; }
                last = line;
                to = c;
            }
        }
        if (first == null) return null;
        // Insider accepts one continuous quote, including any intervening line breaks.
        return new ProofMark("Comment", "", words(view, first, from, last, to), true);
    }

    private static Manuscript.Passage words(Reading view, Manuscript.Row first, int from,
                                             Manuscript.Row last, int to) {
        Manuscript.Passage a = Manuscript.select(view.text, first, from, first, from, true);
        Manuscript.Passage b = Manuscript.select(view.text, last, to, last, to, true);
        int start = a.start, end = b.end;
        // Keep contractions and hyphenated words whole.
        while (start >= 2 && join(view.text.charAt(start - 1)) &&
                Character.isLetterOrDigit(view.text.codePointBefore(start - 1))) {
            start--;
            while (start > 0 && Character.isLetterOrDigit(view.text.codePointBefore(start)))
                start -= Character.charCount(view.text.codePointBefore(start));
        }
        while (end + 1 < view.text.length() && join(view.text.charAt(end)) && letter(view.text, end + 1)) {
            end++;
            while (end < view.text.length() && letter(view.text, end))
                end += Character.charCount(view.text.codePointAt(end));
        }
        return new Manuscript.Passage(view.text, first.line, start, end);
    }

    private static boolean letter(String source, int at) { return Character.isLetterOrDigit(source.codePointAt(at)); }
    private static boolean join(char c) { return c == '\'' || c == '’' || c == '-'; }
}
