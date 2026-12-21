package app.vantage;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaActionSound;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Range;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.text.SimpleDateFormat;
import java.util.*;

/** The camera screen. All camera calls and callbacks stay on the main thread; only saving runs elsewhere. */
public class Main extends Activity implements TextureView.SurfaceTextureListener, SensorEventListener {
    static final int BG = 0xFF161412, TEXT = 0xFFECE6DA, BUTTON = 0xFF2A2623, RED = 0xFFB8322A, RING = 0xFF5A534C;
    private static final String CAMERA = "0"; // the combined back camera: it changes lens by itself as the zoom changes

    final Handler main = new Handler(Looper.getMainLooper());
    private static final float[] WHOLE = {0.5f, 0.5f, 1};
    private ZoomBar zoomBar;
    private Settings settings;
    private Intro intro;
    private Button gear, filterButton;
    private boolean aiming, held;         // auto photo: waiting for focus; focus locked for it
    private ValueAnimator easing;         // a framed view opening back out
    private long recoveredAt;
    private int recoveries;
    private final float[] panes = new float[16];
    private float[] crop = WHOLE.clone(); // the piece of the picture shown, recorded and photographed
    private ValueAnimator gliding;
    private float autoFrom;               // zoom to go back to after an automatic photo; 0 = none
    private float[] shotCrop = WHOLE;     // framing and phone position of the photo now being taken
    private int shotTurn;
    private final MediaActionSound sound = new MediaActionSound();
    private TextureView preview;
    Marks marks;
    TextView hint;
    private TextView error;
    private Suggest suggest;
    private Gl gl;
    private FilterBar filters;
    private TextView lookName;
    private boolean videoMode;
    private Recorder recorder;
    private long recordingSince;
    private Button ask, photoMode, filmMode;
    private TextView clock;
    private final ExecutorService saver = Executors.newSingleThreadExecutor(); // one photo at a time: each needs a lot of memory
    private float focal = 0, sensorLong, sensorShort;
    private View shutter;
    private OrientationEventListener tilt;
    private SensorManager sensors;
    private float[] level;    // see Maths.level; null = no line
    private Button timer;
    private TextView count;
    private int wait, left;   // self-timer: chosen seconds, and seconds still to go

    private CameraManager manager;
    private CameraDevice device;
    private CameraCaptureSession session;
    private CaptureRequest.Builder live;
    private ImageReader reader;
    private Surface surface;
    private int generation; // bumped on close, so a late camera callback knows it is stale
    private boolean opening, resumed, busy;

