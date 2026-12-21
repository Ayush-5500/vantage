package app.vantage;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import android.graphics.*;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.util.Base64;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The Suggest button. The AI file runs here, the crop scoring runs as JavaScript in a hidden page
 * (assets/suggest.js), and the gyroscope keeps the boxes on the scenery while they aim.
 * It only suggests: any zoom by hand cancels it.
 */
final class Suggest implements SensorEventListener {
    private static final class Option {
        float cx, cy, k, zoom;
        boolean soft;
    }

    private final Main app;
    private final SensorManager sensors;
    final LinearLayout chips;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private OrtSession model;
    private WebView page;
    private boolean pageReady;
    private String waiting;

    private Option[] options;
    private int chosen = -1, run; // run: results from a cancelled look are ignored
    private boolean thinking;
    private final float[] now = new float[9], then = new float[9];
    private boolean haveNow;
    private float tanW, tanH;
    private long started, linedSince;
    private int turn; // how the phone was held when the picture was taken

    private final Runnable tooSlow = () -> stop("Suggest took too long and was stopped.");

    Suggest(Main app) {
        this.app = app;
        sensors = (SensorManager) app.getSystemService(Main.SENSOR_SERVICE);
        chips = new LinearLayout(app);
        chips.setGravity(android.view.Gravity.CENTER);
        chips.setPadding(app.dp(4), app.dp(6), app.dp(4), app.dp(6));
        chips.setVisibility(View.GONE);
    }

