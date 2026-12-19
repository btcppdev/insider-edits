package dev.btcpp.insideredits;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Large, high-contrast controls for the portrait e-ink display. */
class HomePage extends LinearLayout {
    private static final int[][] STATES = {{android.R.attr.state_pressed}, {}};
    final float scale;

    HomePage(Context context) {
        super(context);
        // A high-resolution tablet can report a low Android density. Use the
        // page width as a floor, and still honor the user's font size in sp.
        scale = Math.max(1f, getResources().getConfiguration().screenWidthDp / 640f);
        setOrientation(VERTICAL);
        setPadding(size(24), size(22), size(24), size(28));
    }

    int size(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density * scale);
    }

    ImageView insiderLogo() {
        ImageView logo = new ImageView(getContext());
        logo.setImageResource(R.drawable.insider_edition);
        logo.setColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN);
        // The square artwork has transparent margins above and below the wordmark.
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        logo.setContentDescription("bitcoin++ Insider Edition");
        return logo;
    }

    TextView label(String value, int sp, boolean bold) {
        TextView label = type(value, sp, bold);
        label.setPadding(0, size(6), 0, size(4));
        addView(label);
        return label;
    }

    TextView type(String value, int sp, boolean bold) {
        TextView label = new TextView(getContext());
        label.setText(value);
        label.setTextColor(Color.BLACK);
        label.setTextSize(sp * scale);
        if (bold) label.setTypeface(Typeface.DEFAULT_BOLD);
        return label;
    }

    // Keep the full touch target without putting a box around every action.
    private void borderless(View action) {
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0xffdedede));
        background.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(0xffeeeeee));
        background.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        action.setStateListAnimator(null);
        action.setBackgroundTintList(null);
        action.setBackground(background);
    }

    void plain(Button action, int sp) {
        borderless(action);
        action.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{0xffb5b5b5, Color.BLACK}));
        action.setTextSize(sp * scale);
        action.setTypeface(Typeface.DEFAULT);
        action.setGravity(Gravity.CENTER);
        action.setMinWidth(size(46));
        action.setMinimumWidth(0);
        action.setMinHeight(size(48));
        action.setPadding(size(6), 0, size(6), 0);
    }

    void tab(LinearLayout bar, Button button, boolean selected) {
        plain(button, 17);
        button.setSelected(selected);
        if (selected) {
            button.setTypeface(Typeface.DEFAULT_BOLD);
            button.setPaintFlags(button.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        }
        bar.addView(button);
    }

    void icon(LinearLayout bar, int drawable, String label, OnClickListener listener) {
        ImageButton icon = new ImageButton(getContext());
        borderless(icon);
        icon.setContentDescription(label);
        icon.setTooltipText(label);
        icon.setImageResource(drawable);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int inset = size(12);
        icon.setPadding(inset, inset, inset, inset);
        icon.setOnClickListener(listener);
        bar.addView(icon, new LayoutParams(size(48), size(48)));
    }

    void rule(LinearLayout container) {
        View line = new View(getContext());
        line.setBackgroundColor(0xff888888);
        container.addView(line, new LayoutParams(-1, size(1)));
    }

    private GradientDrawable surface(int fill) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setStroke(size(2), Color.BLACK);
        shape.setCornerRadius(size(6));
        return shape;
    }

    private void style(Button button, boolean primary) {
        int ink = primary ? Color.WHITE : Color.BLACK;
        int paper = primary ? Color.BLACK : Color.WHITE;
        StateListDrawable background = new StateListDrawable();
        background.addState(STATES[0], surface(ink));
        background.addState(STATES[1], surface(paper));
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        button.setBackground(background);
        button.setTextColor(new ColorStateList(STATES, new int[]{paper, ink}));
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setSingleLine(false);
        button.setEllipsize(null);
        button.setGravity(Gravity.CENTER);
    }

    void addButton(Button button, boolean primary) {
        style(button, primary);
        button.setTextSize(24 * scale);
        button.setMinHeight(size(76));
        button.setPadding(size(16), size(14), size(16), size(14));
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        params.topMargin = size(14);
        addView(button, params);
    }

    LinearLayout row() {
        LinearLayout bar = new LinearLayout(getContext());
        bar.setGravity(Gravity.CENTER_VERTICAL);
        addView(bar);
        return bar;
    }

    void control(LinearLayout row, Button button, boolean selected, boolean expand) {
        style(button, selected);
        button.setSelected(selected);
        button.setTextSize(19 * scale);
        button.setMinHeight(size(52));
        button.setMinWidth(0);
        int side = size(expand ? 4 : 14);
        button.setPadding(side, size(6), side, size(6));
        LayoutParams params = expand ? new LayoutParams(0, LayoutParams.MATCH_PARENT, 1)
                : new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        if (row.getChildCount() > 0) params.setMarginStart(size(8));
        row.addView(button, params);
    }
}
