package app.vantage;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** The round filter swatches and the strength slider. Used by the camera and the video editor. */
final class FilterBar extends LinearLayout {
    interface Listener { void changed(Looks look); }

    Looks look = new Looks(0, 1);
    private final Listener listener;
    private final HorizontalScrollView scroll;
    private final LinearLayout row;

    FilterBar(Context c, Listener listener) {
        super(c);
        this.listener = listener;
        setOrientation(VERTICAL);
        setBackground(Ui.glass(dp(24), dp(1)));
        setPadding(dp(4), dp(6), dp(4), dp(2));
        setClickable(true); // touches in the gaps must not reach the picture behind
        row = new LinearLayout(c);
        for (int i = 0; i < Looks.NAMES.length; i++) {
            int index = i;
            TextView t = new TextView(c);
            t.setText(Looks.NAMES[i]);
            t.setTextSize(11);
            t.setTextColor(Main.TEXT);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setSingleLine();
            t.setContentDescription("Filter " + Looks.NAMES[i]);
            t.setOnClickListener(v -> pick(index, look.strength));
            Ui.bouncy(t);
            t.setShadowLayer(dp(2), 0, 0, Color.BLACK);
            row.addView(t, dp(66), -2);
        }
        scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        addView(scroll, -1, -2);
        SeekBar bar = new SeekBar(c);
        bar.setContentDescription("Filter strength");
        bar.setMax(100);
        bar.setProgress(100);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean byUser) { if (byUser) pick(look.index, p / 100f); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        LayoutParams lp = new LayoutParams(dp(260), dp(28));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        addView(bar, lp);
        mark();
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** The next or previous filter, for swipes. */
    void step(int by) { pick(look.index + by, look.strength); }

    void pick(int index, float strength) {
        look = new Looks(index, strength);
        mark();
        listener.changed(look);
    }

    private void mark() {
        for (int i = 0; i < row.getChildCount(); i++) {
            TextView t = (TextView) row.getChildAt(i);
            boolean on = i == look.index;
            GradientDrawable dot = new GradientDrawable(GradientDrawable.Orientation.TL_BR, Looks.SWATCH[i]);
            dot.setShape(GradientDrawable.OVAL);
            dot.setStroke(dp(on ? 3 : 1), on ? Main.TEXT : Color.GRAY);
            int size = dp(on ? 40 : 32);
            dot.setSize(size, size);
            dot.setBounds(0, 0, size, size);
            t.setCompoundDrawables(null, dot, null, null);
            t.setPadding(0, on ? 0 : dp(4), 0, on ? 0 : dp(4));
            t.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        }
        View chosen = row.getChildAt(look.index);
        scroll.post(() -> scroll.smoothScrollTo(chosen.getLeft() + chosen.getWidth() / 2 - scroll.getWidth() / 2, 0));
    }
}
