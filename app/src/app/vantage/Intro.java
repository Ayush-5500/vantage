package app.vantage;

import android.content.Context;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The opening: the mark and name settle in, then fade to the camera, which is starting underneath. */
final class Intro extends FrameLayout {
    private final long born = SystemClock.uptimeMillis();
    private boolean leaving;

    Intro(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        setBackgroundColor(Main.BG);
        setClickable(true);
        setOnClickListener(v -> leave(true));
        LinearLayout middle = new LinearLayout(c);
        middle.setOrientation(LinearLayout.VERTICAL);
        middle.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView mark = new ImageView(c);
        mark.setImageResource(c.getResources().getIdentifier("icon", "drawable", c.getPackageName()));
        middle.addView(mark, Math.round(112 * d), Math.round(112 * d));
        TextView name = new TextView(c);
        name.setText("VANTAGE");
        name.setTextColor(Main.TEXT);
        name.setTextSize(30);
        name.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        name.setLetterSpacing(0.3f);
        name.setPadding(0, Math.round(18 * d), 0, Math.round(12 * d));
        middle.addView(name, -2, -2);
        View line = new View(c);
        line.setBackgroundColor(Main.RED);
        middle.addView(line, Math.round(120 * d), Math.round(3 * d));
        addView(middle, new LayoutParams(-2, -2, Gravity.CENTER));

        mark.setScaleX(0.6f);
        mark.setScaleY(0.6f);
        mark.setRotation(-60);
        mark.animate().scaleX(1).scaleY(1).rotation(0).setInterpolator(new DecelerateInterpolator(2)).setDuration(650);
        name.setAlpha(0);
        name.setTranslationY(24 * d);
        name.animate().alpha(1).translationY(0).setStartDelay(150).setDuration(450);
        line.setScaleX(0);
        line.animate().scaleX(1).setStartDelay(300).setDuration(500);
        postDelayed(() -> leave(true), 2000); // even if the camera never starts
    }

    /** Called when the first camera picture is there; waits until the opening has been seen. */
    void leave(boolean now) {
        if (leaving) return;
        long left = now ? 0 : 750 - (SystemClock.uptimeMillis() - born);
        if (left > 0) {
            postDelayed(() -> leave(true), left);
            return;
        }
        leaving = true;
        animate().alpha(0).scaleX(1.12f).scaleY(1.12f).setDuration(300).withEndAction(() -> setVisibility(GONE));
    }
}