    void resume() {
        Sensor s = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (s != null) sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME);
    }

    void pause() {
        sensors.unregisterListener(this);
        haveNow = false;
        cancel();
    }

    boolean active() { return thinking || options != null; }

    void cancel() {
        if (!active()) return;
        run++;
        thinking = false;
        options = null;
        chosen = -1;
        app.main.removeCallbacks(tooSlow);
        chips.setVisibility(View.GONE);
        app.hint.setVisibility(View.GONE);
        app.marks.invalidate();
    }

    private void stop(String problem) {
        cancel();
        app.fail(problem);
    }

    /** The button: look, or put an earlier suggestion away. tanWide and tanTall describe the view at this zoom. */
    void press(Bitmap screen, float zoom, int phoneDegrees, float tanWide, float tanTall) {
        if (active()) { cancel(); return; }
        if (screen == null) return;
        thinking = true;
        int mine = ++run;
        started = System.currentTimeMillis();
        turn = Maths.quarter(phoneDegrees);
        tanW = tanWide;
        tanH = tanTall;
        System.arraycopy(now, 0, then, 0, 9);
        app.say("Looking…", 30000);
        app.main.postDelayed(tooSlow, 30000);
        // The scorer must see the picture the right way up.
        Matrix m = new Matrix();
        m.postRotate(turn);
        Bitmap upright = Bitmap.createBitmap(screen, 0, 0, screen.getWidth(), screen.getHeight(), m, true);
        new Thread(() -> {
            try {
                String call = think(upright, zoom);
                app.runOnUiThread(() -> { if (mine == run) send(call); });
            } catch (Throwable e) { // Throwable: a missing native library is not an Exception
                app.runOnUiThread(() -> { if (mine == run) stop("Suggest failed:\n" + e); });
            }
        }).start();
    }

    private byte[] asset(String name) throws Exception {
        try (InputStream in = app.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] block = new byte[1 << 16];
            for (int n; (n = in.read(block)) > 0; ) out.write(block, 0, n);
            return out.toByteArray();
        }
    }

    /** Runs the AI file and writes the JavaScript call that hands the results to the scorer. */
    private synchronized String think(Bitmap picture, float zoom) throws Exception {
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        if (model == null) model = env.createSession(asset("cnn-taps.onnx"), new OrtSession.SessionOptions());
        float scale = 256f / Math.min(picture.getWidth(), picture.getHeight());
        int w = Maths.round32(picture.getWidth() * scale), h = Maths.round32(picture.getHeight() * scale);
        int[] px = new int[w * h];
        Bitmap.createScaledBitmap(picture, w, h, true).getPixels(px, 0, w, 0, 0, w, h);
        float[] mean = {0.485f, 0.456f, 0.406f}, std = {0.229f, 0.224f, 0.225f};
        FloatBuffer input = ByteBuffer.allocateDirect(12 * w * h).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int c = 0; c < 3; c++)
            for (int i = 0; i < w * h; i++) input.put(c * w * h + i, (((px[i] >> (16 - 8 * c)) & 255) / 255f - mean[c]) / std[c]);

        StringBuilder taps = new StringBuilder("[");
        try (OnnxTensor in = OnnxTensor.createTensor(env, input, new long[]{1, 3, h, w});
             OrtSession.Result out = model.run(Collections.singletonMap("input", in))) {
            for (String name : new String[]{"365", "426", "624"}) {
                OnnxTensor t = (OnnxTensor) out.get(name).get();
                long[] shape = t.getInfo().getShape();
                FloatBuffer values = t.getFloatBuffer();
                ByteBuffer bytes = ByteBuffer.allocate(values.remaining() * 4).order(ByteOrder.LITTLE_ENDIAN);
                bytes.asFloatBuffer().put(values);
                taps.append("['").append(Base64.encodeToString(bytes.array(), Base64.NO_WRAP)).append("',")
                        .append(shape[1]).append(',').append(shape[2]).append(',').append(shape[3]).append("],");
            }
        }
        taps.append(']');
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        picture.compress(Bitmap.CompressFormat.JPEG, 92, jpeg);
        return "suggest('" + Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP) + "'," + taps + "," + w + "," + h + "," + zoom + ")";
    }

    private void send(String call) {
        if (page == null) {
            try {
                page = new WebView(app);
                page.getSettings().setJavaScriptEnabled(true); // only our own bundled script; the app has no internet permission
                page.addJavascriptInterface(this, "app");
                page.setWebViewClient(new WebViewClient() {
                    @Override public void onPageFinished(WebView v, String url) {
                        pageReady = true;
                        if (waiting != null) v.evaluateJavascript(waiting, null);
                        waiting = null;
                    }
                });
                String script = new String(asset("suggest.js"), StandardCharsets.UTF_8).replace("</script", "<\\/script");
                page.loadDataWithBaseURL(null, "<meta charset=\"utf-8\"><script>" + script + "</script>", "text/html", "utf-8", null);
            } catch (Exception e) {
                stop("Suggest could not start:\n" + e);
                return;
            }
        }
        if (pageReady) page.evaluateJavascript(call, null);
        else waiting = call;
    }

    @JavascriptInterface public void done(String json) { app.runOnUiThread(() -> show(json)); }

    @JavascriptInterface public void fail(String why) { app.runOnUiThread(() -> { if (thinking) stop("Suggest failed:\n" + why); }); }

    private void show(String json) {
        if (!thinking) return;
        thinking = false;
        app.main.removeCallbacks(tooSlow);
        try {
            JSONArray a = new JSONArray(json);
            options = new Option[a.length()];
            chips.removeAllViews();
            for (int i = 0; i < options.length; i++) {
                JSONObject o = a.getJSONObject(i);
                Option p = options[i] = new Option();
                float[] at = Maths.turn((float) o.getDouble("cx") - 0.5f, (float) o.getDouble("cy") - 0.5f, 360 - turn);
                p.cx = at[0] + 0.5f;
                p.cy = at[1] + 0.5f;
                p.k = (float) o.getDouble("k");
                p.zoom = (float) o.getDouble("zoom");
                p.soft = o.getBoolean("soft");
                int index = i;
                Button b = app.button("Option " + (i + 1) + ": " + Main.name(p.zoom) + (p.soft ? " (soft)" : ""), 14);
                b.setBackground(Main.round(0x99161412, app.dp(22)));
                Ui.bouncy(b);
                b.setPadding(app.dp(14), 0, app.dp(14), 0);
                b.setOnClickListener(v -> choose(index));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, app.dp(44));
                lp.setMargins(app.dp(5), 0, app.dp(5), 0);
                chips.addView(b, lp);
            }
        } catch (Exception e) {
            stop("Suggest gave an answer the app could not read:\n" + e);
            return;
        }
        Ui.popIn(chips);
        app.say("Pick a box, or zoom any way you like  (" + Math.round((System.currentTimeMillis() - started) / 100.0) / 10.0 + " s)", 6000);
        app.marks.invalidate();
    }

    private void choose(int i) {
        chosen = i;
        linedSince = 0;
        chips.setVisibility(View.GONE);
        app.marks.invalidate();
        if (app.autoShot()) { // auto: frame it straight away if the box is still in view, no aiming needed
            float[] at = centre(options[i]);
            float[] f = Maths.frame(at[0], at[1], options[i].k, app.mostZoom() / app.zoom);
            if (f != null) {
                cancel();
                app.auto(app.zoom * f[0], new float[]{f[1], f[2], f[3]});
                return;
            }
        }
        if (!haveNow) finish(); // no gyroscope: nothing to guide with
    }

    /** A tap on a box picks it. False if the tap was not on one. */
    boolean tap(float x, float y, int width, int height) {
        if (options == null || chosen >= 0) return false;
        int best = -1;
        for (int i = 0; i < options.length; i++) {
            RectF box = box(options[i], width, height);
            if (box.contains(x, y) && (best < 0 || options[i].k > options[best].k)) best = i;
        }
        if (best >= 0) choose(best);
        return best >= 0;
    }

    private float[] centre(Option o) {
        return haveNow ? Maths.follow(then, now, o.cx, o.cy, tanW, tanH) : new float[]{o.cx, o.cy};
    }

    private RectF box(Option o, int width, int height) {
        float[] c = centre(o);
        float w = width / o.k, h = height / o.k;
        return new RectF(c[0] * width - w / 2, c[1] * height - h / 2, c[0] * width + w / 2, c[1] * height + h / 2);
    }

    private void finish() {
        float zoom = options[chosen].zoom;
        cancel();
        if (app.autoShot()) {
            app.auto(zoom, new float[]{0.5f, 0.5f, 1});
            return;
        }
        app.glide(zoom);
        app.say("Lined up. Take the photo!", 3000);
    }

    void draw(Canvas c, int width, int height) {
        if (options == null) return;
        paint.setShadowLayer(app.dp(2), 0, 0, Color.BLACK);
        for (int i = 0; i < options.length; i++) {
            if (chosen >= 0 && i != chosen) continue;
            RectF box = box(options[i], width, height);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(app.dp(3));
            paint.setColor(i == 0 ? Color.WHITE : 0xFFE8B45A);
            c.drawRoundRect(box, app.dp(10), app.dp(10), paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(app.dp(18));
            c.drawText(String.valueOf(i + 1), box.left + app.dp(9), box.top + app.dp(23), paint);
        }
        if (chosen < 0) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.WHITE);
        paint.setPathEffect(new DashPathEffect(new float[]{app.dp(8), app.dp(6)}, 0));
        c.drawCircle(width / 2f, height / 2f, app.dp(30), paint);
        paint.setPathEffect(null);
        float[] at = centre(options[chosen]);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Main.RED);
        c.drawCircle(at[0] * width, at[1] * height, app.dp(9), paint);
    }

    @Override public void onSensorChanged(SensorEvent e) {
        SensorManager.getRotationMatrixFromVector(now, e.values);
        haveNow = true;
        if (options == null) return;
        app.marks.invalidate();
        if (chosen < 0) return;
        float[] at = centre(options[chosen]);
        float[] held = Maths.turn(at[0] - 0.5f, at[1] - 0.5f, turn); // as the person holding it sees it
        boolean across = Math.abs(held[0]) > 0.04f, down = Math.abs(held[1]) > 0.04f;
        long t = System.currentTimeMillis();
        if (across || down) {
            linedSince = 0;
            app.say(across && (!down || Math.abs(held[0]) > Math.abs(held[1]))
                    ? (held[0] > 0 ? "Turn a little right" : "Turn a little left")
                    : (held[1] > 0 ? "Tilt down a little" : "Tilt up a little"), 1000);
        } else if (linedSince == 0) {
            linedSince = t;
        } else if (t - linedSince > 400) {
            finish();
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) { }

    void destroy() {
        if (page != null) page.destroy();
        page = null;
    }
}
