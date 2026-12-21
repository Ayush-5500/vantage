package app.vantage;

import android.graphics.*;
import android.opengl.*;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * Draws pictures through a filter. One shader for the live view, photos and videos, so they match.
 * Frames come in on input() (camera or video decoder) and go out to the screen given to output(),
 * and also to a video encoder while one is set with record(). All GL work runs on this object's own thread.
 */
final class Gl {
    interface Problem { void say(String what); }

    private static final String VERTEX =
            "attribute vec2 pos; uniform mat4 st; uniform float flip; uniform vec3 crop; varying vec2 tex; varying vec2 pic;\n" +
            "void main() { gl_Position = vec4(pos, 0.0, 1.0); vec2 u = pos * 0.5 + 0.5; tex = (st * vec4(crop.xy + (u - 0.5) * crop.z, 0.0, 1.0)).xy;\n" +
            "  pic = vec2(u.x, flip > 0.5 ? u.y : 1.0 - u.y); }";

    // The colour steps are the CSS filter formulin the same order as a web page would apply them.
    private static final String FRAGMENT =
            "precision highp float; varying vec2 tex; varying vec2 pic;\n" +
            "uniform SAMPLER frame; uniform sampler2D stamp;\n" +
            "uniform float tone[6]; uniform vec4 tint; uniform vec3 amount; uniform vec4 spot; uniform float turn; uniform vec2 cells;\n" +
            "uniform vec4 pane[4]; uniform vec3 view; uniform sampler2D haze; uniform vec2 cell; uniform float frost;\n" +
            "vec3 keep(vec3 c) { return clamp(c, 0.0, 1.0); }\n" +
            "float soft(float b, float s) { if (s <= 0.5) return b - (1.0 - 2.0 * s) * b * (1.0 - b);\n" +
            "  float d = b <= 0.25 ? ((16.0 * b - 12.0) * b + 4.0) * b : sqrt(b); return b + (2.0 * s - 1.0) * (d - b); }\n" +
            "void main() {\n" +
            // Liquid glass: inside a panel the picture is blurred, and bent a little towards the middle near the edge.
            "  float glass = 0.0, rim = 0.0; vec2 bend = vec2(0.0);\n" +
            "  for (int i = 0; i < 4; i++) {\n" +
            "    if (pane[i].z <= 0.0) continue;\n" +
            "    vec2 hs = pane[i].zw * 0.5, q = pic * view.xy - (pane[i].xy + hs);\n" +
            "    float r = min(view.z, min(hs.x, hs.y)); vec2 k = abs(q) - hs + r;\n" +
            "    float d = length(max(k, 0.0)) + min(max(k.x, k.y), 0.0) - r;\n" +
            "    if (d < 0.0) { glass = 1.0; rim = clamp(1.0 + d / (view.z * 0.6), 0.0, 1.0); bend = -q / hs * rim * rim * view.z * 0.7; } }\n" +
            "  vec3 c;\n" +
            "  if (glass > 0.5) {\n" +
// "haze" is a tiny copy of the picture, so nine smooth reads give a deep, even blur.
            "    vec2 at = pic + bend / view.xy; at.y = 1.0 - at.y; vec3 sum = vec3(0.0);\n" +
            "    for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) sum += texture2D(haze, at + vec2(float(i), float(j)) * cell).rgb;\n" +
            "    c = sum / 9.0;\n" +
            "  } else c = texture2D(frame, tex).rgb;\n" +
            "  vec3 sep = vec3(dot(c, vec3(0.393, 0.769, 0.189)), dot(c, vec3(0.349, 0.686, 0.168)), dot(c, vec3(0.272, 0.534, 0.131)));\n" +
            "  c = keep(mix(c, sep, tone[0]));\n" +
            "  c = keep(mix(vec3(dot(c, vec3(0.213, 0.715, 0.072))), c, tone[1]));\n" +
            "  c = keep((c - 0.5) * tone[2] + 0.5);\n" +
            "  c = keep(c * tone[3]);\n" +
            "  float a = radians(tone[4]), co = cos(a), si = sin(a);\n" +
            "  c = keep(vec3(\n" +
            "    dot(c, vec3(0.213 + co * 0.787 - si * 0.213, 0.715 - co * 0.715 - si * 0.715, 0.072 - co * 0.072 + si * 0.928)),\n" +
            "    dot(c, vec3(0.213 - co * 0.213 + si * 0.143, 0.715 + co * 0.285 + si * 0.140, 0.072 - co * 0.072 - si * 0.283)),\n" +
            "    dot(c, vec3(0.213 - co * 0.213 - si * 0.787, 0.715 - co * 0.715 + si * 0.715, 0.072 + co * 0.928 + si * 0.072))));\n" +
            "  c = mix(c, vec3(dot(c, vec3(0.2126, 0.7152, 0.0722))), tone[5]);\n" +
            "  if (tint.a > 1.5) c = mix(c, c * tint.rgb, amount.x);\n" +
            "  else if (tint.a > 0.5) c = mix(c, vec3(soft(c.r, tint.r), soft(c.g, tint.g), soft(c.b, tint.b)), amount.x);\n" +
            "  float far = length((pic - 0.5) * 2.0) / 1.4142;\n" +
            "  c *= 1.0 - amount.y * clamp((far - 0.45) / 0.55, 0.0, 1.0);\n" +
            "  if (amount.z > 0.0) {\n" +
            "    float n = fract(sin(dot(floor(pic * cells), vec2(12.9898, 78.233))) * 43758.5453);\n" +
            "    n = 0.5 + (n - 0.5) * 0.7;\n" +
            "    vec3 over = mix(2.0 * c * n, 1.0 - 2.0 * (1.0 - c) * (1.0 - n), step(0.5, c));\n" +
            "    c = mix(c, over, amount.z); }\n" +
            "  if (spot.z > 0.0) {\n" +
            "    vec2 u = pic;\n" +
            "    if (turn > 2.5) u = vec2(pic.y, 1.0 - pic.x); else if (turn > 1.5) u = 1.0 - pic; else if (turn > 0.5) u = vec2(1.0 - pic.y, pic.x);\n" +
            "    vec2 s = (u - spot.xy) / spot.zw;\n" +
            "    if (s.x >= 0.0 && s.x <= 1.0 && s.y >= 0.0 && s.y <= 1.0) { vec4 d = texture2D(stamp, s); c = c * (1.0 - d.a) + d.rgb; } }\n" +
            "  if (glass > 0.5) c = mix(c, vec3(0.09, 0.08, 0.07), frost) + rim * rim * rim * 0.22;\n" +
            "  gl_FragColor = vec4(c, 1.0); }";

