package dev.btcpp.insideredits;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.AbsListView;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/** Only visible cards are inflated, even with several pages of downloaded articles. */
final class DraftGrid extends GridView {
    private boolean scrolling;

    DraftGrid(HomePage page, DraftList drafts, Map<String, Integer> counts) {
        super(page.getContext());
        int gap = page.size(12);
        setHorizontalSpacing(gap);
        setVerticalSpacing(gap);
        setPadding(0, gap, 0, 0);
        setStretchMode(STRETCH_COLUMN_WIDTH);
        setNumColumns(getResources().getConfiguration().screenWidthDp < 520
                || getResources().getConfiguration().fontScale > 1.3f ? 1 : 2);
        DateTimeFormatter format = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
                .withZone(ZoneId.systemDefault());
        setAdapter(new BaseAdapter() {
            @Override public int getCount() { return drafts.items.size(); }
            @Override public DraftList.Item getItem(int position) { return drafts.items.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View reused, ViewGroup parent) {
                Card card = reused == null ? new Card(page) : (Card) reused;
                DraftList.Item item = getItem(position);
                boolean created = drafts.sort == DraftList.Sort.CREATED;
                Instant time = created ? item.created : item.modified;
                String date = time == null ? (created ? "Creation date unknown" : "Edit date unknown")
                        : (created ? "Created " : "Edited ") + format.format(time);
                int count = Suggestions.available(item.draft) ? counts.getOrDefault(item.draft.optString("id"), 0) : 0;
                card.bind(item, date, count);
                return card;
            }
        });
    }

    void whenSettled(Runnable ready) {
        // The first scroll callback can precede creation of the grid's children.
        addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (!scrolling && getChildCount() > 0) ready.run();
        });
        setOnScrollListener(new OnScrollListener() {
            public void onScrollStateChanged(AbsListView view, int state) {
                scrolling = state != SCROLL_STATE_IDLE;
                if (!scrolling) ready.run();
            }
            public void onScroll(AbsListView view, int first, int visible, int total) {
                if (!scrolling && visible > 0) ready.run();
            }
        });
    }

    // A badge requires a complete review history. Only ask for attached cards
    // and check again after each request in case the reader moved on.
    String nextCount(Map<String, Integer> counts) {
        if (scrolling) return null;
        for (int i = 0; i < getChildCount(); i++) {
            Card card = (Card) getChildAt(i);
            if (card.countId != null && !counts.containsKey(card.countId)) return card.countId;
        }
        return null;
    }

    void showCount(String id, int count) {
        for (int i = 0; i < getChildCount(); i++) {
            Card card = (Card) getChildAt(i);
            if (id.equals(card.countId)) card.badge(count);
        }
    }

    private static final class Card extends LinearLayout {
        final TextView status, pending, title, authors, date;
        String countId;

        Card(HomePage page) {
            super(page.getContext());
            setOrientation(VERTICAL);
            int pad = page.size(16);
            setPadding(pad, pad, pad, pad);
            GradientDrawable outline = new GradientDrawable();
            outline.setColor(new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {}},
                    new int[]{Color.LTGRAY, Color.WHITE}));
            outline.setStroke(page.size(1), 0xff888888);
            setBackground(outline);

            LinearLayout top = new LinearLayout(getContext());
            top.setGravity(android.view.Gravity.CENTER_VERTICAL);
            addView(top, new LayoutParams(-1, -2));
            status = page.type("", 14, true);
            status.setLetterSpacing(.08f);
            top.addView(status, new LayoutParams(0, -2, 1));
            pending = page.type("", 15, true);
            pending.setBackgroundColor(Color.BLACK);
            pending.setTextColor(Color.WHITE);
            pending.setPadding(page.size(7), page.size(3), page.size(7), page.size(3));
            top.addView(pending);

            title = page.type("", 22, true);
            title.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(0, page.size(10), 0, page.size(8));
            addView(title, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

            page.rule(this);
            authors = page.type("", 18, true);
            authors.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
            authors.setPadding(0, page.size(8), 0, 0);
            authors.setMaxLines(2);
            authors.setEllipsize(TextUtils.TruncateAt.END);
            addView(authors);
            date = page.type("", 17, false);
            addView(date);
        }

        void bind(DraftList.Item item, String timestamp, int count) {
            boolean inReview = "in_review".equals(item.draft.optString("status"));
            boolean local = item.draft.has("local_modified");
            String label = inReview ? "●  IN REVIEW" : "DRAFT";
            if (item.draft.optBoolean("mine")) label = inReview ? "●  IN REVIEW  ·  MINE" : "MY DRAFT";
            countId = Suggestions.available(item.draft) ? item.draft.optString("id") : null;
            status.setText(local ? "●  UNSAVED" : label);
            status.setTextColor(inReview || local ? Color.BLACK : 0xff555555);
            title.setText(item.title.isEmpty() ? "Untitled" : item.title);
            authors.setText(item.authors.isEmpty() ? "No author" : item.authors);
            date.setText(timestamp);
            badge(count);
        }

        void badge(int count) {
            pending.setVisibility(count == 0 ? GONE : VISIBLE);
            pending.setText(count == 0 ? "" : count + (count == 1 ? " suggestion" : " suggestions"));
            setContentDescription(title.getText() + ". " + authors.getText() + ". " + status.getText() + ". "
                    + (count > 0 ? pending.getText() + ". " : "") + date.getText());
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int side = MeasureSpec.getSize(widthSpec);
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY));
            int space = title.getMeasuredHeight() - title.getPaddingTop() - title.getPaddingBottom();
            int lines = Math.max(1, (space - title.getPaint().getFontMetricsInt().bottom) / title.getLineHeight());
            if (title.getMaxLines() != lines) {
                title.setMaxLines(lines);
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY));
            }
        }
    }
}
