package dev.btcpp.insideredits;

import android.content.Context;
import android.graphics.Color;
import android.text.SpannableString;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;

/** Live review, discussion and version history for a single article. */
final class SuggestionPage extends ReviewPage {
    enum Section {
        SUGGESTIONS("Suggestions"), COMMENTS("Comments"), HISTORY("History");
        final String label;
        Section(String label) { this.label = label; }
    }

    final TextView heading;
    private final LinearLayout list;
    final ScrollView scroll;
    private Button accept, decline, restore;
    private String person;
    private Consumer<JSONObject> reply, resolve;

    SuggestionPage(Context context, Button back, Runnable refresh, Section active,
                   Consumer<Section> select, String detail) {
        super(context, true, ignored -> {});
        LinearLayout bar;
        if (select == null || detail != null) {
            heading = header(back, detail == null ? active.label : detail, null);
            bar = (LinearLayout) heading.getParent();
        } else {
            bar = row();
            plain(back, 18);
            bar.addView(back);
            bar.addView(new View(context), new LayoutParams(0, 0, 1));
            Button selected = null;
            for (Section section : Section.values()) {
                Button tab = control(section.label, () -> select.accept(section));
                tab(bar, tab, section == active);
                if (section == active) selected = tab;
            }
            heading = selected;
            bar.addView(new View(context), new LayoutParams(0, 0, 1));
            bar.setPadding(0, 0, 0, size(5));
        }
        icon(bar, R.drawable.ic_refresh, "Refresh " + active.label.toLowerCase(java.util.Locale.ROOT), v -> refresh.run());
        rule(this);
        scroll = new ScrollView(context);
        list = new LinearLayout(context);
        list.setOrientation(VERTICAL);
        list.setPadding(size(8), size(12), size(8), size(18));
        scroll.addView(list);
        addView(scroll, new LayoutParams(-1, 0, 1));
    }

    private Button control(String title, Runnable run) {
        Button action = new Button(getContext());
        action.setText(title);
        action.setAllCaps(false);
        plain(action, 17);
        action.setOnClickListener(v -> run.run());
        return action;
    }

    void threadActions(String person, Consumer<JSONObject> reply, Consumer<JSONObject> resolve) {
        this.person = person;
        this.reply = reply;
        this.resolve = resolve;
    }

    private TextView line(String text, int sp, boolean bold, int gap) {
        TextView view = type(text, sp, bold);
        view.setPadding(size(6), size(gap), size(6), size(6));
        list.addView(view);
        return view;
    }

    void show(Suggestions data, int index, boolean unsaved) throws Exception {
        if (data.open.isEmpty()) {
            line("No pending suggestions", 22, true, 12);
        } else {
            JSONObject item = data.open.get(index);
            Suggestions.Comparison diff = new Suggestions.Comparison(data.draft, item);
            line(Suggestions.name(item), 24, true, 0);
            String note = item.optString("note").trim();
            if (!note.isEmpty()) line(note, 18, false, 4);
            if (diff.older) line("Based on an earlier draft. Insider will check for conflicts.", 16, true, 10);
            if (unsaved) line("Save your draft before deciding.", 17, true, 10);
            changes(diff);
            discussion(data, item.getString("id"), "Comments");
        }
        discussion(data, "", "Draft comments");
    }

    private void changes(Suggestions.Comparison diff) {
        if (diff.changes.isEmpty()) line("No text changes", 18, false, 12);
        for (Suggestions.Change change : diff.changes) {
            line(change.label, 16, true, 16);
            if (change.before != null) change(change.before, change.after, false);
            if (change.after != null) change(change.after, change.before, true);
        }
    }

    private static String date(JSONObject entry) {
        try {
            return DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm").withZone(ZoneId.systemDefault())
                    .format(Instant.parse(entry.optString("created_at")));
        } catch (java.time.DateTimeException unknown) { return ""; }
    }

    void comments(Suggestions data) {
        if (data.threads.isEmpty()) line("No comments yet", 21, true, 12);
        else discussion(data, null, null);
        rule(this);
        LinearLayout bottom = row();
        footerLogo(bottom);
        bottom.addView(control("+ Comment", () -> reply.accept(null)));
    }

    private void discussion(Suggestions data, String id, String label) {
        boolean first = true;
        for (List<JSONObject> thread : data.threads.values()) {
            JSONObject root = thread.get(0);
            String suggestion = root.optString("suggestion_id");
            if (id != null && !id.equals(suggestion)) continue;
            if (first && label != null) {
                line(label, 20, true, 22);
                rule(list);
                first = false;
            }
            for (JSONObject comment : thread) {
                boolean nested = comment != root;
                String by = (nested ? "↳ " : "") + Suggestions.name(comment);
                if (!nested && id == null && !suggestion.isEmpty()) by += "  ·  Suggestion";
                if (!nested && root.optBoolean("resolved")) by += "  ·  Resolved";
                String when = date(comment);
                line(by + (when.isEmpty() ? "" : "  ·  " + when), 16, true, 12);
                String quote = comment.optString("quote");
                if (!quote.isEmpty()) line("“" + quote + "”", 16, false, 0).setTextColor(0xff505050);
                TextView body = line(comment.optString("body"), 18, false, 0);
                if (nested) body.setPadding(size(26), 0, 0, size(6));
            }
            if (!root.optString("id").isEmpty()) {
                LinearLayout actions = new LinearLayout(getContext());
                actions.addView(control("Reply", () -> reply.accept(root)));
                if (data.canResolve(root, person)) actions.addView(control(root.optBoolean("resolved") ?
                        "Reopen" : "Resolve", () -> resolve.accept(root)));
                list.addView(actions);
            }
            rule(list);
        }
    }