    private int sensorOrientation = 90, phoneDegrees;
    private Rect sensor;
    private Range<Float> zoomRange = new Range<>(1f, 1f);
    private Range<Integer> evRange = new Range<>(0, 0);
    private float evStep = 0;
    float zoom = 1;
    private int ev;
    private MeteringRectangle[] spot; // where they tapped; null = whole picture
    private boolean locked;           // focus held on the tap

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        keepCrashes();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        manager = (CameraManager) getSystemService(CAMERA_SERVICE);
        suggest = new Suggest(this);
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        wait = getPreferences(MODE_PRIVATE).getInt("timer", 0);
        build();
        sound.load(MediaActionSound.SHUTTER_CLICK);
        tilt = new OrientationEventListener(this) {
            @Override public void onOrientationChanged(int d) { if (d != ORIENTATION_UNKNOWN) phoneDegrees = d; }
        };
        SharedPreferences p = getPreferences(MODE_PRIVATE);
        String crash = p.getString("crash", null);
        if (crash != null) {
            fail("The app closed last time:\n" + crash);
            p.edit().remove("crash").apply();
        }
        startDrawing();
        if (!allowed()) requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
    }

    private void startDrawing() {
        try {
            gl = new Gl(why -> runOnUiThread(() -> recover(why)));
        } catch (Throwable e) {
            gl = null;
            fail("The filter drawing could not start, so the camera is off:\n" + e);
        }
    }

    /** The picture stopped drawing: start the drawing and the camera again. A recording in progress is saved first. */
    private void recover(String why) {
        fail(why);
        long now = SystemClock.elapsedRealtime();
        if (now - recoveredAt > 60000) recoveries = 0;
        if (gl == null || recoveries >= 2) return; // it keeps failing: leave the message up instead of looping
        recoveries++;
        recoveredAt = now;
        close();
        Gl old = gl;
        try {
            old.stopOutput(); // frees the screen for the new one
        } catch (RuntimeException ignored) { }
        saver.execute(() -> { // after any photo still being saved
            try {
                old.release();
            } catch (RuntimeException ignored) { }
        });
        startDrawing();
        if (gl == null) return;
        gl.look(filters.look);
        Arrays.fill(panes, -1); // so the panels are sent to the new one
        open();
    }

    /** Some phones drop log lines, so a crash is kept and shown on the next start. */
    private void keepCrashes() {
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        SharedPreferences p = getPreferences(MODE_PRIVATE);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            String s = android.util.Log.getStackTraceString(e);
            p.edit().putString("crash", s.substring(0, Math.min(s.length(), 900))).commit();
            if (before != null) before.uncaughtException(t, e);
        });
    }

    // ---------------------------------------------------------------- screen

    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    static GradientDrawable round(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private TextView label(String s, float size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(TEXT);
        t.setTypeface(Typeface.create("sans-serif-condensed", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    Button button(String s, float size) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(size);
        b.setTextColor(TEXT);
        b.setAllCaps(false);
        b.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        return b;
    }

    private void build() {
        settings = new Settings(this, getPreferences(MODE_PRIVATE), this::applySettings, () -> Ui.popOut(settings));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BG);

        TextView title = label("VANTAGE", 17, true);
        title.setLetterSpacing(0.24f);
        title.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(18), 0, dp(12), 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        lookName = label("", 14, true);
        lookName.setPadding(0, 0, dp(12), 0);
        bar.addView(lookName);
        timer = button("", 14);
        timer.setOnClickListener(v -> {
            stopCount();
            wait = wait == 0 ? 3 : wait == 3 ? 5 : 0;
            getPreferences(MODE_PRIVATE).edit().putInt("timer", wait).apply();
            showTimer();
        });
        showTimer();
        bar.addView(timer, dp(88), dp(40));
        gear = button("⚙", 22);
        gear.setContentDescription("Settings");
        gear.setBackground(Ui.glass(dp(20), dp(1)));
        gear.setOnClickListener(v -> openSettings());
        LinearLayout.LayoutParams corner = new LinearLayout.LayoutParams(dp(40), dp(40));
        corner.leftMargin = dp(8);
        bar.addView(gear, corner);
        Ui.bouncy(timer);
        Ui.bouncy(gear);
        page.addView(bar, -1, dp(56));

        // The picture box is always 3:4, the same shape as the photo.
        FrameLayout picture = new FrameLayout(this) {
            @Override protected void onMeasure(int w, int h) {
                int width = MeasureSpec.getSize(w), height = width * 4 / 3;
                if (height > MeasureSpec.getSize(h)) { height = MeasureSpec.getSize(h); width = height * 3 / 4; }
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            }
        };
        preview = new TextureView(this);
        preview.setSurfaceTextureListener(this);
        picture.addView(preview, -1, -1);
        marks = new Marks();
        picture.addView(marks, -1, -1);
        hint = label("", 16, true);
        hint.setShadowLayer(dp(2), 0, 0, Color.BLACK);
        hint.setPadding(dp(16), dp(10), dp(16), dp(10));
        hint.setVisibility(View.GONE);
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        top.topMargin = dp(14);
        picture.addView(hint, top);
        error = label("", 14, false);
        GradientDrawable box = round(BG, dp(12));
        box.setStroke(dp(2), RED);
        error.setBackground(box);
        error.setPadding(dp(14), dp(12), dp(14), dp(12));
        error.setVisibility(View.GONE);
        error.setOnClickListener(v -> {
            error.setVisibility(View.GONE);
            if (device == null) open();
        });
        FrameLayout.LayoutParams low = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        low.setMargins(dp(12), 0, dp(12), dp(12));
        picture.addView(error, low);
        zoomBar = new ZoomBar(this, new ZoomBar.Listener() {
            @Override public void tapped(float z) { glide(z); }
            @Override public void turned(float z) { setZoom(z); }
        });
        FrameLayout.LayoutParams along = new FrameLayout.LayoutParams(dp(286), dp(60), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        along.bottomMargin = dp(10);
        picture.addView(zoomBar, along);
        FrameLayout.LayoutParams choices = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        choices.bottomMargin = dp(80);
        picture.addView(suggest.chips, choices);
        filters = new FilterBar(this, look -> {
            if (gl != null) gl.look(look);
            lookName.setText(look.plain() ? "" : look.name());
        });
        filters.setVisibility(View.GONE);
        FrameLayout.LayoutParams sheet = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        sheet.setMargins(dp(8), 0, dp(8), dp(8));
        picture.addView(filters, sheet);
        count = label("", 96, true);
        count.setShadowLayer(dp(6), 0, 0, Color.BLACK);
        picture.addView(count, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        clock = label("", 18, true);
        clock.setBackground(round(RED, dp(16)));
        clock.setPadding(dp(14), dp(6), dp(14), dp(6));
        clock.setVisibility(View.GONE);
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        under.topMargin = dp(62);
        picture.addView(clock, under);
        settings.setVisibility(View.GONE);
        FrameLayout.LayoutParams over = new FrameLayout.LayoutParams(-1, -1);
        over.setMargins(dp(10), dp(10), dp(10), dp(10));
        picture.addView(settings, over);
        picture.getViewTreeObserver().addOnPreDrawListener(() -> {
            placeGlass();
            return true;
        });
        FrameLayout room = new FrameLayout(this);
        room.addView(picture, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        page.addView(room, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout modes = new LinearLayout(this);
        modes.setGravity(Gravity.CENTER);
        photoMode = button("PHOTO", 14);
        photoMode.setOnClickListener(v -> mode(false));
        filmMode = button("VIDEO", 14);
        filmMode.setOnClickListener(v -> mode(true));
        modes.addView(photoMode, dp(96), dp(40));
        modes.addView(filmMode, dp(96), dp(40));
        Ui.bouncy(photoMode);
        Ui.bouncy(filmMode);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, dp(40));
        row.topMargin = dp(10);
        page.addView(modes, row);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER);
        ask = button("Suggest", 15);
        ask.setOnClickListener(v -> suggest());
        Ui.bouncy(ask);
        bottom.addView(ask, dp(104), dp(52));
        shutter = new View(this);
        GradientDrawable ring = round(TEXT, dp(40));
        ring.setStroke(dp(6), RING);
        shutter.setBackground(ring);
        shutter.setContentDescription("Take photo");
        shutter.setClickable(true);
        shutter.setOnClickListener(v -> press());
        LinearLayout.LayoutParams mid = new LinearLayout.LayoutParams(dp(80), dp(80));
        mid.setMargins(dp(22), 0, dp(22), 0);
        bottom.addView(shutter, mid);
        Ui.bouncy(shutter);
        Button show = filterButton = button("Filters", 15);
        show.setOnClickListener(v -> {
            suggest.cancel();
            Ui.popOut(settings);
            if (filters.getVisibility() == View.VISIBLE) Ui.popOut(filters);
            else Ui.popIn(filters);
        });
        Ui.bouncy(show);
        bottom.addView(show, dp(104), dp(52));
        page.addView(bottom, -1, dp(104));
        FrameLayout root = new FrameLayout(this);
        root.addView(page, -1, -1);
        intro = new Intro(this);
        root.addView(intro, -1, -1);
        setContentView(root);
        showMode();
        applySettings();
    }

    private void openSettings() {
        if (settings.getVisibility() == View.VISIBLE) {
            Ui.popOut(settings);
            return;
        }
        stopCount();
        suggest.cancel();
        stopAuto(true);
        filters.setVisibility(View.GONE);
        hint.setVisibility(View.GONE);
        Ui.popIn(settings);
    }

    private void applySettings() {
        Looks.dates = settings.on(Settings.DATE);
        Ui.buzz = zoomBar.haptics = settings.on(Settings.BUZZ);
        Ui.level = settings.blur();
        for (View v : new View[]{zoomBar, filters, hint, suggest.chips, gear, ask, filterButton})
            v.setBackground(Ui.glass(dp(v == hint || v == gear ? 20 : 26), dp(1)));
        // Settings is all small text, so it gets a dark sheet whatever the blur.
        GradientDrawable sheet = round(0xCC161412, dp(26));
        sheet.setStroke(dp(1), 0x48FFFFFF);
        settings.setBackground(sheet);
        Arrays.fill(panes, -1); // send the panels again, with the new blur
        hint.setPadding(dp(16), dp(10), dp(16), dp(10));
        if (gl != null) gl.look(filters.look);
        marks.invalidate();
        update();
    }

    /** Tells the renderer where the panels are, so it can blur the camera picture behind them. */
    private void placeGlass() {
        float[] next = new float[16];
        int n = 0;
            for (View v : new View[]{settings, filters, zoomBar, hint, suggest.chips}) {
                if (n > 12 || v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.5f || v.getWidth() == 0) continue;
                next[n++] = v.getX();
                next[n++] = v.getY();
                next[n++] = v.getWidth();
                next[n++] = v.getHeight();
            }
        // The zoom row steps aside while a sheet is up.
        int bar = settings.getVisibility() == View.VISIBLE || filters.getVisibility() == View.VISIBLE ? View.INVISIBLE : View.VISIBLE;
        if (zoomBar.getVisibility() != bar) zoomBar.setVisibility(bar);
        // Lines and boxes would show through the settings sheet.
        int lines = settings.getVisibility() == View.VISIBLE ? View.INVISIBLE : View.VISIBLE;
        if (marks.getVisibility() != lines) marks.setVisibility(lines);
        if (gl != null && !Arrays.equals(next, panes)) {
            System.arraycopy(next, 0, panes, 0, 16);
            gl.glass(panes, dp(26), settings.blur());
        }
    }

    /** Back closes what is on the screen, one thing at a time; with nothing open it leaves the app. */
    @Override public void onBackPressed() {
        if (settings.getVisibility() == View.VISIBLE) Ui.popOut(settings);
        else if (filters.getVisibility() == View.VISIBLE) Ui.popOut(filters);
        else if (suggest.active()) suggest.cancel();
        else if (autoFrom > 0 || crop[2] < 1) {
            if (recorder != null) glide(autoFrom > 0 ? autoFrom : zoom); // no jump in the video
            else stopAuto(true);
        }
        else if (left > 0) stopCount();
        else if (recorder != null) stopVideo();
        else if (error.getVisibility() == View.VISIBLE) error.performClick();
        else super.onBackPressed();
    }

    private void suggest() {
        if (session == null || focal <= 0) return;
        filters.setVisibility(View.GONE);
        Ui.popOut(settings);
        stopAuto(true);
        // Half the view as tangents. The screen is upright, so its width is the short side of the sensor.
        suggest.press(gl.snapshot(480, 640), zoom, phoneDegrees, sensorShort / 2 / focal / zoom, sensorLong / 2 / focal / zoom);
    }

    private void mode(boolean video) {
        if (video == videoMode || recorder != null) return;
        stopCount();
        suggest.cancel();
        stopAuto(true);
        videoMode = video;
        showMode();
        update();
        if (video && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2);
    }

    private void showMode() {
        photoMode.setBackground(round(videoMode ? BG : BUTTON, dp(20)));
        filmMode.setBackground(round(videoMode ? BUTTON : BG, dp(20)));
        ask.setText("Suggest");
        showShutter();
    }

    private void showShutter() {
        boolean on = recorder != null;
        GradientDrawable ring = round(videoMode ? RED : TEXT, dp(on ? 16 : 40));
        ring.setStroke(dp(on ? 14 : 6), RING);
        shutter.setBackground(ring);
        shutter.setContentDescription(on ? "Stop recording" : videoMode ? "Start recording" : "Take photo");
        for (Button b : new Button[]{ask, photoMode, filmMode, timer, gear}) {
            b.setEnabled(!on);
            b.setAlpha(on ? 0.4f : 1);
        }
    }

    private void startVideo() {
        if (session == null || recorder != null) return;
        try {
            boolean heard = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            recorder = new Recorder(this, gl, Maths.quarter(phoneDegrees), heard,
                    (r, what, extra) -> { stopVideo(); fail("Recording stopped by a problem (" + what + ", " + extra + ")."); });
            recordingSince = SystemClock.elapsedRealtime();
            clock.setVisibility(View.VISIBLE);
            second.run();
            showShutter();
            Ui.popOut(settings);
        } catch (Exception e) {
            fail("Could not start recording:\n" + e);
        }
    }

    private void stopVideo() {
        if (recorder == null) return;
        Recorder done = recorder;
        recorder = null;
        main.removeCallbacks(second);
        clock.setVisibility(View.GONE);
        showShutter();
        try {
            done.stop();
            say("Video saved");
        } catch (Exception e) {
            fail("The video was NOT saved (was it too short?):\n" + e);
        }
    }

    private final Runnable second = new Runnable() {
        @Override public void run() {
            long s = (SystemClock.elapsedRealtime() - recordingSince) / 1000;
            clock.setText(String.format(Locale.US, "REC %d:%02d", s / 60, s % 60));
            main.postDelayed(this, 500);
        }
    };

    static String name(float z) {
        float r = Math.round(z * 10) / 10f;
        return (r == (int) r ? String.valueOf((int) r) : String.valueOf(r)) + "×";
    }

    private final Runnable hideHint = () -> hint.setVisibility(View.GONE);

    void say(String s) { say(s, 2500); }

    void say(String s, int forMs) {
        hint.setText(s);
        if (hint.getVisibility() != View.VISIBLE) Ui.popIn(hint);
        main.removeCallbacks(hideHint);
        main.postDelayed(hideHint, forMs);
    }

    /** Stays on screen until tapped. */
    void fail(String s) {
        error.setText(s + "\n\n(Tap to close this)");
        error.setVisibility(View.VISIBLE);
        error.bringToFront();
        if (intro != null) intro.leave(true); // never hide an error under the opening screen
    }

    // ---------------------------------------------------------------- touch on the picture

    /** The picture's touches: tap to focus, slide up or down for brightness, pinch to zoom. */
    final class Marks extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ScaleGestureDetector pinch;
        private final int slop;
        private float x = -1, y, downX, downY;
        private int startEv;
        private boolean pinched, sliding, moved;
        private int swipe;
        private final Runnable release = () -> {
            // Back to automatic focus, so a moved phone does not shoot blurred. Brightness stays.
            x = -1;
            locked = false;
            update();
            invalidate();
        };

        Marks() {
            super(Main.this);
            slop = ViewConfiguration.get(Main.this).getScaledTouchSlop();
            pinch = new ScaleGestureDetector(Main.this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    setZoom(zoom * d.getScaleFactor());
                    say(name(zoom));
                    return true;
                }
            });
            pinch.setQuickScaleEnabled(false);
            setContentDescription("Camera picture. Tap to focus, then slide up or down for brightness. Pinch to zoom.");
        }

        void forget() {
            main.removeCallbacks(release);
            x = -1;
            invalidate();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            pinch.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    startEv = ev;
                    pinched = sliding = moved = false;
                    swipe = 0;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    pinched = true;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (pinched) break;
                    float dx = e.getX() - downX, dy = e.getY() - downY;
                    if (!moved && Math.hypot(dx, dy) > slop) {
                        moved = true;
                        sliding = x >= 0 && Math.abs(dy) > Math.abs(dx);
                        // Sideways changes the filter.
                        if (!sliding && Math.abs(dx) > Math.abs(dy)) swipe = dx < 0 ? 1 : -1;
                        if (sliding) main.removeCallbacks(release);
                    }
                    if (sliding) {
                        int span = evRange.getUpper() - evRange.getLower();
                        int next = (int) Maths.clamp(startEv - dy / (getHeight() / 2f) * span, evRange.getLower(), evRange.getUpper());
                        if (next != ev) {
                            ev = next;
                            update();
                            invalidate();
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (!pinched && !moved && !suggest.tap(e.getX(), e.getY(), getWidth(), getHeight())) focus(e.getX(), e.getY());
                    if (!pinched && swipe != 0 && Math.abs(e.getX() - downX) > dp(48)) {
                        filters.step(swipe);
                        say(filters.look.name(), 1200);
                    }
                    if (x >= 0) restartTimer();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (x >= 0) restartTimer();
                    break;
            }
            return true;
        }

        private void restartTimer() {
            main.removeCallbacks(release);
            main.postDelayed(release, 8000);
        }

        private void focus(float atX, float atY) {
            if (session == null) return;
            x = atX;
            y = atY;
            // When only a piece of the picture is shown, the tap is inside that piece.
            float px = crop[0] + (atX / getWidth() - 0.5f) * crop[2], py = crop[1] + (atY / getHeight() - 0.5f) * crop[2];
            int[] r = Maths.region(Maths.toSensor(px, py, sensorOrientation), sensor.width(), sensor.height());
            spot = new MeteringRectangle[]{new MeteringRectangle(r[0], r[1], r[2], r[3], MeteringRectangle.METERING_WEIGHT_MAX - 1)};
            ev = 0;
            locked = true;
            update();
            trigger(CameraMetadata.CONTROL_AF_TRIGGER_CANCEL);
            trigger(CameraMetadata.CONTROL_AF_TRIGGER_START);
            invalidate();
        }

        /** A line that stays level with the horizon; red when the phone is straight. */
        private void drawLevel(Canvas c) {
            if (level == null) return;
            boolean straight = Math.abs(level[1]) < 1;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setShadowLayer(dp(2), 0, 0, Color.BLACK);
            paint.setStrokeWidth(dp(2));
            paint.setColor(TEXT);
            c.save();
            c.rotate(level[0] - level[1], cx, cy); // two fixed end marks, square to how the phone is held
            c.drawLine(cx - dp(88), cy, cx - dp(68), cy, paint);
            c.drawLine(cx + dp(68), cy, cx + dp(88), cy, paint);
            c.restore();
            paint.setColor(straight ? RED : TEXT);
            paint.setStrokeWidth(dp(straight ? 4 : 2));
            c.save();
            c.rotate(level[0], cx, cy);
            c.drawLine(cx - dp(60), cy, cx + dp(60), cy, paint);
            c.restore();
        }

        private void drawGrid(Canvas c) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(0x80ECE6DA);
            paint.clearShadowLayer();
            for (int i = 1; i < 3; i++) {
                c.drawLine(getWidth() * i / 3f, 0, getWidth() * i / 3f, getHeight(), paint);
                c.drawLine(0, getHeight() * i / 3f, getWidth(), getHeight() * i / 3f, paint);
            }
        }

        @Override protected void onDraw(Canvas c) {
            suggest.draw(c, getWidth(), getHeight());
            if (settings.on(Settings.GRID)) drawGrid(c);
            if (settings.on(Settings.LEVEL)) drawLevel(c);
            if (x < 0) return;
            float half = dp(34), line = x + half + dp(26) < getWidth() ? x + half + dp(18) : x - half - dp(18);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(TEXT);
            paint.setShadowLayer(dp(2), 0, 0, Color.BLACK);
            c.drawRect(x - half, y - half, x + half, y + half, paint);
            float tall = dp(60);
            float mid = Maths.clamp(y, tall + dp(12), getHeight() - tall - dp(12));
            c.drawLine(line, mid - tall, line, mid + tall, paint);
            int reach = Math.max(1, Math.max(evRange.getUpper(), -evRange.getLower()));
            float knob = mid - tall * ev / reach;
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(line, knob, dp(8), paint);
        }
    }

    // ---------------------------------------------------------------- camera

    private boolean allowed() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (code == 2) {
            if (results.length > 0 && results[0] != PackageManager.PERMISSION_GRANTED) say("Videos will have no sound", 4000);
        } else if (allowed()) open();
        else fail("Vantage needs the camera. Open the phone's Settings, Apps, Vantage, Permissions, and allow Camera.");
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        tilt.enable();
        suggest.resume();
        Sensor gravity = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (gravity != null) sensors.registerListener(this, gravity, SensorManager.SENSOR_DELAY_UI);
        open();
    }

    @Override protected void onPause() {
        resumed = false;
        tilt.disable();
        suggest.pause();
        sensors.unregisterListener(this);
        stopCount();
        close();
        super.onPause();
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) { open(); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) { if (device != null) gl.output(t, w, h); }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) { close(); if (gl != null) gl.stopOutput(); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture t) { intro.leave(false); }

    private void open() {
        if (!resumed || opening || gl == null || device != null || !allowed() || !preview.isAvailable()) return;
        try {
            CameraCharacteristics c = manager.getCameraCharacteristics(CAMERA);
            sensorOrientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensor = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            zoomRange = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            evRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
            focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)[0];
            sensorLong = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE).getWidth();
            sensorShort = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE).getHeight();
            evStep = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP).floatValue();
            Size photo = photoSize(c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP));
            reader = ImageReader.newInstance(photo.getWidth(), photo.getHeight(), ImageFormat.JPEG, 3);
            reader.setOnImageAvailableListener(this::arrived, main);
            opening = true;
            int mine = generation;
            manager.openCamera(CAMERA, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    if (mine != generation) { d.close(); return; }
                    opening = false;
                    device = d;
                    start();
                }
                @Override public void onDisconnected(CameraDevice d) {
                    d.close();
                    if (mine == generation) { close(); fail("Another app took the camera."); }
                }
                @Override public void onError(CameraDevice d, int code) {
                    d.close();
                    if (mine == generation) { close(); fail("Camera error " + code + "."); }
                }
            }, main);
        } catch (Exception e) {
            close();
            fail("Could not open the camera:\n" + e);
        }
    }

    /** The biggest 4:3 JPEG the camera offers. */
    private static Size photoSize(StreamConfigurationMap map) {
        Size best = null;
        for (Size s : map.getOutputSizes(ImageFormat.JPEG))
            if (s.getWidth() * 3 == s.getHeight() * 4 && (best == null || s.getWidth() > best.getWidth())) best = s;
        return best != null ? best : map.getOutputSizes(ImageFormat.JPEG)[0];
    }

    /** The biggest 4:3 preview up to 1920 wide, so the screen is never stretched. */
    private static Size previewSize(StreamConfigurationMap map) {
        Size best = new Size(1440, 1080);
        int width = 0;
        for (Size s : map.getOutputSizes(SurfaceTexture.class))
            if (s.getWidth() * 3 == s.getHeight() * 4 && s.getWidth() <= 1920 && s.getWidth() > width) { best = s; width = s.getWidth(); }
        return best;
    }

    private void start() {
        try {
            Size look = previewSize(manager.getCameraCharacteristics(CAMERA).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP));
            // The camera draws into the filter, the filter draws onto the screen.
            preview.getSurfaceTexture().setDefaultBufferSize(preview.getWidth(), preview.getHeight());
            gl.output(preview.getSurfaceTexture(), preview.getWidth(), preview.getHeight());
            surface = gl.input(look.getWidth(), look.getHeight());
            live = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            live.addTarget(surface);
            int mine = generation;
            device.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                    Arrays.asList(new OutputConfiguration(surface), new OutputConfiguration(reader.getSurface())),
                    getMainExecutor(), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (mine != generation) return;
                    session = s;
                    zoomBar.range(zoomRange.getLower(), zoomRange.getUpper());
                    apply(zoom);
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) {
                    if (mine == generation) fail("The camera refused this setup.");
                }
            }));
        } catch (Exception e) {
            fail("Could not start the preview:\n" + e);
        }
    }

    private void close() {
        stopVideo(); // leaving the app or losing the camera saves what was recorded
        stopAuto(true);
        generation++;
        opening = busy = false;
        session = null;
        live = null;
        if (device != null) device.close();
        device = null;
        if (reader != null) reader.close();
        reader = null;
        surface = null; // it belongs to the filter drawing
        spot = null;
        locked = false;
        ev = 0;
        if (marks != null) marks.forget();
    }

    /** What the preview and the photo must share, so the photo looks like the screen. */
    private void settings(CaptureRequest.Builder b) {
        b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom);
        b.set(CaptureRequest.CONTROL_AF_MODE, locked ? CameraMetadata.CONTROL_AF_MODE_AUTO
                : videoMode ? CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO : CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                videoMode && this.settings.on(Settings.STEADY) ? CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON : CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
        // With zoom ratio in use these are measured on the zoomed picture, so no sums for zoom are needed.
        b.set(CaptureRequest.CONTROL_AF_REGIONS, spot);
        b.set(CaptureRequest.CONTROL_AE_REGIONS, spot);
        b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev);
    }

    private void update() {
        if (session == null) return;
        try {
            settings(live);
            session.setRepeatingRequest(live.build(), watch, main);
        } catch (Exception e) {
            fail("Camera setting failed:\n" + e);
        }
    }

    private void trigger(int what) {
        if (session == null) return;
        try {
            live.set(CaptureRequest.CONTROL_AF_TRIGGER, what);
            session.capture(live.build(), null, main);
            live.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE);
        } catch (Exception e) {
            fail("Focus failed:\n" + e);
        }
    }

    /** Zoom by hand (pinch or dial): at once, and it always wins over Suggest and auto. */
    void setZoom(float z) {
        suggest.cancel();
        letGo();
        releaseFrame();
        float next = Maths.clamp(z, zoomRange.getLower(), zoomRange.getUpper());
        if (next == zoom) return;
        forgetTap(); // a new zoom is a new picture
        apply(next);
    }

    /** Zoom smoothly, as when a zoom button is tapped. */
    void glide(float z) {
        suggest.cancel();
        letGo();
        forgetTap();
        autoFrom = 0; // the zoom they chose now stands
        animate(z, WHOLE, null); // eases out of a framed view too
    }

    private void forgetTap() {
        spot = null;
        locked = false;
        ev = 0;
        marks.forget();
    }

    private void apply(float z) {
        zoom = Maths.clamp(z, zoomRange.getLower(), zoomRange.getUpper());
        zoomBar.show(zoom);
        update();
    }

    private void frameView(float[] shown) {
        crop = shown.clone();
        if (gl != null) gl.part(crop);
    }

    /** Moves zoom and framing together over a third of a second; equal ratios take equal time. */
    private void animate(float to, float[] frame, Runnable then) {
        if (gliding != null) gliding.cancel();
        if (easing != null) easing.cancel();
        float from = zoom, end = Maths.clamp(to, zoomRange.getLower(), zoomRange.getUpper());
        float[] was = crop.clone();
        ValueAnimator a = gliding = ValueAnimator.ofFloat(0, 1);
        a.setDuration(320);
        a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        a.addUpdateListener(v -> {
            float t = (float) v.getAnimatedValue();
            frameView(Maths.blend(was, frame, t));
            apply(from * (float) Math.pow(end / from, t));
        });
        a.addListener(new AnimatorListenerAdapter() {
            private boolean stopped;
            @Override public void onAnimationCancel(Animator x) { stopped = true; }
            @Override public void onAnimationEnd(Animator x) { if (!stopped && then != null) then.run(); }
        });
        a.start();
    }

    boolean autoShot() { return settings.on(Settings.AUTO); }

    float mostZoom() { return zoomRange.getUpper(); }

    /** Auto photo after Suggest: go to this zoom and framing, then take it. In video mode it only frames. */
    void auto(float to, float[] frame) {
        stopAuto(false);
        forgetTap();
        autoFrom = zoom;
        animate(to, frame, () -> {
            if (videoMode) say("Framed for you. Press record.", 3000);
            else aim();
        });
        say(videoMode ? "Framing…" : "Hold still…", 1500);
    }

    /** Locks focus and waits for the camera to say it has; shoots anyway after a second and a half. */
    private void aim() {
        aiming = held = true;
        trigger(CameraMetadata.CONTROL_AF_TRIGGER_START);
        main.postDelayed(autoSnap, 1500);
    }

    private final CameraCaptureSession.CaptureCallback watch = new CameraCaptureSession.CaptureCallback() {
        @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult result) {
            if (!aiming) return;
            Float at = result.get(CaptureResult.CONTROL_ZOOM_RATIO);
            if (at != null && Math.abs(at - zoom) > 0.02f * zoom) return; // a picture from before the zoom arrived
            Integer focus = result.get(CaptureResult.CONTROL_AF_STATE);
            if (focus == null || focus == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED || focus == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED) {
                aiming = false;
                main.removeCallbacks(autoSnap);
                main.post(autoSnap);
            }
        }
    };

    private final Runnable autoSnap = () -> {
        aiming = false;
        shoot();
        boolean started = busy;
        letGo(); // queued after the photo
        if (!started) stopAuto(true);
    };

    /** Stops waiting to shoot and gives focus back to the camera. */
    private void letGo() {
        aiming = false;
        main.removeCallbacks(this.autoSnap);
        if (!held) return;
        held = false;
        trigger(CameraMetadata.CONTROL_AF_TRIGGER_CANCEL);
    }

    /** A framed view opens back out smoothly while zooming by hand. */
    private void releaseFrame() {
        if (gliding != null) gliding.cancel();
        autoFrom = 0;
        if (crop[2] >= 1 || easing != null && easing.isRunning()) return;
        float[] was = crop.clone();
        easing = ValueAnimator.ofFloat(0, 1);
        easing.setDuration(320);
        easing.addUpdateListener(v -> frameView(Maths.blend(was, WHOLE, (float) v.getAnimatedValue())));
        easing.start();
    }

    /** Drops any automatic framing; restore also goes back to the zoom from before an automatic photo. */
    private void stopAuto(boolean restore) {
        letGo();
        if (gliding != null) gliding.cancel();
        if (easing != null) easing.cancel();
        float back = autoFrom;
        autoFrom = 0;
        if (crop[2] == 1 && back == 0) return;
        frameView(WHOLE);
        if (restore && back > 0) apply(back);
    }

    // ---------------------------------------------------------------- photo

    @Override public boolean onKeyDown(int key, KeyEvent e) {
        if (!isShutterKey(key)) return super.onKeyDown(key, e);
        if (settings.on(Settings.VOLUME) && key != KeyEvent.KEYCODE_CAMERA) stepZoom(key == KeyEvent.KEYCODE_VOLUME_UP);
        else if (e.getRepeatCount() == 0) press();
        return true;
    }

    @Override public boolean onKeyUp(int key, KeyEvent e) {
        return isShutterKey(key) || super.onKeyUp(key, e);
    }

    private void stepZoom(boolean in) {
        float[] stops = ZoomBar.STOPS;
        for (int i = 0; i < stops.length; i++) {
            float s = stops[in ? i : stops.length - 1 - i];
            if (in ? s > zoom + 0.05f : s < zoom - 0.05f) {
                glide(s);
                return;
            }
        }
    }

    private static boolean isShutterKey(int key) {
        return key == KeyEvent.KEYCODE_VOLUME_UP || key == KeyEvent.KEYCODE_VOLUME_DOWN || key == KeyEvent.KEYCODE_CAMERA;
    }

    private void showTimer() {
        timer.setText(wait == 0 ? "Timer off" : "Timer " + wait + " s");
        timer.setBackground(round(wait == 0 ? BUTTON : RED, dp(20)));
    }

    /** Shutter or volume button: shoot, start the timer, or stop a running timer. */
    private void press() {
        // They are taking it themselves: finish any framing now, and no automatic shot on top.
        if (gliding != null && gliding.isRunning()) gliding.end();
        letGo();
        if (recorder != null) stopVideo();
        else if (left > 0) stopCount();
        else if (wait == 0) capture();
        else if (session != null) {
            left = wait + 1;
            tick.run();
        }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (--left > 0) {
                count.setText(String.valueOf(left));
                main.postDelayed(this, 1000);
            } else {
                count.setText("");
                capture();
            }
        }
    };

    private void capture() {
        if (videoMode) startVideo();
        else shoot();
    }

    private void stopCount() {
        main.removeCallbacks(tick);
        left = 0;
        if (count != null) count.setText("");
    }

    @Override public void onSensorChanged(SensorEvent e) {
        float[] next = Maths.level(e.values[0], e.values[1], e.values[2]);
        if (next == null && level == null) return;
        level = next;
        marks.invalidate();
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) { }

    private void shoot() {
        if (session == null || busy) return;
        try {
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(reader.getSurface());
            settings(b);
            shotCrop = crop.clone();
            shotTurn = Maths.quarter(phoneDegrees);
            b.set(CaptureRequest.JPEG_ORIENTATION, Maths.jpegRotation(sensorOrientation, phoneDegrees));
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
            busy = true;
            session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureFailed(CameraCaptureSession s, CaptureRequest r, CaptureFailure f) {
                    busy = false;
                    fail("The photo failed (reason " + f.getReason() + ").");
                }
                @Override public void onCaptureBufferLost(CameraCaptureSession s, CaptureRequest r, Surface target, long frame) {
                    busy = false;
                    fail("The phone lost the photo. Please take it again.");
                }
            }, main);
            if (settings.on(Settings.SOUND)) sound.play(MediaActionSound.SHUTTER_CLICK);
            preview.setAlpha(0.2f);
            preview.animate().alpha(1).setDuration(250);
        } catch (Exception e) {
            busy = false;
            fail("Could not take the photo:\n" + e);
        }
    }

    private void arrived(ImageReader r) {
        busy = false;
        byte[] jpeg;
        String size;
        try (Image i = r.acquireNextImage()) {
            java.nio.ByteBuffer data = i.getPlanes()[0].getBuffer();
            jpeg = new byte[data.remaining()];
            data.get(jpeg);
            size = i.getWidth() + "×" + i.getHeight();
        } catch (Exception e) {
            fail("Could not read the photo:\n" + e);
            return;
        }
        Looks look = filters.look; // the filter on screen as the photo arrived
        float[] part = shotCrop;
        int turned = shotTurn;
        boolean framed = part[2] < 0.999f;
        if (autoFrom > 0) main.postDelayed(() -> { // let them see what was taken, then go back
            if (autoFrom == 0) return;
            float back = autoFrom;
            autoFrom = 0;
            animate(back, WHOLE, null);
        }, 900);
        saver.execute(() -> {
            String name = "VANTAGE_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
            try {
                save(jpeg, name); // the clean original, always first
            } catch (Exception e) {
                runOnUiThread(() -> fail("The photo was NOT saved:\n" + e));
                return;
            }
            if (look.plain() && !framed) {
                String done = "Saved " + size + ", " + Math.round(jpeg.length / 1e5) / 10.0 + " MB";
                runOnUiThread(() -> say(done));
                return;
            }
            try {
                Bitmap clean = ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(jpeg)),
                        (d, info, src) -> d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE));
                if (framed) {
                    int[] keep = Maths.cut(part[0], part[1], part[2], turned, clean.getWidth(), clean.getHeight());
                    Bitmap cut = Bitmap.createBitmap(clean, keep[0], keep[1], keep[2], keep[3]);
                    if (cut != clean) clean.recycle();
                    clean = cut;
                }
                Bitmap filtered = look.plain() ? clean : gl.photo(clean, look);
                if (filtered != clean) clean.recycle();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                filtered.compress(Bitmap.CompressFormat.JPEG, 95, out);
                filtered.recycle();
                save(out.toByteArray(), name + "_" + (look.plain() ? "framed" : look.name().replace(' ', '_')));
                runOnUiThread(() -> say(framed ? "Framed photo saved. The full one is kept too." : "Saved with " + look.name() + ". Original kept."));
            } catch (Throwable e) {
                runOnUiThread(() -> fail("The original is saved, but the finished copy failed:\n" + e));
            }
        });
    }

    private void save(byte[] jpeg, String name) throws Exception {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name + ".jpg");
        v.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Vantage");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        ContentResolver files = getContentResolver();
        Uri uri = files.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new java.io.IOException("the phone would not create the file");
        try {
            try (OutputStream out = files.openOutputStream(uri)) { out.write(jpeg); }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            files.update(uri, v, null, null);
        } catch (Exception e) {
            files.delete(uri, null, null);
            throw e;
        }
    }

    @Override protected void onDestroy() {
        sound.release();
        suggest.destroy();
        if (gl != null) saver.execute(gl::release); // after any photo still being saved
        saver.shutdown();
        super.onDestroy();
    }
}
