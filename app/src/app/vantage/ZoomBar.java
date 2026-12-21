package app.vantage;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** The zoom buttons. Drag sideways across them and they turn into a dial. */
final class ZoomBar extends FrameLayout {
    interface Listener {
        /** A button was tapped. */
        void tapped(float zoom);
        /** The dial is being turned. */
        void turned(float zoom);
    }

    static final float[] STOPS = {0.6f, 1, 2, 3, 6};
    private final Listener listener;
    private final Button[] buttons = new Button[STOPS.length];
    private final LinearLayout row;
    private final Dial dial;
    private final int slop;
    private float zoom = 1, low = 0.6f, high = 20, downX, startZoom;
    private boolean dragging;
    boolean haptics = true;

    private final Runnable fold = () -> {
        dial().animate().alpha(0).setDuration(200).withEndAction(() -> {
            dial().setVisibility(GONE);
            row().setVisibility(VISIBLE);
            row().setAlpha(0);
            row().animate().alpha(1).setDuration(150);
        });
    };

    ZoomBar(Context c, Listener listener) {
        super(c);
        this.listener = listener;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setBackground(Ui.glass(dp(28), dp(1)));
        setClickable(true); // so a drag that starts between buttons is ours too
        row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER);
        for (int i = 0; i < STOPS.length; i++) {
            float z = STOPS[i];
            Button b = new Button(c);
            b.setText(Main.name(z));
            b.setTextSize(13);
            b.setAllCaps(false);
            b.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
            b.setPadding(0, 0, 0, 0);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setStateListAnimator(null);
            b.setContentDescription("Zoom " + Main.name(z));
            b.setOnClickListener(v -> listener.tapped(z));
            Ui.bouncy(b);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
            lp.setMargins(dp(3), 0, dp(3), 0);
            row.addView(buttons[i] = b, lp);
        }
        addView(row, new LayoutParams(-2, -1, Gravity.CENTER));
        dial = new Dial(c);
        dial.setVisibility(GONE);
        addView(dial, -1, -1);
        show(1);
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private View dial() { return dial; }

    private View row() { return row; }

    void range(float low, float high) {
        this.low = low;
        this.high = Math.min(high, 20);
    }

    /** Lights the button for this zoom and moves the dial. */
    void show(float zoom) {
        this.zoom = zoom;
        for (int i = 0; i < STOPS.length; i++) {
            boolean on = Math.abs(zoom - STOPS[i]) < 0.05f;
            buttons[i].setBackground(Main.round(on ? Main.RED : 0x66161412, dp(24)));
            buttons[i].setTextColor(on ? Color.WHITE : Main.TEXT);
        }
        dial.invalidate();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            startZoom = zoom;
            dragging = false;
        } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && Math.abs(e.getX() - downX) > slop) {
            begin(e.getX());
            return true;
        }
        return false;
    }

    private void begin(float x) {
        dragging = true;
        downX = x;
        startZoom = zoom;
        removeCallbacks(fold);
        dial.animate().cancel();
        row.setVisibility(INVISIBLE);
        dial.setAlpha(1);
        dial.setVisibility(VISIBLE);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                startZoom = zoom;
                dragging = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && Math.abs(e.getX() - downX) > slop) begin(e.getX());
                if (dragging) {
                    float next = Maths.snap(Maths.dial(startZoom, e.getX() - downX, dp(150), low, high), STOPS);
                    if (next != zoom) {
                        if (haptics && Maths.crossed(zoom, next, STOPS)) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        listener.turned(next);
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) postDelayed(fold, 1200);
                dragging = false;
                break;
        }
        return true;
    }

    /** A ruler that slides under a fixed red mark; equal distances are equal zoom ratios. */
    private final class Dial extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Dial(Context c) {
            super(c);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        }

        @Override protected void onDraw(Canvas c) {
            float mid = getWidth() / 2f, h = getHeight(), each = dp(150);
            paint.setShadowLayer(dp(2), 0, 0, Color.BLACK);
            paint.setTextSize(dp(11));
            // A tick every 4% of zoom, a longer one with its number at each stop.
            for (double at = Math.log(low); at <= Math.log(high) + 1e-6; at += 0.04) tick(c, mid + (float) (at - Math.log(zoom)) * each, h - dp(14), dp(7), 0x99ECE6DA);
            for (float stop : new float[]{0.6f, 1, 2, 3, 6, 10, 20}) {
                if (stop < low || stop > high) continue;
                float x = mid + (float) Math.log(stop / zoom) * each;
                tick(c, x, h - dp(14), dp(12), Main.TEXT);
                if (Math.abs(x - mid) > dp(28)) c.drawText(Main.name(stop), x, h - dp(31), paint);
            }
            tick(c, mid, h - dp(10), dp(22), Main.RED);
            paint.setColor(Color.WHITE);
            paint.setTextSize(dp(17));
            c.drawText(Main.name(zoom), mid, dp(20), paint);
        }

        private void tick(Canvas c, float x, float bottom, float tall, int color) {
            float edge = dp(22);
            if (x < edge || x > getWidth() - edge) return;
            paint.setColor(color);
            paint.setStrokeWidth(dp(color == Main.RED ? 3 : 1.5f));
            c.drawLine(x, bottom - tall, x, bottom, paint);
        }
    }
}
