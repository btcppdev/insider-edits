package dev.btcpp.insideredits;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.function.Consumer;

/** Shared typography and note cards for the reader and full-page review. */
class ReviewPage extends HomePage {
    private final Consumer<JSONObject> open;
    private final boolean locked;
    private LinearLayout sidebar;
    private Button previous, next;
    private TextView pageNumber;

    ReviewPage(Context context, boolean locked, Consumer<JSONObject> open) {
        super(context);
        this.open = open;
        this.locked = locked;
        setPadding(size(12), size(10), size(12), size(10));
        setBackgroundColor(Color.WHITE);
    }

    TextView header(Button back, String title, Button primary) {
        return header(back, title, null, primary);
    }

    TextView header(Button back, String title, Button secondary, Button primary) {
        LinearLayout header = row();
        plain(back, 18);
        header.addView(back);
        TextView heading = type(title, 21, true);
        heading.setSingleLine();
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setPadding(size(10), 0, size(10), 0);
        heading.setGravity(Gravity.CENTER);
        header.addView(heading, new LayoutParams(0, -2, 1));
        if (secondary != null) {
            plain(secondary, 17);
            header.addView(secondary);
        }
        if (primary != null) {
            plain(primary, 18);
            header.addView(primary);
        }
        header.setPadding(0, 0, 0, size(5));
        return heading;
    }

    void footerLogo(LinearLayout bottom) {
        FrameLayout space = new FrameLayout(getContext());
        bottom.addView(space, new LayoutParams(0, size(40), 1));
        ImageView logo = insiderLogo();
        space.addView(logo, new FrameLayout.LayoutParams(size(108), size(40)));
        // Center on the page even when Undo changes the space between controls.
        space.addOnLayoutChangeListener((v, left, top, right, bottomEdge, ol, ot, or, ob) -> {
            int room = right - left - logo.getWidth();
            logo.setVisibility(room >= 0 ? VISIBLE : INVISIBLE);
            int center = (bottom.getWidth() - logo.getWidth()) / 2 - left;
            logo.setX(Math.max(0, Math.min(center, room)));
        });
    }

    void footer(PaperView paper, Button back, Button forward, Button rendered,
                Button markdown, Button undo) {
        LinearLayout bottom = row();
        bottom.setPadding(0, size(4), 0, 0);
        previous = back;
        next = forward;
        plain(previous, 27);
        plain(next, 27);
        previous.setContentDescription("Previous page");
        next.setContentDescription("Next page");
        bottom.addView(previous);
        pageNumber = type("", 17, false);
        pageNumber.setGravity(Gravity.CENTER);
        pageNumber.setMinWidth(size(60));
        bottom.addView(pageNumber);
        bottom.addView(next);
        if (undo != null) {
            plain(undo, 17);
            bottom.addView(undo);
        }
        footerLogo(bottom);
        tab(bottom, rendered, paper.reading.rendered);
        tab(bottom, markdown, !paper.reading.rendered);
    }

    void page(int index, int total) {
        pageNumber.setText((index + 1) + " / " + total);
        previous.setEnabled(index > 0);
        next.setEnabled(index + 1 < total);
    }

    private LinearLayout column() {
        LinearLayout v = new LinearLayout(getContext());
        v.setOrientation(VERTICAL);
        return v;
    }

    void attachPaper(PaperView paper, Button addText) {
        if (addText != null) {
            plain(addText, 17);
            addText.setContentDescription("Add text at the end of the article");
            paper.setAddText(addText);
        }
        rule(this);
        LinearLayout body = new LinearLayout(getContext());
        addView(body, new LayoutParams(-1, 0, 1));
        body.addView(paper, new LayoutParams(0, -1, 1));
        sidebar = new LinearLayout(getContext());
        sidebar.setVisibility(GONE);
        body.addView(sidebar, new LayoutParams(size(190), -1));
        rule(this);
    }

    void hideNotes() {
        sidebar.setVisibility(GONE);
        sidebar.removeAllViews();
    }

    void showNotes(PaperView paper, JSONObject focus, Button close) {
        sidebar.removeAllViews();
        View separator = new View(getContext());
        separator.setBackgroundColor(0xff888888);
        sidebar.addView(separator, new LayoutParams(size(1), -1));
        LinearLayout rail = column();
        rail.setPadding(size(9), 0, 0, 0);
        sidebar.addView(rail, new LayoutParams(0, -1, 1));
        LinearLayout heading = new LinearLayout(getContext());
        heading.setGravity(Gravity.CENTER_VERTICAL);
        JSONArray notes = paper.markers.notes;
        heading.addView(type("Notes (" + notes.length() + ")", 19, true), new LayoutParams(0, -2, 1));
        plain(close, 24);
        close.setContentDescription("Close notes");
        heading.addView(close);
        rail.addView(heading);
        rule(rail);
        ScrollView scroll = new ScrollView(getContext());
        LinearLayout contents = column();
        scroll.addView(contents);
        rail.addView(scroll, new LayoutParams(-1, 0, 1));

        // Keep numbering stable. A shared margin marker brings all its notes forward.
        int selectedRow = paper.reading.noteRow(focus);
        for (int pass = 0; pass < 2; pass++) {
            for (int i = notes.length() - 1; i >= 0; i--) {
                JSONObject note = notes.optJSONObject(i);
                int row = paper.markers.rowOf(i);
                boolean selected = row == selectedRow;
                if (selected != (pass == 0)) continue;
                String location = paper.pages() > 1 ? " · p" + (row / Manuscript.ROWS + 1) : "";
                String kind = Review.atEnd(note) ? "Add at end" : note.optString("kind");
                LinearLayout item = card(contents, note, (i + 1) + "  " + kind + location, true);
                if (selected) item.setBackgroundColor(0xffeeeeee);
            }
        }
        sidebar.setVisibility(VISIBLE);
    }