    private static final float[] WHOLE = {0.5f, 0.5f, 1};
    private volatile float[] part = WHOLE;          // the piece of the camera picture shown and recorded: centre x, y (screen, 0..1), size
    private volatile float[] panes = new float[16]; // glass panels on the screen: x, y, width, height in pixels
    private volatile float corner = 1;
    private volatile int blur = 2;                  // glass blur setting 0..2
    private static final float[] NONE = new float[16];
    private static final int[][] SMALL = {{270, 360}, {135, 180}, {68, 90}, {34, 45}}; // each half the one before
    private final int[] small = new int[SMALL.length], copy = new int[1];

    private static final class Window {
        EGLSurface egl;
        Surface own; // made here, so released here
        int width, height, turn;
    }

    private final HandlerThread thread = new HandlerThread("gl");
    private final Handler handler;
    private final Problem problem;
    private EGLDisplay display;
    private EGLContext context;
    private EGLConfig config;
    private EGLSurface idle;
    private Window screen, file;
    private int camera, stampTexture, live, still; // texture ids and the two shader programs
    private SurfaceTexture in;
    private Surface inSurface;
    private final float[] matrix = new float[16];
    private final FloatBuffer square = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private volatile Looks look = new Looks(0, 1);
    private boolean failed;

    Gl(Problem problem) {
        this.problem = problem;
        thread.start();
        handler = new Handler(thread.getLooper());
        square.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
        run(() -> {
            setup();
            return null;
        });
    }

