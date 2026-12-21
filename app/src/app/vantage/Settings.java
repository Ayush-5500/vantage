package app.vantage;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.media.MediaActionSound;
import android.os.Build;
import android.view.Gravity;
import android.widget.*;

/** The settings sheet. It lies over the camera, so opening it never restarts the camera. */
final class Settings extends ScrollView {
    static final int AUTO = 0, GLASS = 1, GRID = 2, LEVEL = 3, DATE = 4, SOUND = 5, BUZZ = 6, STEADY = 7, VOLUME = 8;
    private static final String[][] ROWS = {
            {"auto", "Auto photo after Suggest", "Tap an option and it frames and takes the photo itself. Off: you aim."},
            {"glassLevel", "Glass blur", ""}, // a slider, not a switch
            {"grid", "Grid lines", "Thirds, to help place the horizon."},
            {"level", "Level line", "Turns red when the phone is straight."},
            {"date", "Date on old-style filters", "Old Reel and Summer Print."},
            {"sound", "Shutter sound", ""},
            {"buzz", "Vibration", "A small tick on buttons and the zoom dial."},
            {"steady", "Steady video", "Smooths shaky hands. Trims the edges a little."},
            {"volume", "Volume buttons zoom", "Off: they take the photo."}};
    private static final boolean[] DEFAULTS = {false, true, false, true, true, true, true, true, false};

    private final SharedPreferences saved;

    Settings(Context c, SharedPreferences saved, Runnable changed, Runnable close) {
        super(c);
        this.saved = saved;
        setBackground(Ui.glass(dp(26), dp(1)));
        setClickable(true);
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(18), dp(10), dp(18), dp(14));

        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Settings", 20, Main.TEXT);
        title.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button done = new Button(c);
        done.setText("Done");
        done.setAllCaps(false);
        done.setTextColor(Main.TEXT);
        done.setStateListAnimator(null);
        done.setBackground(Main.round(Main.RED, dp(20)));
        done.setOnClickListener(v -> close.run());
        Ui.bouncy(done);
        head.addView(done, dp(84), dp(40));
        list.addView(head, -1, dp(48));

        for (int i = 0; i < ROWS.length; i++) {
            int index = i;
            if (i == GLASS) {
                addBlur(list, changed);
                continue;
            }
            Switch s = new Switch(c);
            s.setText(ROWS[i][1]);
            s.setTextSize(16);
            s.setTextColor(Main.TEXT);
            s.setChecked(on(i));
            s.setPadding(0, dp(12), 0, 0);
            String about = ROWS[i][2];
            // Some countries require the shutter sound; then the phone does not let us turn it off.
            if (i == SOUND && Build.VERSION.SDK_INT >= 33 && MediaActionSound.mustPlayShutterSound()) {
                s.setChecked(true);
                s.setEnabled(false);
                about = "Your phone requires it.";
            }
            s.setOnCheckedChangeListener((v, value) -> {
                saved.edit().putBoolean(ROWS[index][0], value).apply();
                changed.run();
            });
            list.addView(s, -1, -2);
            if (!about.isEmpty()) {
                TextView small = text(about, 12, 0xFFC9C2B5);
                small.setPadding(0, dp(2), dp(56), 0);
                list.addView(small, -1, -2);
            }
        }
        addView(list);
    }

    private void addBlur(LinearLayout list, Runnable changed) {
        TextView title = text(ROWS[GLASS][1], 16, Main.TEXT);
        title.setPadding(0, dp(12), 0, 0);
        list.addView(title, -1, -2);
        SeekBar bar = new SeekBar(getContext());
        bar.setContentDescription("Glass blur: low, medium or high");
        bar.setMax(2);
        bar.setProgress(blur());
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean byUser) {
                if (!byUser) return;
                saved.edit().putInt(ROWS[GLASS][0], p).apply();
                changed.run();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        list.addView(bar, -1, dp(40));
        LinearLayout names = new LinearLayout(getContext());
        String[] levels = {"Low", "Medium", "High"};
        for (int i = 0; i < 3; i++) {
            TextView t = text(levels[i], 12, 0xFFC9C2B5);
            t.setGravity(i == 0 ? Gravity.START : i == 1 ? Gravity.CENTER_HORIZONTAL : Gravity.END);
            names.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        list.addView(names, -1, -2);
    }

    /** 0 low, 1 medium, 2 high. */
    int blur() { return saved.getInt(ROWS[GLASS][0], 2); }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, float size, int color) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setShadowLayer(dp(2), 0, 0, 0xFF000000);
        return t;
    }

    boolean on(int which) { return saved.getBoolean(ROWS[which][0], DEFAULTS[which]); }
}
