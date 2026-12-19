package dev.btcpp.insideredits;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/** One editable manuscript. The rendered pages map directly to this Markdown field. */
final class AuthorPage extends ReviewPage {
    private JSONObject base;
    private final EditText title, subtitle, body;
    private final Button save, suggestions;
    private final Runnable comments, history;
    private LinearLayout links;
    final TextView heading;
    private final ScrollView form;
    private PaperView preview;
    private String beforeStrike;
    private boolean saving, applyingSnapshot, checkpointRequired;

    AuthorPage(Context context, JSONObject draft, Button back, Button suggestions, Button save,
               Runnable comments, Runnable history, Runnable changed) throws Exception {
        super(context, false, ignored -> {});
        this.base = draft;
        this.save = save;
        this.suggestions = suggestions;
        this.comments = comments;
        this.history = history;
        heading = header(back, "", suggestions, save);
        rule(this);
        form = new ScrollView(context);
        form.setFillViewport(true);
        LinearLayout fields = new LinearLayout(context);
        fields.setOrientation(VERTICAL);
        fields.setPadding(size(20), size(12), size(20), size(12));
        form.addView(fields);
        title = field("Title", draft.getString("title"), 27, false);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        subtitle = field("Subtitle", draft.optString("subtitle"), 19, false);
        body = field("Write your draft…", draft.getString("markdown"), 20, true);
        body.setLineSpacing(size(4), 1f);
        fields.addView(title);
        fields.addView(subtitle);
        rule(fields);
        fields.addView(body, new LayoutParams(-1, -2, 1));
        TextWatcher watcher = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                if (applyingSnapshot) return;
                checkpointRequired = true;
                update();
                changed.run();
            }
        };
        title.addTextChangedListener(watcher);
        subtitle.addTextChangedListener(watcher);
        body.addTextChangedListener(watcher);
        // Opening an existing draft for reading shouldn't start a blinking cursor.
        setFocusableInTouchMode(true);
        edit(-1, -1);
        if (key().startsWith("local:") && title.length() == 0) focus(title);
        else requestFocus();
    }

    private EditText field(String hint, String text, int sp, boolean multiline) {
        EditText field = new EditText(getContext());
        field.setBackground(null);
        field.setHint(hint);
        field.setHintTextColor(0xff777777);
        field.setTextColor(Color.BLACK);
        field.setTextSize(sp * scale);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES |
                (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI |
                (multiline ? EditorInfo.IME_ACTION_NONE : EditorInfo.IME_ACTION_NEXT));
        field.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false);
        field.setMinHeight(size(48));
        field.setPadding(0, size(11), 0, size(11));
        field.setText(text);
        return field;
    }

    String key() { return base.optString("id"); }
    boolean needsCheckpoint() { return checkpointRequired; }
    void checkpointed() { checkpointRequired = false; }
    JSONObject snapshot() { return base; }
    boolean matchesVersion(JSONObject draft) { return base.optString("version").equals(draft.optString("version")); }
    void suggestionCount(int count) {
        labelIfChanged(suggestions, count > 0 ? "Suggestions (" + count + ")" : "Suggestions");
    }
    boolean unsaved() {
        return base.has("local_modified") || !TextUtils.equals(title.getText(), base.optString("title"))
                || !TextUtils.equals(subtitle.getText(), base.optString("subtitle"))
                || !TextUtils.equals(body.getText(), base.optString("markdown"));
    }

    JSONObject writing() throws Exception {
        return Writing.pending(base, title.getText().toString(), subtitle.getText().toString(), body.getText().toString());
    }

    void saved(JSONObject snapshot) throws Exception {
        base = snapshot;
        applyingSnapshot = true;
        try {
            labelIfChanged(title, snapshot.getString("title"));
            labelIfChanged(subtitle, snapshot.getString("subtitle"));
            checkpointed();
        } finally { applyingSnapshot = false; }
        update();
    }

    private static void labelIfChanged(TextView view, String text) {
        if (!TextUtils.equals(view.getText(), text)) view.setText(text);
    }

    private void update() {
        String label = key().startsWith("local:") ? "New draft" : "My draft";
        labelIfChanged(heading, preview != null && title.length() > 0 ? title.getText().toString() : label);
        boolean available = Suggestions.available(base);
        if (links != null) links.setVisibility(available ? VISIBLE : GONE);
        suggestions.setVisibility(available ? VISIBLE : GONE);
        suggestions.setEnabled(!saving);
        boolean dirty = unsaved();
        boolean submit = !dirty && Suggestions.canSubmit(base);
        boolean inReview = !dirty && "in_review".equals(base.optString("status"));
        labelIfChanged(save, submit ? "Submit for review" : inReview ? "In review" : "Save draft");
        save.setEnabled(!saving && (submit || (dirty && !title.getText().toString().trim().isEmpty())));
    }

    void saving(boolean active) {
        saving = active;
        title.setEnabled(!active);
        subtitle.setEnabled(!active);
        body.setEnabled(!active);
        if (preview != null) preview.setEnabled(!active);
        update();
    }

    private Button action(String text, Runnable tap) {
        Button button = new Button(getContext());
        button.setAllCaps(false);
        button.setText(text);
        button.setOnClickListener(v -> { if (!saving) tap.run(); });
        return button;
    }

    private void focus(EditText input) {
        input.requestFocus();
        input.post(() -> getContext().getSystemService(InputMethodManager.class)
                .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT));
    }

    void hideKeyboard() {
        getContext().getSystemService(InputMethodManager.class).hideSoftInputFromWindow(getWindowToken(), 0);
    }

    private void clearBody() {
        // The title bar and its separator stay mounted across both views.
        links = null;
        removeViews(2, getChildCount() - 2);
    }

    private void edit(int start, int end) {
        clearBody();
        preview = null;
        beforeStrike = null;
        addView(form, new LayoutParams(-1, 0, 1));
        rule(this);
        LinearLayout bottom = row();
        bottom.setPadding(0, size(4), 0, 0);
        links = new LinearLayout(getContext());
        tab(links, action("Comments", comments), false);
        tab(links, action("History", history), false);
        bottom.addView(links);
        footerLogo(bottom);
        tab(bottom, action("Rendered", () -> render(-1)), false);
        tab(bottom, action("Markdown", () -> {}), true);
        update();
        if (start >= 0) {
            body.setSelection(start, end);
            focus(body);
            body.post(() -> body.bringPointIntoView(end));
        }
    }

    private void showPage(int index) {
        preview.showPage(index);
        page(preview.page, preview.pages());
    }

    private void render(int index) {
        try {
            hideKeyboard();
            Reading reading = new Reading(new Review.Revision(body.getText().toString(), new JSONArray()), true);
            if (index < 0) index = body.hasFocus() ? reading.rowAtSource(body.getSelectionStart()) / Manuscript.ROWS : 0;
            preview = new PaperView(getContext(), new JSONObject(), reading, new PaperView.Listener() {
                public void marker(JSONObject note) {}
                public void edit(JSONObject note) {}
                public void annotate(ProofMark mark) { apply(mark); }
                public void hint(String message) { Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show(); }
            });
            preview.setContentDescription("Rendered draft");
            clearBody();
            addView(preview, new LayoutParams(-1, 0, 1));
            preview.setAddText(appendButton());
            rule(this);
            Button undo = beforeStrike == null ? null : action("Undo strike", () -> {
                body.setText(beforeStrike);
                beforeStrike = null;
                render(preview.page);
            });
            footer(preview, action("<", () -> showPage(preview.page - 1)), action(">", () -> showPage(preview.page + 1)),
                    action("Rendered", () -> {}), action("Markdown", () -> {
                        int row = preview.page * Manuscript.ROWS;
                        int start = reading.sourceAt(reading.rows.get(row).at(0));
                        edit(start, start);
                    }), undo);
            showPage(index);
            update();
        } catch (Exception e) { Toast.makeText(getContext(), e.getMessage(), Toast.LENGTH_SHORT).show(); }
    }

    private Button appendButton() {
        Button append = action("+ Add text", () -> {
            if (body.length() > 0) {
                String text = body.getText().toString();
                if (!text.endsWith("\n\n")) body.append(text.endsWith("\n") ? "\n" : "\n\n");
            }
            edit(body.length(), body.length());
        });
        plain(append, 17);
        return append;
    }

    private void apply(ProofMark mark) {
        preview.clearSelection();
        try {
            boolean strike = mark.kind.equals("Delete");
            Manuscript.Passage range = preview.reading.passage(mark.selection, mark.kind, strike);
            if (strike) {
                beforeStrike = body.getText().toString();
                int start = range.start, end = range.end;
                if (end < beforeStrike.length() && beforeStrike.charAt(end) == ' '
                        && (start == 0 || Character.isWhitespace(beforeStrike.charAt(start - 1)))) end++;
                else if (start > 0 && beforeStrike.charAt(start - 1) == ' '
                        && (end == beforeStrike.length() || "\r\n.,!?;:".indexOf(beforeStrike.charAt(end)) >= 0)) start--;
                body.getText().delete(start, end);
                render(preview.page);
            } else if (mark.kind.equals("Insert")) {
                int at = mark.position.equals("before") ? range.start : range.end;
                edit(at, at);
            } else {
                edit(range.start, range.end);
            }
        } catch (Exception e) { Toast.makeText(getContext(), e.getMessage(), Toast.LENGTH_SHORT).show(); }
    }
}
