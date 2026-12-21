package app.vantage;

/** The camera sums, kept apart from Android so test/Check.java can run them on the PC. */
final class Maths {
    /** A tap on the upright preview (0..1) to the same spot on the sideways sensor (0..1). */
    static float[] toSensor(float x, float y, int sensorOrientation) {
        return sensorOrientation == 270 ? new float[]{1 - y, x} : new float[]{y, 1 - x};
    }

    /** Focus square around a sensor point: left, top, width, height, kept inside the sensor. */
    static int[] region(float[] at, int width, int height) {
        int side = width / 10;
        int left = Math.max(0, Math.min(width - side, Math.round(at[0] * width) - side / 2));
        int top = Math.max(0, Math.min(height - side, Math.round(at[1] * height) - side / 2));
        return new int[]{left, top, side, side};
    }

    /** How far the photo must be turned so it is upright, from the way the phone is held. */
    static int jpegRotation(int sensorOrientation, int phoneDegrees) {
        return (sensorOrientation + (phoneDegrees + 45) / 90 * 90) % 360;
    }

    /** How the phone is held, to the nearest quarter turn: 0, 90, 180 or 270. */
    static int quarter(int phoneDegrees) {
        return (phoneDegrees + 45) / 90 * 90 % 360;
    }

    /** An offset from the middle of the screen, turned clockwise by 0, 90, 180 or 270 degrees. */
    static float[] turn(float x, float y, int degrees) {
        switch (degrees % 360) {
            case 90: return new float[]{-y, x};
            case 180: return new float[]{-x, -y};
            case 270: return new float[]{y, -x};
            default: return new float[]{x, y};
        }
    }

    static int round32(float v) {
        return Math.max(32, Math.round(v / 32) * 32);
    }

    /**
     * Where a spot of scenery is now. It was at (x, y) (0..1) on the screen when the phone was held as in
     * "then"; "now" is how it is held now (Android rotation matrices). tanW and tanH are half the view, as tangents.
     */
    static float[] follow(float[] then, float[] now, float x, float y, float tanW, float tanH) {
        float[] seen = {(x - 0.5f) * 2 * tanW, (0.5f - y) * 2 * tanH, -1}; // the camera looks along -z
        float[] world = new float[3], here = new float[3];
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) world[r] += then[r * 3 + c] * seen[c];
        for (int c = 0; c < 3; c++) for (int r = 0; r < 3; r++) here[c] += now[r * 3 + c] * world[r];
        float depth = Math.max(0.05f, -here[2]);
        return new float[]{0.5f + here[0] / depth / (2 * tanW), 0.5f - here[1] / depth / (2 * tanH)};
    }

    /**
     * For the level line, from the gravity sensor: {how far the phone is rolled anticlockwise from
     * upright, how far that is off the nearest quarter turn}, in degrees. Null when the camera points
     * steeply up or down, where "level" means nothing.
     */
    static float[] level(float gx, float gy, float gz) {
        if (Math.abs(gz) > 8.5f) return null;
        float roll = (float) Math.toDegrees(Math.atan2(gx, gy));
        return new float[]{roll, roll - 90 * Math.round(roll / 90)};
    }

    /**
     * How to get a suggested box without turning the phone: zoom in as far as keeps the box in view, then
     * show only the box. The box is centred at (cx, cy) on the screen (0..1) and is 1/k of its width and height.
     * Returns {zoom times this, centre x, centre y, size} of the piece to keep, or null if the box has left the view.
     */
    static float[] frame(float cx, float cy, float k, float mostZoom) {
        float dx = cx - 0.5f, dy = cy - 0.5f, size = 1 / k;
        float reach = Math.max(Math.abs(dx), Math.abs(dy)) + size / 2;
        if (reach > 0.52f) return null;
        float more = clamp(0.5f / reach, 1, Math.max(1, mostZoom));
        float side = Math.min(1, size * more);
        return new float[]{more, clamp(0.5f + dx * more, side / 2, 1 - side / 2), clamp(0.5f + dy * more, side / 2, 1 - side / 2), side};
    }

    /**
     * The pixels to keep from the upright photo for a piece shown on the screen (centre cx, cy and size, 0..1).
     * turn is how the phone was held (quarter), the same convention Suggest uses. Returns x, y, width, height.
     */
    static int[] cut(float cx, float cy, float side, int turn, int width, int height) {
        float[] off = turn(cx - 0.5f, cy - 0.5f, turn);
        int w = Math.round(width * side), h = Math.round(height * side);
        int x = (int) clamp((0.5f + off[0]) * width - w / 2f, 0, width - w);
        int y = (int) clamp((0.5f + off[1]) * height - h / 2f, 0, height - h);
        return new int[]{x, y, w, h};
    }

    /** The zoom after dragging the dial this far from where it started; dragging left zooms in. */
    static float dial(float start, float dragged, float perStep, float low, float high) {
        return clamp((float) (start * Math.exp(-dragged / perStep)), low, high);
    }

    /** The dial catches lightly on the named zooms. */
    static float snap(float zoom, float[] stops) {
        for (float s : stops) if (Math.abs(Math.log(zoom / s)) < 0.03) return s;
        return zoom;
    }

    /** Whether going from one zoom to another reaches or passes a named one. */
    static boolean crossed(float from, float to, float[] stops) {
        for (float s : stops) if (from < s && to >= s || from > s && to <= s) return true;
        return false;
    }

    /**
     * Part way (t, 0..1) from one framing {centre x, centre y, size} to another. The size changes by equal ratios,
     * like the zoom, so what is seen only ever moves one way when both change together.
     */
    static float[] blend(float[] from, float[] to, float t) {
        return new float[]{from[0] + (to[0] - from[0]) * t, from[1] + (to[1] - from[1]) * t, (float) (from[2] * Math.pow(to[2] / from[2], t))};
    }

    static float clamp(float v, float low, float high) {
        return Math.max(low, Math.min(high, v));
    }
}