    static String versionLabel(List<JSONObject> versions, JSONObject version) {
        return "Version " + (versions.size() - versions.indexOf(version));
    }

    static String versionInfo(JSONObject version) {
        JSONObject actor = version.optJSONObject("actor");
        String by = actor == null ? "" : actor.optString("name").trim();
        String date = date(version);
        return version.optString("action", "Saved draft") + (by.isEmpty() ? "" : " · " + by)
                + (date.isEmpty() ? "" : " · " + date);
    }

    void history(Suggestions data, Consumer<JSONObject> open) throws Exception {
        if (data.versions.isEmpty()) line("No saved versions yet", 21, true, 12);
        boolean found = false;
        for (JSONObject version : data.versions) {
            JSONObject content = version.getJSONObject("content");
            boolean current = !found && Suggestions.sameContent(data.draft, content);
            found |= current;
            String name = versionLabel(data.versions, version) + (current ? "  ·  Current" : "");
            Button item = control(name + "    ›", () -> open.accept(version));
            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            item.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            item.setTextSize(20 * scale);
            list.addView(item, new LayoutParams(-1, -2));
            TextView title = line(content.getString("title"), 19, false, 0);
            title.setSingleLine();
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setOnClickListener(v -> item.performClick());
            TextView info = line(versionInfo(version), 16, false, 0);
            info.setTextColor(0xff505050);
            info.setPadding(size(6), 0, size(6), size(15));
            info.setOnClickListener(v -> item.performClick());
            rule(list);
        }
    }

    void version(Suggestions data, JSONObject selected, JSONObject base, boolean full, boolean unsaved,
                 Button compare, Button toggle, Button restore) throws Exception {
        this.restore = restore;
        JSONObject content = selected.getJSONObject("content");
        String from = base == null ? "Current draft" : versionLabel(data.versions, base);
        if (!full) line(from + "  →  " + versionLabel(data.versions, selected), 22, true, 0);
        line(versionInfo(selected), 16, false, 4);
        if (unsaved) line("Save your draft before restoring.", 17, true, 12);
        if (full) {
            line(content.getString("title"), 24, true, 16);
            if (!content.getString("subtitle").isEmpty()) line(content.getString("subtitle"), 19, false, 4);
            line(content.getString("markdown"), 18, false, 14);
        } else {
            JSONObject before = base == null ? data.draft : base.getJSONObject("content");
            changes(new Suggestions.Comparison(before, before, content));
        }
        rule(this);
        LinearLayout bottom = row();
        plain(compare, 17);
        bottom.addView(compare);
        plain(toggle, 17);
        bottom.addView(toggle);
        footerLogo(bottom);
        plain(restore, 18);
        bottom.addView(restore);
        restore.setEnabled(!unsaved && !Suggestions.sameContent(data.draft, content));
    }

    private void change(String text, String other, boolean added) {
        if (text.isEmpty()) text = "↵";
        int start = 0, end = text.length();
        // Keep shared context legible and never divide a surrogate pair.
        if (other != null && !other.isEmpty() && text.indexOf('\n') < 0 && other.indexOf('\n') < 0) {
            while (start < end && start < other.length() && text.codePointAt(start) == other.codePointAt(start))
                start += Character.charCount(text.codePointAt(start));
            int right = other.length();
            while (end > start && right > start && text.codePointBefore(end) == other.codePointBefore(right)) {
                int length = Character.charCount(text.codePointBefore(end));
                end -= length;
                right -= length;
            }
            // A shared suffix can be part of a changed word, as in "quickly" and "slowly".
            if (start < end) {
                while (start > 0 && Manuscript.word(text.codePointAt(start)) && Manuscript.word(text.codePointBefore(start)))
                    start -= Character.charCount(text.codePointBefore(start));
                while (end < text.length() && Manuscript.word(text.codePointBefore(end)) && Manuscript.word(text.codePointAt(end)))
                    end += Character.charCount(text.codePointAt(end));
            }
        }
        String prefix = added ? "+ " : "− ";
        SpannableString marked = new SpannableString(prefix + text.replace("\n", "\n" + prefix));
        if (end > start) highlight(marked, added, 2 + start, end == text.length() ? marked.length() : 2 + end);
        diffRow(list, marked, added);
    }

    void actions(int index, int count, Button previous, Button next, Button decline, Button accept, boolean enabled) {
        this.accept = accept;
        this.decline = decline;
        rule(this);
        LinearLayout bottom = row();
        bottom.setPadding(0, size(6), 0, 0);
        plain(previous, 25);
        plain(next, 25);
        previous.setContentDescription("Previous suggestion");
        next.setContentDescription("Next suggestion");
        previous.setEnabled(index > 0);
        next.setEnabled(index + 1 < count);
        bottom.addView(previous);
        TextView position = type((index + 1) + " / " + count, 17, false);
        position.setGravity(Gravity.CENTER);
        bottom.addView(position);
        bottom.addView(next);
        footerLogo(bottom);
        plain(decline, 18);
        bottom.addView(decline);
        plain(accept, 18);
        accept.setTextColor(Color.WHITE);
        accept.setBackgroundColor(Color.BLACK);
        accept.setPadding(size(16), 0, size(16), 0);
        LayoutParams params = new LayoutParams(-2, -2);
        params.setMarginStart(size(8));
        bottom.addView(accept, params);
        if (!enabled) disableDecisions();
    }

    void disableDecisions() {
        if (restore != null) restore.setEnabled(false);
        if (accept == null) return;
        accept.setEnabled(false);
        accept.setAlpha(.42f);
        decline.setEnabled(false);
    }
}
