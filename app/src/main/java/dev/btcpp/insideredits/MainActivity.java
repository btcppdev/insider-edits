package dev.btcpp.insideredits;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.text.InputType;
import android.text.TextUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import dev.btcpp.insideredits.SuggestionPage.Section;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private static final String DEFAULT_IDENTITY = "https://btcpp.dev";
    private static final String REDIRECT = "dev.btcpp.insideredits://oauth/callback";
    private final java.util.concurrent.ExecutorService worker = Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService countWorker = Executors.newSingleThreadExecutor();
    private int countGeneration;
    private boolean counting, countsUnavailable, foreground;
    private final Runnable loadCount = this::loadVisibleCount;
    private final Map<String, Integer> suggestionCounts = new HashMap<>();
    private DraftGrid grid;
    private Suggestions incoming;
    private Section section;
    private int suggestionIndex;
    private boolean versionOpen;
    private TextView readerHeading;
    private boolean needsRefresh;
    private Vault vault;
    private JSONObject state, review;
    private String unsavedReviewKey;
    private LinearLayout root;
    private TextView status;
    private PaperView paper;
    private ReviewPage reader;
    private AuthorPage author;
    private long checkpointDeadline;
    private final Runnable checkpoint = () -> {
        try { checkpointWriting(); } catch (Exception e) { error(e); }
    };
    private JSONObject sidebarNote;
    private AlertDialog noteEditor;
    private ScrollView reviewList;
    private String exportData;
    private boolean busy;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private DeviceLogin pairing;
    private long nextPollAt;
    private boolean polling;
    private boolean refreshOnResume;
    private Runnable pendingPairingResult;
    private final Runnable poll = this::pollDevice;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        try {
            vault = new Vault(this); state = vault.read();
            if (!state.has("accounts")) state.put("accounts", new JSONObject());
            // The previous default is still a publishing site. Keep old workspaces
            // intact, but use the v1 server for new sign-ins.
            if (!state.has("editorial_api")) {
                if ("https://insider.btcpp.dev".equals(state.optString("insider"))) {
                    state.put("insider", Insider.DEFAULT_ORIGIN);
                }
                state.remove("oauth");
                state.put("editorial_api", "v1");
                save();
            }
            home();
            callback(getIntent());
        } catch (Exception e) { new AlertDialog.Builder(this).setTitle("Cannot open saved workspace").setMessage("Your saved data has not been replaced. " + e.getMessage()).setPositiveButton("Close", (d,w) -> finish()).show(); }
    }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); callback(intent); }
    private void save() throws Exception { vault.write(state); }
    private void error(Exception e) {
        if (author != null && e instanceof Insider.DraftChanged) {
            new AlertDialog.Builder(this).setTitle("Draft could not be updated")
                    .setMessage(e.getMessage())
                    .setNegativeButton("Keep editing", null)
                    .setPositiveButton("Keep as separate draft", (dialog, which) -> {
                        try {
                            JSONObject local = author.writing();
                            JSONObject copy = Writing.pending(Writing.blank(state.getJSONObject("session")),
                                    local.getString("title").trim() + " (copy)", local.getString("subtitle"), local.getString("markdown"));
                            Writing.store(workspace(), author.key(), copy, null, this::save);
                            home();
                            refresh();
                        } catch (Exception failure) { error(failure); }
                    }).show();
            return;
        }
        if (state.optJSONObject("session") != null && Insider.needsSignIn(e)) {
            new AlertDialog.Builder(this).setTitle("Session expired")
                    .setMessage("Reconnect with the same account to sync your drafts and reviews.")
                    .setNegativeButton("Stay offline", null)
                    .setPositiveButton("Reconnect", (d,w) -> {
                        state.remove("session");
                        state.remove("oauth");
                        try { save(); home(); } catch (Exception failure) { error(failure); }
                    }).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.app_name).setMessage(e.getMessage()).setPositiveButton("OK", null).show();
    }
    private LinearLayout column() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private TextView text(String value, int size) { TextView v = new TextView(this); v.setText(value); v.setTextSize(size); v.setTextColor(Color.BLACK); v.setPadding(6,6,6,6); return v; }
    private Button button(String title, Runnable run) { Button b = new Button(this); b.setText(title); b.setAllCaps(false); b.setOnClickListener(v -> { if (!busy) run.run(); }); return b; }
    private <T> void job(String message, Callable<T> task, Consumer<T> done) {
        job(message, task, done, this::error);
    }

    private <T> void job(String message, Callable<T> task, Consumer<T> done, Consumer<Exception> failed) {
        if (busy) return;
        busy = true;
        if (paper != null) paper.setEnabled(false);
        TextView indicator = status;
        CharSequence previous = indicator.getText();
        indicator.setText(message);
        worker.execute(() -> {
            try {
                T result = task.call();
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    busy = false;
                    indicator.setText(previous);
                    if (paper != null) paper.setEnabled(true);
                    if (author != null) author.saving(false);
                    done.accept(result);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    busy = false;
                    indicator.setText(previous);
                    if (paper != null) paper.setEnabled(true);
                    if (author != null) author.saving(false);
                    if (review != null && review.optBoolean("submitted")) {
                        home();
                        error(new Exception("Insider received the review, but local cleanup failed. " + e.getMessage()));
                        return;
                    }
                    if (review != null && incoming == null && reviewList != null) editor();
                    failed.accept(e);
                });
            }
        });
    }
    private String account() throws Exception {
        return state.getJSONObject("session").getString("account");
    }
    private JSONObject workspace() throws Exception {
        String account = account();
        JSONObject accounts = state.getJSONObject("accounts");
        if (!accounts.has(account)) accounts.put(account, new JSONObject().put("drafts", new JSONArray()).put("reviews", new JSONObject()));
        return accounts.getJSONObject(account);
    }
    private void home() {
        timer.removeCallbacks(checkpoint);
        checkpointDeadline = 0;
        if (author != null) author.hideKeyboard();
        author = null;
        incoming = null;
        readerHeading = null;
        grid = null;
        review = null;
        unsavedReviewKey = null;
        exportData = null;
        paper = null;
        reader = null;
        sidebarNote = null;
        reviewList = null;
        JSONObject session = state.optJSONObject("session");
        try {
            if (session != null) {
                HomePage page = new HomePage(this);
                root = page;
                JSONObject cache = workspace();
                boolean cleaned = Review.pruneReviews(cache);
                page.setBackgroundColor(Color.WHITE);
                setContentView(page);
                draftLibrary(page, cache, session);
                if (cleaned) save();
                return;
            }
            resetCounts();
            signInPage(null, null);
        } catch (Exception e) { error(e); }
    }

    private ScrollView scrollPage(HomePage page) {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.WHITE);
        scroll.addView(page);
        return scroll;
    }

    private void draftLibrary(HomePage page, JSONObject cache, JSONObject session) throws Exception {
        DraftList drafts = new DraftList(cache);
        page.setPadding(page.size(12), page.size(10), page.size(12), 0);
        LinearLayout header = page.row();
        int count = drafts.items.size();
        TextView title = page.type(count == 0 ? "Drafts" : "Drafts (" + count + ")", 21, true);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(page.size(6), 0, page.size(6), 0);
        status = title;
        header.addView(title);
        page.icon(header, R.drawable.ic_new_draft, "New draft", v -> { if (!busy) writeDraft(null); });
        Button reviews = button("Reviews", () -> {
            HomePage list = new HomePage(this);
            AlertDialog dialog = new AlertDialog.Builder(this).setView(scrollPage(list))
                    .setNegativeButton("Close", null).create();
            addSavedReviews(list, cache, dialog);
            dialog.show();
        });
        page.plain(reviews, 18);
        header.addView(reviews);
        page.icon(header, R.drawable.ic_refresh, "Refresh", v -> { if (!busy) refresh(); });
        page.icon(header, R.drawable.ic_info, getString(R.string.app_info), v -> { if (!busy) appInfo(session, cache); });

        LinearLayout sorts = new LinearLayout(this);
        sorts.setGravity(Gravity.CENTER);
        for (DraftList.Sort key : DraftList.Sort.values()) {
            boolean active = key == drafts.sort;
            String label = key.label + (active ? (drafts.ascending ? " ↑" : " ↓") : "");
            Button sort = button(label, () -> {
                try {
                    Object old = cache.opt("draft_order");
                    cache.put("draft_order", drafts.orderAfterTap(key));
                    try { save(); }
                    catch (Exception e) { cache.put("draft_order", old); throw e; }
                    home();
                } catch (Exception e) { error(e); }
            });
            page.tab(sorts, sort, active);
            String direction = drafts.ascending ? ", ascending" : ", descending";
            sort.setContentDescription("Sort by " + key.label + (active ? direction : ""));
        }
        // Account for font scaling and the actual draft count before fitting the tabs.
        header.measure(0, 0);
        sorts.measure(0, 0);
        int width = getResources().getDisplayMetrics().widthPixels - page.getPaddingLeft() - page.getPaddingRight();
        if (count > 0 && header.getMeasuredWidth() + sorts.getMeasuredWidth() + page.size(32) <= width) {
            header.addView(sorts, 2, new LinearLayout.LayoutParams(0, -2, 1));
            header.setPadding(0, 0, 0, page.size(5));
        } else {
            title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            if (count > 0) page.addView(sorts);
        }
        page.rule(page);
        if (!session.has("person")) page.label("Sign-in required to sync", 19, false);
        if (count == 0) {
            page.label("No drafts downloaded.", 21, false);
            return;
        }
        grid = new DraftGrid(page, drafts, suggestionCounts);
        grid.whenSettled(this::queueCounts);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            if (busy) return;
            JSONObject draft = drafts.items.get(position).draft;
            if (draft.optBoolean("mine") && draft.optBoolean("editable")) writeDraft(draft);
            else open(draft);
        });
        page.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void writeDraft(JSONObject draft) {
        JSONObject session = state.optJSONObject("session");
        if (session == null) return;
        if (!Insider.canWrite(session)) {
            AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Enable draft writing")
                    .setMessage("Approve writing on your phone or computer using the same Insider account.")
                    .setPositiveButton("Pair device", (d, which) -> deviceLogin())
                    .setNegativeButton("Cancel", null);
            if (draft != null && Suggestions.available(draft))
                dialog.setNeutralButton("Suggestions", (d, w) -> loadSuggestions(draft.optString("id")));
            dialog.show();
            return;
        }
        try {
            author = new AuthorPage(this, draft == null ? Writing.blank(session) : draft,
                    button("← Drafts", this::leaveWriting), button("Suggestions", () -> loadSuggestions(author.key())),
                    button("Save draft", () -> {
                        if (author.unsaved()) saveDraft();
                        else confirmSubmission();
                    }),
                    () -> loadReviews(author.key(), Section.COMMENTS),
                    () -> loadReviews(author.key(), Section.HISTORY), this::scheduleCheckpoint);
            author.suggestionCount(suggestionCounts.getOrDefault(author.key(), 0));
            root = author;
            status = author.heading;
            setContentView(author);
        } catch (Exception e) { error(e); }
    }

    private void scheduleCheckpoint() {
        // Batch short pauses between words, but don't postpone recovery forever
        // when handwriting or typing continuously.
        long now = SystemClock.uptimeMillis();
        if (checkpointDeadline == 0) checkpointDeadline = now + 10000;
        timer.removeCallbacks(checkpoint);
        timer.postAtTime(checkpoint, Math.min(now + 2000, checkpointDeadline));
    }

    private void checkpointWriting() throws Exception {
        timer.removeCallbacks(checkpoint);
        checkpointDeadline = 0;
        if (author == null || busy || !author.needsCheckpoint()) return;
        JSONObject cache = workspace();
        Writing.store(cache, author.key(), author.unsaved() ? author.writing() : null, null, this::save);
        author.checkpointed();
    }

    private void leaveWriting() {
        if (!author.unsaved()) {
            try { checkpointWriting(); home(); } catch (Exception e) { error(e); }
            return;
        }
        new AlertDialog.Builder(this).setTitle("Unsaved draft")
                .setPositiveButton("Keep on device", (dialog, which) -> {
                    try { checkpointWriting(); home(); } catch (Exception e) { error(e); }
                })
                .setNeutralButton("Discard changes", (dialog, which) -> {
                    try {
                        Writing.store(workspace(), author.key(), null, null, this::save);
                        home();
                    } catch (Exception e) { error(e); }
                })
                .setNegativeButton("Keep editing", null).show();
    }

    private void saveDraft() {
        try {
            author.hideKeyboard();
            checkpointWriting();
            JSONObject cache = workspace();
            String key = author.key();
            JSONObject text = cache.getJSONObject("writing").getJSONObject(key);
            String owner = account();
            Insider api = new Insider(state.getJSONObject("session"), Api::request);
            author.saving(true);
            job("Saving…", () -> {
                api.ready(owner, this::save);
                return api.saveDraft(text);
            }, saved -> {
                try {
                    Writing.store(cache, key, null, saved, this::save);
                    author.saved(saved);
                    Toast.makeText(this, "Draft saved to Insider", Toast.LENGTH_SHORT).show();
                } catch (Exception e) { error(e); }
            });
        } catch (Exception e) { error(e); }
    }

    private void confirmSubmission() {
        JSONObject shown = author.snapshot();
        if (!Suggestions.canSubmit(shown) || author.unsaved()) return;
        author.hideKeyboard();
        new AlertDialog.Builder(this).setTitle("Submit for review?")
                .setMessage("“" + shown.optString("title") + "” will be marked In review and stay unpublished.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Submit", (dialog, which) -> {
                    if (busy || author == null || author.snapshot() != shown || author.unsaved()) return;
                    try {
                        checkpointWriting();
                        String owner = account();
                        Insider api = new Insider(state.getJSONObject("session"), Api::request);
                        author.saving(true);
                        job("Submitting…", () -> {
                            api.ready(owner, this::save);
                            return api.submitForReview(shown);
                        }, saved -> {
                            try {
                                Writing.store(workspace(), saved.getString("id"), null, saved, this::save);
                                author.saved(saved);
                                Toast.makeText(this, "Submitted for review", Toast.LENGTH_SHORT).show();
                            } catch (Exception e) { error(e); }
                        });
                    } catch (Exception e) { error(e); }
                }).show();
    }

    // Reviews can change without changing updated_at. Keep badge counts only
    // until the next explicit refresh or account change.
    private void resetCounts() {
        countGeneration++;
        suggestionCounts.clear();
        countsUnavailable = false;
        timer.removeCallbacks(loadCount);
    }

    private boolean canCount() {
        return foreground && !counting && !countsUnavailable && !busy
                && grid != null && grid.getParent() == root;
    }

    private void queueCounts() {
        if (!canCount()) return;
        timer.removeCallbacks(loadCount);
        timer.post(loadCount);
    }

    private void loadVisibleCount() {
        if (!canCount()) return;
        String id = grid.nextCount(suggestionCounts);
        if (id == null) return;
        int generation = countGeneration;
        try {
            JSONObject session = state.getJSONObject("session");
            if (!session.has("token") || session.optLong("expires_at", Long.MAX_VALUE) <= System.currentTimeMillis()) return;
            Insider api = new Insider(new JSONObject(session, new String[]{"insider", "token"}), Api::request);
            counting = true;
            countWorker.execute(() -> {
                int result;
                try { result = api.suggestionCount(id); }
                catch (Api.HttpError e) { result = e.status == 403 || e.status == 404 ? 0 : -1; }
                catch (Exception offline) { result = -1; }
                int count = result;
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    counting = false;
                    if (generation == countGeneration && !suggestionCounts.containsKey(id)) {
                        if (count < 0) countsUnavailable = true;
                        else {
                            suggestionCounts.put(id, count);
                            if (grid != null && grid.getParent() == root && count > 0) grid.showCount(id, count);
                            if (author != null && id.equals(author.key())) author.suggestionCount(count);
                        }
                    }
                    queueCounts();
                });
            });
        } catch (Exception unavailable) {
            counting = false;
            countsUnavailable = true;
        }
    }

    private void loadSuggestions(String id) {
        loadReviews(id, Section.SUGGESTIONS);
    }

    private void loadReviews(String id, Section requested) {
        if (busy) return;
        try {
            if (author != null) {
                author.hideKeyboard();
                checkpointWriting();
            }
            String owner = account();
            Insider api = new Insider(state.getJSONObject("session"), Api::request);
            if (author != null) author.saving(true);
            job("Loading…", () -> {
                api.ready(owner, this::save);
                return review == null ? api.suggestions(id) : api.discussion(id);
            }, data -> receivedSuggestions(data, requested, 0, null));
        } catch (Exception e) { error(e); }
    }

    private void receivedSuggestions(Suggestions data, Section requested, int index, String message) {
        try {
            String id = data.draft.getString("id");
            if (review == null) {
                JSONObject cache = workspace(), writing = cache.optJSONObject("writing");
                JSONObject local = writing == null ? null : writing.optJSONObject(id);
                Writing.store(cache, id, local, data.draft, this::save);
                suggestionCounts.put(id, data.open.size());
            }
            incoming = data;
            needsRefresh = false;
            if (message != null) Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            if (message != null && data.open.isEmpty()) closeSuggestions();
            else showReviews(requested, index);
        } catch (Exception e) { error(e); }
    }

    private void closeSuggestions() {
        if (busy) return;
        JSONObject draft = incoming.draft;
        incoming = null;
        if (review != null) {
            root = reader;
            status = readerHeading;
            setContentView(reader);
        } else if (author == null) {
            home();
        } else if (author.unsaved() || author.matchesVersion(draft)) {
            author.suggestionCount(suggestionCounts.getOrDefault(author.key(), 0));
            root = author;
            status = author.heading;
            setContentView(author);
        } else {
            // Rebuild both the Markdown fields and the rendered view from the server.
            writeDraft(draft);
        }
    }

    private boolean unsavedWriting() throws Exception {
        if (author != null) return author.unsaved();
        JSONObject writing = workspace().optJSONObject("writing");
        return writing != null && writing.has(incoming.draft.getString("id"));
    }

    private void showReviews(Section requested, int position) {
        if (busy || (review != null && requested != Section.COMMENTS)) return;
        try {
            String id = incoming.draft.getString("id");
            int index = Math.max(0, Math.min(position, incoming.open.size() - 1));
            Button back = button(author == null && review == null ? "← Drafts" : "← Draft", this::closeSuggestions);
            SuggestionPage page = new SuggestionPage(this, back, () -> loadReviews(id, requested), requested,
                    review != null ? null : tab -> showReviews(tab, index), null);
            page.threadActions(state.getJSONObject("session").getString("person"), this::composeComment,
                    thread -> sendComment(thread, null, null, false));
            if (requested == Section.COMMENTS) {
                page.comments(incoming);
            } else if (requested == Section.HISTORY) {
                page.history(incoming, selected -> showVersion(selected, null, false));
            } else {
                boolean unsaved = unsavedWriting();
                page.show(incoming, index, unsaved);
                if (!incoming.open.isEmpty()) {
                    page.actions(index, incoming.open.size(),
                            button("<", () -> showReviews(requested, index - 1)),
                            button(">", () -> showReviews(requested, index + 1)),
                            button("Decline", () -> confirmDecision(index, false)),
                            button("Accept", () -> confirmDecision(index, true)), !unsaved && !needsRefresh);
                }
            }
            section = requested;
            suggestionIndex = index;
            versionOpen = false;
            status = page.heading;
            root = page;
            setContentView(page);
        } catch (Exception e) { error(e); }
    }

    private void composeComment(JSONObject thread) {
        if (busy) return;
        HomePage panel = new HomePage(this);
        panel.label(thread == null ? "New comment" : "Reply to " + Suggestions.name(thread), 23, true);
        if (thread != null) {
            TextView context = panel.label(thread.optString("body"), 17, false);
            context.setMaxLines(3);
            context.setEllipsize(TextUtils.TruncateAt.END);
        }
        EditText input = field(panel, thread == null ? "Comment" : "Reply", "");
        input.setTextSize(19 * panel.scale);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES |
                InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(3);
        input.setMaxLines(7);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(panel)
                .setPositiveButton("Send", null).setNegativeButton("Cancel", null).create();
        dialog.show();
        dialog.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * .92f), -2);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        input.requestFocus();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> sendComment(thread, input, dialog, false));
    }

    private void sendingComment(AlertDialog dialog, EditText input, boolean sending) {
        if (dialog == null) return;
        dialog.setCancelable(!sending);
        input.setEnabled(!sending);
        Button send = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        send.setText(sending ? "Sending…" : "Send");
        send.setEnabled(!sending);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!sending);
    }

    private void sendComment(JSONObject thread, EditText input, AlertDialog dialog, boolean retry) {
        if (busy || incoming == null) return;
        String text = input == null ? null : input.getText().toString();
        if (input != null && text.trim().isEmpty()) { input.setError("Write a comment first."); return; }
        try {
            String owner = account();
            Insider api = new Insider(state.getJSONObject("session"), Api::request);
            Suggestions shown = incoming;
            String rootId = thread == null ? "" : thread.getString("id");
            int offset = ((SuggestionPage) root).scroll.getScrollY();
            sendingComment(dialog, input, true);
            job("Sending…", () -> {
                api.ready(owner, this::save);
                return api.comment(shown, rootId, text, retry);
            }, data -> {
                if (dialog != null) dialog.dismiss();
                incoming = data;
                if (review == null) suggestionCounts.put(data.draft.optString("id"), data.open.size());
                showReviews(section, suggestionIndex);
                ScrollView scroll = ((SuggestionPage) root).scroll;
                scroll.post(() -> scroll.scrollTo(0, thread == null ? scroll.getChildAt(0).getHeight() : offset));
            }, failure -> {
                sendingComment(dialog, input, false);
                if (dialog != null) {
                    if (Insider.needsSignIn(failure)) dialog.dismiss();
                    else dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v ->
                            sendComment(thread, input, dialog, true));
                }
                error(failure);
            });
        } catch (Exception e) { sendingComment(dialog, input, false); error(e); }
    }

    private void showVersion(JSONObject selected, JSONObject base, boolean full) {
        if (busy) return;
        try {
            String id = incoming.draft.getString("id");
            SuggestionPage page = new SuggestionPage(this,
                    button("← History", () -> showReviews(Section.HISTORY, suggestionIndex)),
                    () -> loadReviews(id, Section.HISTORY), Section.HISTORY, null,
                    SuggestionPage.versionLabel(incoming.versions, selected));
            page.version(incoming, selected, base, full, unsavedWriting(),
                    button("Compare with…", () -> chooseComparison(selected)),
                    button(full ? "Changes" : "Full text", () -> showVersion(selected, base, !full)),
                    button("Restore…", () -> confirmRestore(selected)));
            if (needsRefresh) page.disableDecisions();
            versionOpen = true;
            status = page.heading;
            root = page;
            setContentView(page);
        } catch (Exception e) { error(e); }
    }

    private void chooseComparison(JSONObject selected) {
        List<JSONObject> options = new ArrayList<>(incoming.versions);
        options.remove(selected);
        String[] labels = new String[options.size() + 1];
        labels[0] = "Current draft";
        for (int i = 0; i < options.size(); i++) {
            JSONObject item = options.get(i);
            labels[i + 1] = SuggestionPage.versionLabel(incoming.versions, item) + "\n" + SuggestionPage.versionInfo(item);
        }
        new AlertDialog.Builder(this).setTitle("Compare with").setItems(labels, (dialog, index) ->
                showVersion(selected, index == 0 ? null : options.get(index - 1), false))
                .setNegativeButton("Cancel", null).show();
    }

    private void confirmRestore(JSONObject selected) {
        if (needsRefresh || busy) return;
        Suggestions shown = incoming;
        String version = SuggestionPage.versionLabel(shown.versions, selected);
        new AlertDialog.Builder(this).setTitle("Restore " + version + "?")
                .setMessage("Replace the current title, subtitle and text? The current draft will stay in History.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Restore", (dialog, which) -> {
                    if (busy || incoming != shown || needsRefresh) return;
                    try {
                        if (unsavedWriting()) throw new Exception("Save your draft before restoring.");
                        String owner = account();
                        Insider api = new Insider(state.getJSONObject("session"), Api::request);
                        needsRefresh = true;
                        ((SuggestionPage) root).disableDecisions();
                        job("Restoring…", () -> {
                            api.ready(owner, this::save);
                            return api.restore(shown, selected);
                        }, saved -> {
                            try {
                                Writing.store(workspace(), saved.getString("id"), null, saved, this::save);
                                incoming = null;
                                if (author == null) home();
                                else writeDraft(saved);
                                Toast.makeText(this, version + " restored", Toast.LENGTH_SHORT).show();
                            } catch (Exception e) { error(e); }
                        });
                    } catch (Exception e) { error(e); }
                }).show();
    }

    private void confirmDecision(int index, boolean accept) {
        if (needsRefresh || (author != null && author.unsaved())) return;
        Suggestions shown = incoming;
        String action = accept ? "Accept" : "Decline";
        new AlertDialog.Builder(this).setTitle(action + " suggestion?")
                .setMessage(Suggestions.name(shown.open.get(index)) + " · " + shown.draft.optString("title"))
                .setNegativeButton("Cancel", null)
                .setPositiveButton(action, (dialog, which) -> {
                    if (busy || incoming != shown || needsRefresh) return;
                    try {
                        String owner = account();
                        Insider api = new Insider(state.getJSONObject("session"), Api::request);
                        needsRefresh = true;
                        ((SuggestionPage) root).disableDecisions();
                        job(accept ? "Accepting…" : "Declining…", () -> {
                            api.ready(owner, this::save);
                            return api.decide(shown, index, accept);
                        }, data -> receivedSuggestions(data, Section.SUGGESTIONS, index, accept ? "Suggestion accepted" : "Suggestion declined"));
                    } catch (Exception e) { error(e); }
                }).show();
    }

    private String installedVersion() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            long build = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? info.getLongVersionCode() : info.versionCode;
            if (!TextUtils.isEmpty(info.versionName)) return getString(R.string.app_version, info.versionName, build);
        } catch (PackageManager.NameNotFoundException ignored) {
            // Connection details remain useful even if package metadata is unavailable.
        }
        return getString(R.string.app_version_unavailable);
    }

    private void appInfo(JSONObject session, JSONObject cache) {
        HomePage panel = new HomePage(this);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(panel).create();
        LinearLayout header = panel.row();
        LinearLayout title = column();
        title.addView(panel.type(getString(R.string.app_info), 27, true));
        title.addView(panel.type(installedVersion(), 17, false));
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button close = button("Close", dialog::dismiss);
        panel.plain(close, 18);
        header.addView(close);
        header.setPadding(0, 0, 0, panel.size(10));
        HomePage details = new HomePage(this);
        details.setPadding(0, 0, 0, 0);
        for (var entry : ConnectionInfo.details(session, cache).entrySet()) {
            panel.rule(details);
            details.label(entry.getKey(), 17, true).setPadding(0, panel.size(5), 0, panel.size(2));
            TextView value = details.label(entry.getValue(), 20, false);
            value.setPadding(0, 0, 0, panel.size(6));
        }
        panel.addView(scrollPage(details));
        dialog.show();
        dialog.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * .94f), -2);
    }

    private void addSavedReviews(HomePage page, JSONObject cache, AlertDialog menu) {
        JSONObject saved = cache.optJSONObject("reviews");
        if (saved == null || saved.length() == 0) {
            page.label("No saved reviews yet.", 22, true);
            return;
        }
        page.label("Saved reviews", 26, true);
        for (var keys = saved.keys(); keys.hasNext();) {
            JSONObject item = saved.optJSONObject(keys.next());
            if (item == null) continue;
            String revision = item.optString("revision");
            String version = item.optString("publication_version", revision.substring(0, Math.min(8, revision.length())));
            String label = Review.locked(item) ? " · Resume upload" : "";
            page.addButton(button(item.optString("title") + label + "\n" + version, () -> {
                menu.dismiss();
                review = item;
                editor();
            }), false);
        }
    }
    private EditText field(LinearLayout parent, String hint, String value) {
        EditText input = new EditText(this); input.setHint(hint); input.setText(value); input.setTextSize(18); parent.addView(input); return input;
    }
    private void deviceLogin() {
        try {
            String identity = Api.origin(state.optString("identity", DEFAULT_IDENTITY));
            String insider = Api.origin(state.optString("insider", Insider.DEFAULT_ORIGIN));
            if (state.remove("oauth") != null) save();
            job("Connecting…", () -> new DeviceLogin(identity, insider, Api::request, SystemClock.elapsedRealtime()),
                    login -> signInPage(login, insider));
        } catch (Exception e) { error(e); }
    }

    private void signInPage(DeviceLogin login, String insider) {
        SignInPage page = new SignInPage(this);
        root = page;
        pairing = login;
        if (login == null) {
            Button signIn = button("Sign in with QR code", this::deviceLogin);
            page.welcome(signIn);
            status = signIn;
        } else {
            page.pairing(login, insider, button("Cancel", this::cancelPairing));
            polling = false;
            waitForNextPoll(login);
        }
        ScrollView scroll = scrollPage(page);
        scroll.setFillViewport(true);
        setContentView(scroll);
    }

    private void cancelPairing() {
        timer.removeCallbacks(poll);
        pendingPairingResult = null;
        pairing = null;
        home();
    }

    private void waitForNextPoll(DeviceLogin login) {
        long now = SystemClock.elapsedRealtime();
        nextPollAt = now + login.delay(now);
        schedulePoll();
    }

    private void schedulePoll() {
        if (!foreground || pairing == null || polling) return;
        timer.removeCallbacks(poll);
        timer.postDelayed(poll, Math.max(0L, nextPollAt - SystemClock.elapsedRealtime()));
    }

    // A device token can only be collected once. Keep an in-flight result in
    // memory across a pause instead of polling twice or syncing while asleep.
    private void pairingResult(DeviceLogin login, Runnable deliver) {
        if (pairing != login || isDestroyed()) return;
        polling = false;
        if (foreground) deliver.run();
        else pendingPairingResult = deliver;
    }

    private void pollDevice() {
        DeviceLogin login = pairing;
        if (!foreground || login == null || polling) return;
        polling = true;
        worker.execute(() -> {
            try {
                JSONObject session = login.poll(SystemClock.elapsedRealtime());
                runOnUiThread(() -> {
                    if (session == null) {
                        if (pairing != login || isDestroyed()) return;
                        polling = false;
                        waitForNextPoll(login);
                    } else {
                        pairingResult(login, () -> {
                            pairing = null;
                            home();
                            signIn(() -> session);
                        });
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> pairingResult(login, () -> {
                    cancelPairing();
                    error(e);
                }));
            }
        });
    }

    private void signIn(Callable<JSONObject> credentials) {
        JSONObject existing = state.optJSONObject("session");
        job("Signing in…", () -> {
            JSONObject session = credentials.call();
            new Insider(session, Api::request).connect();
            if (existing != null && !existing.getString("account").equals(session.getString("account")))
                throw new Exception("Approve writing using the same Insider account.");
            if (existing != null && !Insider.canWrite(session))
                throw new Exception("The new sign-in needs insider:write permission. Your current session is unchanged.");
            return session;
        }, session -> {
            try {
                state.remove("oauth");
                state.put("session", session);
                save();
                home();
                if (foreground) refresh();
                else refreshOnResume = true;
            } catch (Exception e) { error(e); }
        });
    }

    // A browser sign-in started before the upgrade may still be returning.
    private void callback(Intent intent) {
        if (!state.has("oauth") || busy || pairing != null || state.has("session")) return;
        Uri uri = intent.getData(); if (uri == null || !REDIRECT.equals(uri.getScheme() + "://" + uri.getHost() + uri.getPath())) return;
        intent.setData(null);
        try {
            JSONObject pending = state.optJSONObject("oauth");
            if (pending == null || !pending.getString("state").equals(uri.getQueryParameter("state")) || System.currentTimeMillis() - pending.getLong("created") > 600000) throw new Exception("Login expired or did not match this device. Please sign in again.");
            state.remove("oauth"); save();
            String code = uri.getQueryParameter("code");
            if (code == null || uri.getQueryParameter("error") != null) throw new Exception("Login was not completed.");
            String issuer = uri.getQueryParameter("iss");
            if (issuer != null && !issuer.equals(pending.getString("identity"))) throw new Exception("Unexpected sign-in server.");
            signIn(() -> Insider.exchange(pending, code, REDIRECT, Api::request));
        } catch (Exception e) { error(e); }
    }

    private void refresh() {
        try {
            JSONObject cache = workspace();
            String owner = account();
            Insider api = new Insider(state.getJSONObject("session"), Api::request);
            job("Syncing…", () -> {
                api.ready(owner, this::save);
                return new JSONObject().put("drafts", api.drafts(cache.getJSONArray("drafts")));
            }, result -> {
                try {
                    JSONArray previous = cache.getJSONArray("drafts");
                    Object refreshed = cache.opt("drafts_refreshed_at");
                    cache.put("drafts", result.getJSONArray("drafts"))
                            .put("drafts_refreshed_at", System.currentTimeMillis());
                    try { save(); }
                    catch (Exception e) {
                        cache.put("drafts", previous).put("drafts_refreshed_at", refreshed);
                        throw e;
                    }
                    resetCounts();
                    home();
                } catch (Exception e) { error(e); }
            });
        } catch (Exception e) { error(e); }
    }
    private void open(JSONObject draft) {
        try {
            JSONObject reviews = workspace().getJSONObject("reviews");
            String id = draft.getString("id") + ":" + draft.optString("publication_version", draft.getString("revision"));
            review = reviews.optJSONObject(id);
            unsavedReviewKey = null;
            if (review == null) {
                JSONObject item = new JSONObject().put("id", UUID.randomUUID().toString())
                        .put("draft_id", draft.getString("id")).put("title", draft.getString("title"))
                        .put("subtitle", draft.optString("subtitle")).put("markdown", draft.getString("markdown"))
                        .put("revision", draft.getString("revision")).put("layout", Manuscript.LAYOUT)
                        .put("notes", new JSONArray());
                if (draft.has("publication_version")) item.put("publication_version", draft.getString("publication_version"));
                // Browsing a draft should not recreate a saved review after sending.
                review = item;
                unsavedReviewKey = id;
            }
            editor();
        } catch (Exception e) { error(e); }
    }

    private void editor() {
        boolean same = paper != null && paper.review == review;
        if (!same) sidebarNote = null;
        showEditor(!same || paper.reading.rendered, same ? paper.page : 0);
    }

    private void changeView(boolean rendered) {
        PaperView previous = paper;
        if (previous.reading.rendered == rendered) return;
        showEditor(rendered, 0);
        goTo(paper.reading.pageFor(previous.reading, previous.page));
    }

    private void goTo(int page) {
        paper.showPage(page);
        reader.page(paper.page, paper.pages());
    }

    private void showNotes(JSONObject note) {
        if (busy) return;
        sidebarNote = note;
        reader.showNotes(paper, note, button("×", this::hideNotes));
    }

    private void hideNotes() {
        sidebarNote = null;
        reader.hideNotes();
    }

    private void showEditor(boolean rendered, int page) {
        boolean locked = Review.locked(review);
        JSONArray notes = Review.notes(review);
        String notice = locked ? "Upload incomplete" : "";
        Reading reading;
        try {
            if (!locked) Review.identifyNotes(notes);
            if (!Manuscript.LAYOUT.equals(review.optString("layout"))) Review.layout(review);
            String source = review.getString("markdown");
            Review.Revision revision;
            try { revision = new Review.Revision(source, notes); }
            catch (Exception conflict) {
                revision = new Review.Revision(source, new JSONArray());
                notice = "Conflicting edits · showing original";
            }
            reading = new Reading(revision, rendered);
        } catch (Exception e) { error(e); return; }

        reviewList = null;
        reader = new ReviewPage(this, locked, this::openNote);
        root = reader;
        String reviewTitle = locked ? "Resume review" : "Review & send";
        status = readerHeading = reader.header(button("← Drafts", this::home), review.optString("title"),
                button("Comments", () -> loadReviews(review.optString("draft_id"), Section.COMMENTS)),
                button(reviewTitle, this::finishReview));
        paper = new PaperView(this, review, reading, new PaperView.Listener() {
            public void marker(JSONObject note) { showNotes(note); }
            public void edit(JSONObject note) { openNote(note); }
            public void annotate(ProofMark mark) { addNote(mark); }
            public void hint(String message) { Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show(); }
        });
        if (!notice.isEmpty()) reader.label(notice, 16, true);
        reader.attachPaper(paper, locked ? null : button("+ Add text", () -> editEnding(null)));
        if (sidebarNote != null && notes.length() > 0) showNotes(sidebarNote);

        Button undo = null;
        if (!locked) {
            JSONArray local = review.optJSONArray("notes");
            JSONObject last = local == null ? null : local.optJSONObject(local.length() - 1);
            if (last != null && last.optBoolean("strike") && last.optString("kind").equals("Delete")) {
                undo = button("Undo strike", () -> {
                    try { updateNote(last, null, false); } catch (Exception e) { error(e); }
                });
            }
        }
        reader.footer(paper, button("<", () -> goTo(paper.page - 1)), button(">", () -> goTo(paper.page + 1)),
                button("Rendered", () -> changeView(true)), button("Markdown", () -> changeView(false)), undo);
        goTo(page);
        setContentView(reader);
    }

    private void addNote(ProofMark mark) {
        if (editingNote()) return;
        try {
            JSONObject existing = mark.circled ? null : paper.reading.touched(mark.selection);
            if (existing != null) {
                paper.clearSelection();
                openNote(existing);
                return;
            }
            boolean strike = mark.kind.equals("Delete");
            Manuscript.Passage passage = paper.reading.passage(mark.selection, mark.kind, strike);
            JSONObject note = new JSONObject().put("line", passage.line).put("start", passage.start)
                    .put("kind", mark.kind).put("text", "").put("quote", passage.quote)
                    .put("replacement", "").put("confirmed", strike);
            if (!mark.position.isEmpty()) note.put("position", mark.position);
            if (strike) {
                note.put("strike", true);
                updateNote(note, note, true);
            } else editNote(note, true);
        } catch (Exception e) { paper.clearSelection(); error(e); }
    }

    private void openNote(JSONObject note) {
        if (busy || editingNote()) return;
        if (reviewList == null) goTo(paper.reading.noteRow(note) / Manuscript.ROWS);
        if (Review.locked(review)) return;
        if (Review.atEnd(note)) editEnding(note);
        else editNote(note, false);
    }

    private void finishReview() {
        int scrollY = reviewList == null ? 0 : reviewList.getScrollY();
        boolean locked = Review.locked(review);
        JSONArray notes = Review.notes(review);
        ReviewPage view = new ReviewPage(this, locked, this::openNote);
        root = view;
        view.header(button("← Editor", this::editor), review.optString("title"), button("Export", this::export));
        int edits = 0, comments = 0, pending = 0;
        for (int i = 0; i < notes.length(); i++) {
            JSONObject note = notes.optJSONObject(i);
            if (!note.optBoolean("confirmed")) pending++;
            else if (Review.changesText(note.optString("kind"))) edits++;
            else comments++;
        }
        List<String> counts = new ArrayList<>();
        if (edits > 0) counts.add(edits + (edits == 1 ? " edit" : " edits"));
        if (comments > 0) counts.add(comments + (comments == 1 ? " comment" : " comments"));
        if (pending > 0) counts.add(pending + " unfinished");
        view.label(counts.isEmpty() ? "No changes" : String.join("   ·   ", counts), 21, true);
        Review.Revision revision = null;
        String problem = null;
        try {
            revision = new Review.Revision(review.getString("markdown"), notes);
            if (!review.has("publication_version"))
                throw new Exception("This review predates the v1 API. Export it and open a refreshed draft.");
            if (pending > 0) throw new Exception("Confirm or discard unfinished notes.");
            Review.plan(review);
        } catch (Exception e) { problem = e.getMessage(); }
        reviewList = view.changes(notes, revision);
        if (scrollY > 0) {
            ScrollView list = reviewList;
            list.post(() -> list.scrollTo(0, scrollY));
        }
        if (problem != null && notes.length() != 0) view.label(problem, 16, true);
        LinearLayout bottom = view.row();
        bottom.setPadding(0, view.size(8), 0, 0);
        status = view.type(locked ? "Upload incomplete" : "", 16, false);
        bottom.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        Button send = button(locked ? "Resume upload" : "Send review", () -> {
            try { submit(Review.commands(review)); } catch (Exception e) { error(e); }
        });
        view.control(bottom, send, true, false);
        if (problem != null) { send.setEnabled(false); send.setAlpha(.45f); }
        setContentView(view);
    }

    private void submit(List<JSONObject> commands) {
        if (review.optBoolean("submitted")) return;
        try {
            save();
            JSONObject cache = workspace(), sending = review;
            String owner = account();
            Insider api = new Insider(state.getJSONObject("session"), Api::request);
            job("Sending…", () -> {
                api.ready(owner, this::save);
                api.submit(sending, commands, () -> {
                    if (sending.optBoolean("submitted")) Review.pruneReviews(cache);
                    save();
                });
                return sending;
            }, result -> {
                home();
                Toast.makeText(this, "Review sent to Insider", Toast.LENGTH_SHORT).show();
            });
        } catch (Exception e) { error(e); }
    }
    private void export() {
        exportData = review.toString();
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "insider-review-" + review.optString("id") + ".json");
        try { startActivityForResult(intent, 1); } catch (Exception e) { error(e); }
    }
    private EditText writingField(LinearLayout parent, String hint, String value) {
        EditText input = field(parent, hint, value);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setMinLines(2);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setSelection(input.length());
        return input;
    }

    private void updateNote(JSONObject old, JSONObject replacement, boolean fresh) throws Exception {
        if (Review.locked(review) || busy) return;
        if (replacement != null) {
            replacement.put("local_id", fresh ? UUID.randomUUID().toString() : old.getString("local_id"));
            Review.locate(replacement, review.getString("markdown"), Review.layout(review));
        }
        JSONArray target = review.getJSONArray("notes");
        int at = target.length();
        if (!fresh) {
            at = -1;
            for (String key : new String[]{"notes", "converted_notes"}) {
                JSONArray array = review.optJSONArray(key);
                if (array == null) continue;
                for (int i = 0; i < array.length(); i++) {
                    if (Review.sameNote(array.optJSONObject(i), old)) { target = array; at = i; break; }
                }
                if (at >= 0) break;
            }
            if (at < 0) {
                if (replacement == null) return;
                throw new Exception("This change was removed. Copy any text you want to keep, then tap ×.");
            }
        }
        JSONArray changed = new JSONArray();
        for (int i = 0; i < target.length(); i++) {
            if (i != at) changed.put(target.get(i));
            else if (replacement != null) changed.put(replacement);
        }
        if (fresh) changed.put(replacement);
        String key = target == review.optJSONArray("notes") ? "notes" : "converted_notes";
        review.put(key, changed);
        try {
            if (replacement != null && replacement.optBoolean("confirmed") && Review.changesText(replacement.optString("kind")))
                new Review.Revision(review.getString("markdown"), Review.notes(review));
            if (unsavedReviewKey != null) workspace().getJSONObject("reviews").put(unsavedReviewKey, review);
            save();
            unsavedReviewKey = null;
        } catch (Exception e) {
            if (unsavedReviewKey != null) workspace().getJSONObject("reviews").remove(unsavedReviewKey);
            review.put(key, target);
            throw e;
        }
        if (sidebarNote != null) {
            if (replacement != null) sidebarNote = replacement;
            else if (Review.sameNote(sidebarNote, old)) {
                JSONArray remaining = Review.notes(review);
                sidebarNote = remaining.optJSONObject(remaining.length() - 1);
            }
        }
        if (reviewList != null) { finishReview(); return; }
        editor();
        if (replacement != null) goTo(paper.reading.noteRow(replacement) / Manuscript.ROWS);
    }

    private ArrayAdapter<String> noteChoices(String[] choices) {
        HomePage page = (HomePage) root;
        return new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, choices) {
            private View sized(View item) {
                TextView text = (TextView) item;
                text.setTextSize(17 * page.scale);
                text.setMinHeight(page.size(48));
                return text;
            }
            @Override public View getView(int at, View old, android.view.ViewGroup parent) {
                return sized(super.getView(at, old, parent));
            }
            @Override public View getDropDownView(int at, View old, android.view.ViewGroup parent) {
                return sized(super.getDropDownView(at, old, parent));
            }
        };
    }

    private boolean editingNote() {
        return noteEditor != null && noteEditor.isShowing();
    }

    private void editEnding(JSONObject note) {
        HomePage fields = new HomePage(this);
        EditText text = writingField(fields, "New paragraph", note == null ? "" : note.optString("replacement"));
        text.setMinLines(4);
        EditText comment = writingField(fields, "Optional note to the author", note == null ? "" : note.optString("text"));
        writingActions(fields, text, comment);
        text.requestFocus();
        noteDialog(fields, fields.type("End of article", 19, true), note, note == null, true,
                confirm -> Review.appendNote(review.getString("markdown"),
                text.getText().toString(), comment.getText().toString(), confirm));
    }

    private void editNote(JSONObject note, boolean fresh) {
        HomePage fields = new HomePage(this);
        if (!note.optString("question").isEmpty()) fields.addView(text(note.optString("question"), 18));
        String[] kinds = {"Comment", "Delete", "Insert", "Replace", "Move", "Fact-check", "Stet"};
        Spinner kind = new Spinner(this);
        kind.setAdapter(noteChoices(kinds));
        for (int i = 0; i < kinds.length; i++) if (kinds[i].equals(note.optString("kind"))) kind.setSelection(i);

        String original = note.optString("quote");
        Button passage = new Button(this);
        passage.setAllCaps(false);
        passage.setText("Line " + note.optInt("line") + "   “" + original + "”   ▾");
        passage.setTextSize(17 * fields.scale);
        passage.setMaxLines(3);
        passage.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        fields.addView(passage);
        LinearLayout anchor = column();
        fields.addView(anchor);
        anchor.setVisibility(View.GONE);
        EditText line = field(anchor, "Line number", Integer.toString(note.optInt("line", 1)));
        line.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText quote = field(anchor, "Original wording", original);
        passage.setOnClickListener(v -> {
            boolean expand = anchor.getVisibility() == View.GONE;
            anchor.setVisibility(expand ? View.VISIBLE : View.GONE);
            passage.setText(expand ? "Original passage ▴" : "Line " + line.getText() + "   “" + quote.getText() + "”   ▾");
        });

        Spinner position = new Spinner(this);
        position.setAdapter(noteChoices(new String[]{"Insert after selection", "Insert before selection", "Write complete wording"}));
        // Legacy Insert notes already contain the original passage in the wording.
        boolean legacy = note.optString("kind").equals("Insert") && !fresh && !note.has("position");
        String placement = note.optString("position", legacy ? "full" : "after");
        position.setSelection(placement.equals("full") ? 2 : placement.equals("before") ? 1 : 0);
        fields.addView(position);
        EditText replacement = writingField(fields, "Suggested wording", note.optString("fragment", note.optString("replacement")));
        EditText comment = writingField(fields, "Comment for the author", note.optString("text"));

        line.setTextSize(19 * fields.scale);
        quote.setTextSize(19 * fields.scale);
        writingActions(fields, replacement, comment);
        Consumer<String> configure = type -> {
            boolean insert = type.equals("Insert");
            boolean write = type.equals("Replace") || insert;
            position.setVisibility(insert ? View.VISIBLE : View.GONE);
            replacement.setVisibility(write ? View.VISIBLE : View.GONE);
            replacement.setHint(insert ? "Words to insert" : "Replacement wording");
            comment.setHint(Review.changesText(type) || type.equals("Stet") ? "Optional note to the author" : "Comment for the author");
            if (write) replacement.requestFocus();
            else if (!type.equals("Delete") && !type.equals("Stet")) comment.requestFocus();
        };
        configure.accept(note.optString("kind"));
        kind.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> parent) {}
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) { configure.accept(kinds[pos]); }
        });
        boolean typing = !note.optString("kind").equals("Delete") && !note.optString("kind").equals("Stet");
        noteDialog(fields, kind, note, fresh, typing, confirm -> {
            int number;
            try { number = Integer.parseInt(line.getText().toString()); }
            catch (NumberFormatException e) { throw new Exception("Enter a source line number."); }
            int where = position.getSelectedItemPosition();
            return Review.prepareNote(note, review.getString("markdown"), number,
                    quote.getText().toString(), kind.getSelectedItem().toString(), replacement.getText().toString(),
                    where == 0 ? "after" : where == 1 ? "before" : "full", comment.getText().toString(), confirm);
        });
    }

    private void writingActions(HomePage fields, EditText replacement, EditText comment) {
        replacement.setTextSize(19 * fields.scale);
        comment.setTextSize(19 * fields.scale);
        LinearLayout actions = fields.row();
        fields.control(actions, button("New line", () -> {
            EditText input = replacement.hasFocus() ? replacement : comment;
            int a = input.getSelectionStart(), b = input.getSelectionEnd();
            if (a >= 0 && b >= 0) input.getText().replace(Math.min(a, b), Math.max(a, b), "\n");
            input.requestFocus();
        }), false, true);
        fields.control(actions, button("Join lines", () -> {
            EditText input = replacement.hasFocus() ? replacement : comment;
            input.setText(Review.oneLine(input.getText().toString()));
            input.setSelection(input.length());
            input.requestFocus();
        }), false, true);
    }

    private interface NoteInput {
        JSONObject read(boolean confirm) throws Exception;
    }

    private void noteDialog(HomePage fields, View title, JSONObject note, boolean fresh, boolean typing, NoteInput input) {
        // A second tap can reach the old view before Android switches windows.
        if (editingNote() || busy || Review.locked(review)) return;
        HomePage panel = new HomePage(this);
        panel.setPadding(fields.size(14), fields.size(10), fields.size(14), fields.size(8));
        LinearLayout header = panel.row();
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        fields.setPadding(0, 0, 0, 0);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        panel.addView(scroll);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(panel)
                .setNeutralButton("Save for later", null)
                .setNegativeButton(fresh ? "Cancel" : "Discard", null)
                .setPositiveButton("Confirm", null).create();
        if (!fresh) {
            // Keep a non-destructive exit visible even when the keyboard shrinks the scroll area.
            Button close = button("×", dialog::cancel);
            panel.plain(close, 24);
            close.setContentDescription("Close without saving");
            header.addView(close);
        }
        dialog.setCanceledOnTouchOutside(false);
        PaperView owner = paper;
        noteEditor = dialog;
        dialog.setOnDismissListener(d -> {
            if (noteEditor == dialog) {
                noteEditor = null;
                owner.clearSelection();
            }
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE |
                (typing ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE : WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN));
        dialog.show();
        dialog.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * .94f), -2);
        for (int id : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_NEGATIVE}) {
            Button b = dialog.getButton(id);
            b.setAllCaps(false);
            b.setTextSize(17 * fields.scale);
            b.setMinHeight(fields.size(52));
            b.setPadding(fields.size(10), 0, fields.size(10), 0);
        }
        if (!fresh) dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            if (dialog != noteEditor || !dialog.isShowing()) return;
            try { updateNote(note, null, false); dialog.dismiss(); }
            catch (Exception e) { error(e); }
        });
        for (int action : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEUTRAL}) {
            boolean confirm = action == AlertDialog.BUTTON_POSITIVE;
            dialog.getButton(action).setOnClickListener(v -> {
                if (dialog != noteEditor || !dialog.isShowing()) return;
                try {
                    updateNote(note, input.read(confirm), fresh);
                    dialog.dismiss();
                } catch (Exception e) { error(e); }
            });
        }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 1 && result == RESULT_OK && data != null && exportData != null) {
            try (var out = getContentResolver().openOutputStream(data.getData())) { out.write(exportData.getBytes(StandardCharsets.UTF_8)); } catch (Exception e) { error(e); }
            exportData = null;
        }
    }
    @Override public void onBackPressed() {
        if (busy) return;
        if (pairing != null) cancelPairing();
        else if (incoming != null && versionOpen) showReviews(Section.HISTORY, suggestionIndex);
        else if (incoming != null) closeSuggestions();
        else if (author != null) leaveWriting();
        else if (reviewList != null) editor();
        else if (sidebarNote != null) hideNotes();
        else if (review != null) home();
        else super.onBackPressed();
    }
    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        if (refreshOnResume) {
            refreshOnResume = false;
            refresh();
        }
        if (pendingPairingResult != null) {
            Runnable deliver = pendingPairingResult;
            pendingPairingResult = null;
            deliver.run();
        } else schedulePoll();
        queueCounts();
    }
    @Override protected void onPause() {
        foreground = false;
        timer.removeCallbacks(poll);
        timer.removeCallbacks(loadCount);
        try { checkpointWriting(); } catch (Exception e) { error(e); }
        super.onPause();
    }
    @Override protected void onDestroy() {
        if (editingNote()) noteEditor.dismiss();
        timer.removeCallbacks(poll);
        timer.removeCallbacks(loadCount);
        timer.removeCallbacks(checkpoint);
        pendingPairingResult = null;
        pairing = null;
        countGeneration++;
        countWorker.shutdownNow();
        worker.shutdown();
        super.onDestroy();
    }
}
