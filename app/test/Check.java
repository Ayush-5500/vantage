package app.vantage;

import java.util.Arrays;

public class Check {
    static void same(Object want, Object got) {
        if (!want.equals(got)) throw new AssertionError("wanted " + want + ", got " + got);
    }

    static void near(float x, float y, float[] got) {
        if (Math.abs(got[0] - x) > 2e-3 || Math.abs(got[1] - y) > 2e-3) throw new AssertionError("wanted " + x + "," + y + ", got " + Arrays.toString(got));
    }

    public static void main(String[] args) {
        // Top right of the upright picture is the sensor's top left (sensor turned 90).
        same("[0.0, 0.0]", Arrays.toString(Maths.toSensor(1, 0, 90)));
        same("[1.0, 1.0]", Arrays.toString(Maths.toSensor(0, 1, 90)));
        same("[0.0, 0.0]", Arrays.toString(Maths.toSensor(0, 1, 270)));
        same("[1844, 1332, 409, 409]", Arrays.toString(Maths.region(new float[]{.5f, .5f}, 4096, 3072)));
        same("[0, 2663, 409, 409]", Arrays.toString(Maths.region(new float[]{0, 1}, 4096, 3072)));
        same(90, Maths.jpegRotation(90, 0));
        same(90, Maths.jpegRotation(90, 359));
        same(0, Maths.jpegRotation(90, 270));   // turned anticlockwise, home edge right
        same(180, Maths.jpegRotation(90, 90));
        same(0.6f, Maths.clamp(0.1f, 0.6f, 20));
        same(0, Maths.quarter(359));
        same(270, Maths.quarter(260));
        // Upright (screen turned 90) and back again.
        float[] p = Maths.turn(.2f, -.1f, 90), q = Maths.turn(p[0], p[1], 270);
        same("[0.2, -0.1]", Arrays.toString(q));
        same(352, Maths.round32(640 * 256f / 480));
        float[] still = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        near(.7f, .3f, Maths.follow(still, still, .7f, .3f, .4f, .5f));
        // Turning the phone right by the angle of a spot on the right puts that spot in the middle.
        double a = Math.atan(.5 * 2 * .4 / 2); // x = .75
        float[] right = {(float) Math.cos(a), 0, (float) -Math.sin(a), 0, 1, 0, (float) Math.sin(a), 0, (float) Math.cos(a)};
        near(.5f, .5f, Maths.follow(still, right, .75f, .5f, .4f, .5f));
        near(0, 0, Maths.level(0, 9.8f, 0));
        near(90, 0, Maths.level(9.8f, 0, 0));
        near(5, 5, Maths.level(.854f, 9.763f, 0));
        near(-95, -5, Maths.level(-9.763f, -.854f, 0));
        same(true, Maths.level(0, 1, 9.7f) == null);
        same(12, Looks.NAMES.length);
        same(12, Looks.SWATCH.length);
        for (int i = 0; i < 12; i++) new Looks(i, 1).values();
        same("[0.0, 1.0, 1.0, 1.0, 0.0, 0.0]", java.util.Arrays.toString(new Looks(10, 0).values()[0]));
        same(11, new Looks(-1, 1).index);
        same(0, new Looks(12, 1).index);
        same(true, new Looks(2, 1).stamped() && !new Looks(2, 0).stamped() && !new Looks(1, 1).stamped());
        // A centred box is just zoom; one off to the side is zoomed as far as it stays in view, then cut out.
        same("[2.0, 0.5, 0.5, 1.0]", Arrays.toString(Maths.frame(.5f, .5f, 2, 10)));
        same("[1.0, 0.75, 0.5, 0.5]", Arrays.toString(Maths.frame(.75f, .5f, 2, 10)));
        same("[1.25, 0.625, 0.5, 0.625]", Arrays.toString(Maths.frame(.6f, .5f, 2, 1.25f)));
        same(true, Maths.frame(.9f, .5f, 2, 10) == null);
        float[] stops = {0.6f, 1, 2};
        same(1f, Maths.snap(1.02f, stops));
        same(1.5f, Maths.snap(1.5f, stops));
        same(true, Maths.crossed(0.9f, 1f, stops) && Maths.crossed(2.2f, 1.9f, stops) && !Maths.crossed(1f, 1.5f, stops));
        same(true, Maths.dial(1, -100, 100, 0.6f, 20) > 2.7f && Maths.dial(1, 500, 100, 0.6f, 20) == 0.6f);
        // A box right of centre on the screen: held upright it is on the photo's right; turned 90 the bottom; 270 the top.
        same("[1536, 1024, 1536, 2048]", Arrays.toString(Maths.cut(.75f, .5f, .5f, 0, 3072, 4096)));
        same("[1024, 1536, 2048, 1536]", Arrays.toString(Maths.cut(.75f, .5f, .5f, 90, 4096, 3072)));
        same("[1024, 0, 2048, 1536]", Arrays.toString(Maths.cut(.75f, .5f, .5f, 270, 4096, 3072)));
        // Leaving a framed view (size 0.25) while zooming 1 to 3: what is seen (zoom / size) must only go one way.
        float[] framed = {.7f, .4f, .25f}, whole = {.5f, .5f, 1};
        near(.5f, .5f, Maths.blend(framed, whole, 1));
        float seen = 4;
        for (int i = 1; i <= 20; i++) {
            float next = (float) Math.pow(3, i / 20f) / Maths.blend(framed, whole, i / 20f)[2];
            same(true, next <= seen + 1e-4f);
            seen = next;
        }
        System.out.println("checks passed");
    }
}