    private LinearLayout card(LinearLayout list, JSONObject note, String title, boolean compact) {
        LinearLayout card = column();
        card.setPadding(0, size(8), size(3), size(10));
        String kind = note.optString("kind");
        boolean pending = !note.optBoolean("confirmed");
        if (pending) card.addView(type("Needs confirmation", 15, true));
        card.addView(type(title + (locked || compact ? "" : "    ›"), 16, true));
        String quote = note.optString("quote"), message = note.optString("text");
        if (!quote.isEmpty()) {
            TextView original = type("“" + quote.trim() + "”", 15, false);
            original.setTextColor(0xff393939);
            if ("Delete".equals(kind)) original.setPaintFlags(original.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            card.addView(original);
        }
        String wording = note.optString("fragment", note.optString("replacement"));
        if (!wording.isEmpty()) {
            String lead = "Insert".equals(kind) && note.has("fragment") ? ("before".equals(note.optString("position")) ? "Before · " : "After · ") : "→ ";
            card.addView(type(lead + wording, 16, true));
        }
        if (!message.isEmpty()) card.addView(type(message, 17, false));
        if (!note.optString("question").isEmpty()) card.addView(type(note.optString("question"), 16, false));
        if (compact || !locked) card.setOnClickListener(v -> open.accept(note));
        list.addView(card);
        rule(list);
        return card;
    }

    ScrollView changes(JSONArray notes, Review.Revision revision) {
        rule(this);
        LinearLayout list = column();
        ScrollView scroll = new ScrollView(getContext());
        scroll.addView(list);
        addView(scroll, new LayoutParams(-1, 0, 1));
        // Unfinished or conflicting items must always remain reachable to correct or discard.
        for (int i = 0; i < notes.length(); i++) {
            JSONObject n = notes.optJSONObject(i);
            if (revision == null || !n.optBoolean("confirmed"))
                card(list, n, Review.atEnd(n) ? "End of article" : "Line " + n.optInt("line") + " · " + n.optString("kind"), false);
        }
        if (revision != null) {
            for (Review.Hunk hunk : revision.hunks) {
                TextView label = type(hunk.before.isEmpty() ? "End of article" : "Line " + hunk.line, 17, true);
                label.setPadding(0, size(12), 0, size(5));
                list.addView(label);
                if (!hunk.before.isEmpty()) diff(list, hunk, false);
                diff(list, hunk, true);
                for (Review.Edit edit : hunk.edits) {
                    JSONObject n = edit.note;
                    String excerpt = (Review.atEnd(n) ? n.optString("replacement") :
                            n.optString("fragment", n.optString("quote"))).trim().replace('\n', ' ');
                    if (excerpt.codePointCount(0, excerpt.length()) > 32)
                        excerpt = excerpt.substring(0, excerpt.offsetByCodePoints(0, 32)) + "…";
                    String title = n.optString("kind") + " “" + excerpt + "”";
                    TextView summary = type(title + (locked ? "" : "   ·   Edit  ›"), 16, true);
                    summary.setPadding(0, size(9), 0, size(9));
                    summary.setMinHeight(size(42));
                    summary.setGravity(Gravity.CENTER_VERTICAL);
                    if (!locked) summary.setOnClickListener(v -> open.accept(n));
                    list.addView(summary);
                    if (!n.optString("text").isEmpty()) {
                        TextView message = type(n.optString("text"), 17, false);
                        if (!locked) message.setOnClickListener(v -> open.accept(n));
                        list.addView(message);
                    }
                    rule(list);
                }
            }
            for (int i = 0; i < notes.length(); i++) {
                JSONObject n = notes.optJSONObject(i);
                if (n.optBoolean("confirmed") && !Review.changesText(n.optString("kind")))
                    card(list, n, "Line " + n.optInt("line") + " · " + n.optString("kind"), false);
            }
        }
        rule(this);
        return scroll;
    }

    private void diff(LinearLayout list, Review.Hunk hunk, boolean added) {
        String text = added ? hunk.after : hunk.before;
        SpannableString marked = new SpannableString((added ? "+ " : "− ") + text);
        for (Review.Edit edit : hunk.edits) {
            int start = 2 + (added ? edit.textStart() - hunk.newStart : edit.start - hunk.start);
            int end = 2 + (added ? edit.newEnd() - hunk.newStart : edit.end - hunk.start);
            if (start >= end) continue;
            highlight(marked, added, start, end);
        }
        diffRow(list, marked, added);
    }

    static void highlight(SpannableString marked, boolean added, int start, int end) {
        int flags = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE;
        marked.setSpan(new BackgroundColorSpan(added ? 0xffb3dfb6 : 0xffefb4b4), start, end, flags);
        marked.setSpan(new StyleSpan(Typeface.BOLD), start, end, flags);
        marked.setSpan(added ? new UnderlineSpan() : new StrikethroughSpan(), start, end, flags);
    }

    void diffRow(LinearLayout list, SpannableString marked, boolean added) {
        TextView row = type("", 17, false);
        row.setTypeface(Typeface.MONOSPACE);
        row.setText(marked);
        row.setPadding(size(8), size(8), size(8), size(8));
        row.setBackgroundColor(added ? 0xffeffbf0 : 0xfff6e6e6);
        list.addView(row);
    }
}
