package app.vantage;

import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;

/** The glass look and the bounce, shared by every button. */
final class Ui {
    static int level = 2; // the glass blur setting: 0 low, 1 medium, 2 high

    /** A tint that gets more solid with the blur setting, brighter at the top, with a thin light edge. Gl draws the blur. */
    static GradientDrawable glass(float radius, float density) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{tint(0x6A6560), tint(0x2E2B28), tint(0x3A3632)});
        d.setCornerRadius(radius);
        d.setStroke(Math.max(1, Math.round(density)), 0x48FFFFFF);
        return d;
    }

    static boolean buzz = true;

    private static int tint(int rgb) { return new int[]{0x40, 0x68, 0x8C}[level] << 24 | rgb; }

    /** Shrinks under the finger and springs back. */
    static void bouncy(View v) {
        v.setOnTouchListener((view, e) -> {
            int a = e.getActionMasked();
            if (buzz && a == MotionEvent.ACTION_DOWN) view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
            if (a == MotionEvent.ACTION_DOWN) view.animate().scaleX(0.88f).scaleY(0.88f).setInterpolator(null).setDuration(90).start();
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)
                view.animate().scaleX(1).scaleY(1).setInterpolator(new OvershootInterpolator(4)).setDuration(320).start();
            return false; // the click still happens as normal
        });
    }

    /** Shows a panel by springing it up from a little below. */
    static void popIn(View v) {
        v.animate().cancel();
        v.setVisibility(View.VISIBLE);
        v.setAlpha(0);
        v.setTranslationY(v.getResources().getDisplayMetrics().density * 40);
        v.animate().alpha(1).translationY(0).setInterpolator(new OvershootInterpolator(1.4f)).setDuration(340).withEndAction(null).start();
    }

    static void popOut(View v) {
        if (v.getVisibility() != View.VISIBLE) return;
        v.animate().alpha(0).translationY(v.getResources().getDisplayMetrics().density * 30).setInterpolator(null).setDuration(160)
                .withEndAction(() -> v.setVisibility(View.GONE)).start();
    }
}