    /** Runs on the GL thread and waits for it. */
    private <T> T run(Callable<T> job) {
        FutureTask<T> task = new FutureTask<>(job);
        if (!handler.post(task)) return null; // already released: waiting would hang the app
        try {
            return task.get();
        } catch (Exception e) {
            Throwable why = e.getCause() != null ? e.getCause() : e;
            throw new RuntimeException("Drawing failed: " + why, why);
        }
    }

    private void setup() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2];
        EGL14.eglInitialize(display, version, 0, version, 1);
        EGLConfig[] found = new EGLConfig[1];
        int[] n = new int[1];
        // First a setup that can also feed a video encoder; if the phone has none, at least the camera view works.
        for (int recordable = 1; recordable >= 0 && n[0] == 0; recordable--) {
            int[] want = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT,
                    recordable == 1 ? 0x3142 /* EGL_RECORDABLE_ANDROID */ : EGL14.EGL_NONE, 1, EGL14.EGL_NONE};
            EGL14.eglChooseConfig(display, want, 0, found, 0, 1, n, 0);
        }
        if (n[0] == 0) throw new IllegalStateException("no graphics setup");
        config = found[0];
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        idle = EGL14.eglCreatePbufferSurface(display, config, new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        current(idle);
        live = program(true);
        still = program(false);
        camera = texture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES);
        stampTexture = texture(GLES20.GL_TEXTURE_2D);
        Bitmap date = Bitmap.createBitmap(256, 48, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFF9B3D);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(40);
        p.setTextAlign(Paint.Align.RIGHT);
        new Canvas(date).drawText(new SimpleDateFormat("dd MM yy", Locale.US).format(new Date()), 252, 38, p);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, date, 0);
        for (int i = 0; i < SMALL.length; i++) {
            small[i] = texture(GLES20.GL_TEXTURE_2D);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, SMALL[i][0], SMALL[i][1], 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        }
        GLES20.glGenFramebuffers(1, copy, 0);
    }

    /** Shrinks the camera picture step by step; the smaller the last step, the blurrier the glass. */
    private void haze() {
        current(idle);
        float[] same = new float[16];
        android.opengl.Matrix.setIdentityM(same, 0);
        Looks plain = new Looks(0, 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, copy[0]);
        for (int i = 0; i <= blur + 1; i++) {
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, small[i], 0);
            if (i == 0) paint(plain, live, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camera, matrix, SMALL[i][0], SMALL[i][1], false, 0, part, NONE);
            else paint(plain, still, GLES20.GL_TEXTURE_2D, small[i - 1], same, SMALL[i][0], SMALL[i][1], false, 0, WHOLE, NONE);
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
    }

    private void current(EGLSurface s) {
        if (!EGL14.eglMakeCurrent(display, s, s, context)) throw new IllegalStateException("graphics lost " + EGL14.eglGetError());
    }

    private static int texture(int kind) {
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        GLES20.glBindTexture(kind, id[0]);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return id[0];
    }

    private static int program(boolean external) {
        String fragment = external
                ? "#extension GL_OES_EGL_image_external : require\n" + FRAGMENT.replace("SAMPLER", "samplerExternalOES")
                : FRAGMENT.replace("SAMPLER", "sampler2D");
        int p = GLES20.glCreateProgram();
        for (int kind : new int[]{GLES20.GL_VERTEX_SHADER, GLES20.GL_FRAGMENT_SHADER}) {
            int s = GLES20.glCreateShader(kind);
            GLES20.glShaderSource(s, kind == GLES20.GL_VERTEX_SHADER ? VERTEX : fragment);
            GLES20.glCompileShader(s);
            int[] ok = new int[1];
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("shader: " + GLES20.glGetShaderInfoLog(s));
            GLES20.glAttachShader(p, s);
        }
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("shader link: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }

    private void paint(Looks l, int program, int kind, int source, float[] st, int w, int h, boolean readBack, int turned, float[] shown, float[] glass) {
        float[][] v = l.values();
        GLES20.glViewport(0, 0, w, h);
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stampTexture);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glass == NONE ? 0 : small[blur + 1]);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(kind, source);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "haze"), 2);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "cell"), 1f / SMALL[blur + 1][0], 1f / SMALL[blur + 1][1]);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "frost"), new float[]{0.35f, 0.52f, 0.68f}[blur]);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "frame"), 0);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "stamp"), 1);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "st"), 1, false, st, 0);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "flip"), readBack ? 1 : 0);
        GLES20.glUniform1fv(GLES20.glGetUniformLocation(program, "tone"), 6, v[0], 0);
        GLES20.glUniform4fv(GLES20.glGetUniformLocation(program, "tint"), 1, v[1], 0);
        GLES20.glUniform3fv(GLES20.glGetUniformLocation(program, "amount"), 1, v[2], 0);
        // The date sits bottom right of the upright picture, 30% of its short side wide.
        boolean sideways = turned % 180 != 0;
        float uw = sideways ? h : w, uh = sideways ? w : h;
        float sw = 0.3f * Math.min(uw, uh), sh = sw * 48 / 256;
        if (l.stamped()) GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "spot"), 1 - (sw + 0.03f * uw) / uw, 1 - (sh + 0.02f * uh) / uh, sw / uw, sh / uh);
        else GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "spot"), 0, 0, 0, 0);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "turn"), turned / 90);
        float grain = Math.max(1, Math.min(w, h) / 700f); // cell size in pixels: the same look at any resolution
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "cells"), w / grain, h / grain);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "crop"), shown[0], 1 - shown[1], shown[2]); // GL counts up
        GLES20.glUniform4fv(GLES20.glGetUniformLocation(program, "pane"), 4, glass, 0);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "view"), w, h, corner);
        int pos = GLES20.glGetAttribLocation(program, "pos");
        GLES20.glEnableVertexAttribArray(pos);
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, square);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    void look(Looks l) {
        look = l;
        handler.post(() -> guard(() -> show(-1))); // show the change without waiting for the next frame
    }

    private void guard(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            if (!failed) problem.say("The filter view stopped:\n" + e);
            failed = true;
        }
    }

    /** Draws the current frame; nanos 0 or more also writes it to the video being recorded. */
    private void show(long nanos) {
        if (in == null) return;
        in.getTransformMatrix(matrix);
        if (screen != null) draw(screen, -1);
        if (file != null && nanos >= 0) draw(file, nanos);
    }

    private void draw(Window w, long nanos) {
        float[] glass = w == screen && (panes[2] > 0) ? panes : NONE; // panels are listed from the first slot
        if (glass != NONE) haze();
        current(w.egl);
        paint(look, live, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camera, matrix, w.width, w.height, false, w.turn, part, glass);
        if (w == file) EGLExt.eglPresentationTimeANDROID(display, w.egl, nanos);
        EGL14.eglSwapBuffers(display, w.egl);
    }

    void part(float[] shown) { part = shown.clone(); }

    /** Where the glass panels are now; the next frame draws them. */
    void glass(float[] rects, float radius, int level) {
        corner = radius;
        blur = level;
        panes = rects.clone();
    }

    /** The camera picture as it is, with no filter, glass or framing, for Suggest. Null before the first frame. */
    Bitmap snapshot(int w, int h) {
        return run(() -> {
            if (in == null) return null;
            current(idle);
            float[] upside = new float[16];
            in.getTransformMatrix(upside);
            android.opengl.Matrix.translateM(upside, 0, 0, 1, 0); // pixels are read bottom row first
            android.opengl.Matrix.scaleM(upside, 0, 1, -1, 1);
            return read(w, h, () -> paint(new Looks(0, 0), live, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camera, upside, w, h, true, 0, WHOLE, NONE));
        });
    }

    /** Draws off screen and reads the result back. GL thread only. */
    private Bitmap read(int w, int h, Runnable drawIt) {
        int target = texture(GLES20.GL_TEXTURE_2D);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        int[] fb = new int[1];
        GLES20.glGenFramebuffers(1, fb, 0);
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0]);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, target, 0);
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("photo too big for the graphics chip");
            drawIt.run();
            ByteBuffer out = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, out);
            if (GLES20.glGetError() != GLES20.GL_NO_ERROR) throw new IllegalStateException("graphics ran out of memory");
            Bitmap result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            result.copyPixelsFromBuffer(out);
            return result;
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            GLES20.glDeleteFramebuffers(1, fb, 0);
            GLES20.glDeleteTextures(1, new int[]{target}, 0);
        }
    }

    /** Where the camera puts its frames. Each new frame is drawn to the screen and the recording. */
    Surface input(int w, int h) {
        return run(() -> {
            closeInput();
            in = new SurfaceTexture(camera);
            in.setDefaultBufferSize(w, h);
            in.setOnFrameAvailableListener(t -> {
                if (t != in) return;
                guard(() -> {
                    current(idle);
                    t.updateTexImage();
                    show(System.nanoTime()); // the clock the sound is recorded by
                });
            }, handler);
            failed = false;
            return inSurface = new Surface(in);
        });
    }

    private Window window(Surface s, int w, int h, int turn) {
        Window result = new Window();
        result.egl = EGL14.eglCreateWindowSurface(display, config, s, new int[]{EGL14.EGL_NONE}, 0);
        if (result.egl == null || result.egl == EGL14.EGL_NO_SURFACE) throw new IllegalStateException("no window " + EGL14.eglGetError());
        result.width = w;
        result.height = h;
        result.turn = turn;
        return result;
    }

    private void close(Window w) {
        if (w == null) return;
        current(idle);
        EGL14.eglDestroySurface(display, w.egl);
        if (w.own != null) w.own.release();
    }

    /** The screen: a TextureView's texture. */
    void output(SurfaceTexture target, int w, int h) {
        run(() -> {
            close(screen);
            screen = null;
            Surface s = new Surface(target);
            screen = window(s, w, h, 0);
            screen.own = s;
            return null;
        });
    }

    /** A video encoder's surface. turn is how the finished file will be rotated, so the date lands upright. */
    void record(Surface target, int w, int h, int turn) {
        run(() -> {
            close(file);
            file = null;
            file = window(target, w, h, turn);
            return null;
        });
    }

    private void closeInput() {
        if (inSurface != null) inSurface.release();
        if (in != null) in.release();
        inSurface = null;
        in = null;
    }

    void stopOutput() {
        run(() -> {
            close(screen);
            screen = null;
            return null;
        });
    }

    void stopRecording() {
        run(() -> {
            close(file);
            file = null;
            return null;
        });
    }

    /** A photo through this filter, at full size. */
    Bitmap photo(Bitmap picture, Looks chosen) {
        return run(() -> {
            int w = picture.getWidth(), h = picture.getHeight();
            current(idle);
            int source = texture(GLES20.GL_TEXTURE_2D);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, picture, 0);
            float[] same = new float[16];
            android.opengl.Matrix.setIdentityM(same, 0);
            try {
                return read(w, h, () -> paint(chosen, still, GLES20.GL_TEXTURE_2D, source, same, w, h, true, 0, WHOLE, NONE));
            } finally {
                GLES20.glDeleteTextures(1, new int[]{source}, 0);
            }
        });
    }

    void release() {
        run(() -> {
            closeInput();
            close(screen);
            close(file);
            screen = file = null;
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(display, idle);
            EGL14.eglDestroyContext(display, context);
            return null;
        });
        thread.quitSafely();
    }
}
