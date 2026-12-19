package dev.btcpp.insideredits;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.FrameLayout;
import org.json.JSONObject;
import java.util.List;

import static dev.btcpp.insideredits.ProofMark.CELL;

final class PaperView extends FrameLayout {
    interface Listener {
        void marker(JSONObject note);
        void edit(JSONObject note);
        void annotate(ProofMark mark);
        void hint(String message);
    }
    final Reading reading;
    final JSONObject review;
    final List<Manuscript.Row> rows;
    final Listener listener;
    int page;
    final NoteMarkers markers;
    private final GestureDetector fingerTaps;
    private final int slop;
    private float downX, downY;
    private JSONObject pressedMarker;
    private Button addText;
    private Manuscript.Passage selection;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ProofMark.Stroke stroke = new ProofMark.Stroke();
    private final View ink;
    private int pointer = -1;
    private float scale = 1, left;
    PaperView(Context context, JSONObject review, Reading reading, Listener listener) {
        super(context); this.review = review; this.listener = listener;
        this.reading = reading;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.rows = reading.rows;
        markers = new NoteMarkers(reading, Review.notes(review));
        // Give the live stroke its own display list so moving the pen doesn't
        // require laying down every glyph and margin marker again.
        ink = new View(context) {
            private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                if (stroke.length() == 0) return;
                canvas.save();
                canvas.translate(left, 0);
                canvas.scale(scale, scale);
                canvas.clipRect(0, 0, 1000, 1400);
                pen.setStrokeCap(Paint.Cap.ROUND);
                for (int i = 0; i < stroke.length(); i++) {
                    pen.setStrokeWidth(1.5f + 3f * stroke.pressure(i));
                    if (i == 0) canvas.drawCircle(stroke.x(i), stroke.y(i), pen.getStrokeWidth() / 2, pen);
                    else canvas.drawLine(stroke.x(i-1), stroke.y(i-1), stroke.x(i), stroke.y(i), pen);
                }
                canvas.restore();
            }
        };
        ink.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(ink, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        fingerTaps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            private JSONObject first;
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                first = hit(e);
                return true;
            }
            @Override public boolean onDoubleTapEvent(MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_UP && Review.sameNote(first, hit(e)))
                    listener.edit(first);
                return true;
            }
            private JSONObject hit(MotionEvent e) {
                return reading.editAt(page, (e.getX() - left) / scale, e.getY() / scale);
            }
        });
        fingerTaps.setIsLongpressEnabled(false);
        setWillNotDraw(false);
        setBackgroundColor(Color.WHITE);
        setContentDescription("Draft. Tap a margin number to show notes.");
    }
    int pages() { return Manuscript.pages(rows); }

    void setAddText(Button button) {
        addText = button;
        addView(button, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    void showPage(int index) {
        int previous = page;
        page = Math.max(0, Math.min(index, pages() - 1));
        if (addText != null) addText.setVisibility(page == pages() - 1 ? VISIBLE : GONE);
        clearSelection();
        if (previous != page) invalidate();
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        scale = Math.min(getWidth() / 1000f, getHeight() / 1200f);
        boolean last = addText != null && addText.getVisibility() == VISIBLE;
        int afterText = Manuscript.TOP + (rows.size() - 1) % Manuscript.ROWS * Manuscript.LINE_HEIGHT + 22;
        // Keep a full touch target even when the last line fills the page.
        if (last) scale = Math.min(scale, Math.max(0, getHeight() - addText.getMeasuredHeight()) / (float) afterText);
        left = (getWidth() - 1000 * scale) / 2;
        if (last) {
            int x = Math.round(left + Manuscript.LEFT * scale) - addText.getPaddingLeft();
            int y = Math.round(afterText * scale);
            addText.layout(x, y, x + addText.getMeasuredWidth(), y + addText.getMeasuredHeight());
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.save(); canvas.translate(left, 0); canvas.scale(scale, scale);
        canvas.clipRect(0, 0, 1000, 1400);
        paint.setStyle(Paint.Style.FILL); paint.setColor(Color.BLACK); paint.setTypeface(Typeface.MONOSPACE);
        int previousStyle = -1;
        boolean edited = !reading.revision.edits.isEmpty();
        for (int i = 0; i < Manuscript.ROWS; i++) {
            int index = page * Manuscript.ROWS + i;
            if (index >= rows.size()) break;
            Manuscript.Row row = rows.get(index);
            int baseline = Manuscript.TOP + i * Manuscript.LINE_HEIGHT;
            float x = Manuscript.LEFT;
            int cell = 0;
            for (int at = 0; at < row.text.length(); cell++) {
                int end = row.text.offsetByCodePoints(at, 1);
                int pos = row.at(cell);
                int style = reading.style(pos);
                if (style != previousStyle) {
                    boolean heading = (style & Reading.HEADING) != 0;
                    paint.setTextSize(heading ? 41 : 36);
                    paint.setTextScaleX(heading ? .88f : 1);
                    paint.setFakeBoldText((style & Reading.BOLD) != 0);
                    paint.setTextSkewX((style & Reading.ITALIC) != 0 ? -.2f : 0);
                    paint.setStrikeThruText((style & Reading.STRIKE) != 0);
                    paint.setUnderlineText((style & Reading.LINK) != 0);
                    previousStyle = style;
                }
                if ((style & Reading.CODE) != 0 || (edited && reading.editAt(pos) != null)) {
                    paint.setColor(0xffdedede);
                    canvas.drawRect(x, baseline - 34, x + CELL + 1, baseline + 9, paint);
                    paint.setColor(Color.BLACK);
                }
                boolean selected = selection != null && pos >= selection.start && pos < selection.end;
                if (selected) {
                    canvas.drawRect(x, baseline - 34, x + CELL + 1, baseline + 9, paint);
                    paint.setColor(Color.WHITE);
                }
                canvas.drawText(row.text, at, end, x, baseline, paint);
                if (selected) paint.setColor(Color.BLACK);
                x += CELL; at = end;
            }
        }
        paint.setTextSkewX(0);
        paint.setStrikeThruText(false);
        paint.setUnderlineText(false);
        paint.setFakeBoldText(true);
        paint.setTextScaleX(1);
        paint.setTextAlign(Paint.Align.CENTER);
        for (int row = 0; row < Manuscript.ROWS; row++) {
            int index = page * Manuscript.ROWS + row;
            if (index >= rows.size()) break;
            String label = markers.label(index);
            if (label == null) continue;
            paint.setTextSize(Math.min(28f, 80f / label.length()));
            canvas.drawText(label, Manuscript.LEFT / 2f, Manuscript.TOP + row * Manuscript.LINE_HEIGHT - 3, paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.restore();
    }
    void clearSelection() {
        pointer = -1;
        pressedMarker = null;
        if (stroke.length() > 0) {
            stroke.clear();
            ink.invalidate();
        }
        if (selection != null) {
            selection = null;
            invalidate();
        }
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return true;
        boolean editable = !Review.locked(review);
        if (editable && scale > 0 && event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER)
            fingerTaps.onTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) { clearSelection(); return true; }
        int at = event.getActionIndex();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            boolean pen = event.getToolType(at) == MotionEvent.TOOL_TYPE_STYLUS;
            if (pointer != -1 || scale <= 0 || event.getToolType(at) == MotionEvent.TOOL_TYPE_ERASER) return true;
            downX = event.getX(at);
            downY = event.getY(at);
            pressedMarker = markers.at(page, (downX - left) / scale, downY / scale);
            // Finger taps can read notes. A pen circle may start on a number in the margin.
            boolean draw = pen && editable
                    && downX >= left && downX <= left + Manuscript.WIDTH * scale
                    && downY >= 0 && downY <= Manuscript.HEIGHT * scale;
            if (!draw && pressedMarker == null) return true;
            pointer = event.getPointerId(at);
            if (draw) {
                record(downX, downY, event.getPressure(at));
                ink.invalidate();
            }
            return true;
        }
        int index = event.findPointerIndex(pointer);
        if (index < 0) return true;
        boolean up = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) && index == at;
        if (action != MotionEvent.ACTION_MOVE && !up) return true;
        int before = stroke.length();
        for (int h = 0; h < event.getHistorySize(); h++)
            addPoint(event.getHistoricalX(index, h), event.getHistoricalY(index, h), event.getHistoricalPressure(index, h));
        addPoint(event.getX(index), event.getY(index), event.getPressure(index));
        if (!up && stroke.length() != before) ink.invalidate();
        if (up) {
            JSONObject marker = pressedMarker;
            boolean drawn = stroke.length() != 0;
            ProofMark mark = drawn && marker == null ? ProofMark.read(reading, page, stroke) : null;
            clearSelection();
            if (marker != null) {
                listener.marker(marker);
            } else if (drawn) {
                if (mark == null) listener.hint("Mark not recognized");
                else {
                    if (!mark.circled && mark.kind.equals("Comment")) {
                        JSONObject edit = reading.editAt(page, (downX - left) / scale, downY / scale);
                        if (edit != null) { listener.edit(edit); return true; }
                    }
                    selection = mark.selection;
                    invalidate();
                    listener.annotate(mark);
                }
            }
        }
        return true;
    }

    private void addPoint(float x, float y, float pressure) {
        if (pressedMarker != null && Math.hypot(x - downX, y - downY) > Math.max(slop, 12 * scale))
            pressedMarker = null;
        if (stroke.length() > 0) record(x, y, pressure);
    }

    private void record(float x, float y, float pressure) {
        stroke.add(Math.max(0, Math.min(Manuscript.WIDTH, (x - left) / scale)),
                Math.max(0, Math.min(Manuscript.HEIGHT, y / scale)), Math.max(0, Math.min(1, pressure)));
    }
}
