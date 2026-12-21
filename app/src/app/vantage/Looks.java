package app.vantage;

/** The 12 filters and their numbers. Plain Java, checked by test/Check.java. */
final class Looks {
    static final String[] NAMES = {"Natural", "Crisp", "Old Reel", "Golden Sun", "Summer Print", "Slide", "Cinema", "Instant", "Sepia", "Silver", "Noir", "Night Film"};
    /** Round swatch colours: top, bottom. */
    static final int[][] SWATCH = {{0xFF8FD3F4, 0xFF4C9A4C}, {0xFF2BB8FF, 0xFF19A34A}, {0xFF9DBB8A, 0xFF3F6B52}, {0xFFFFD27A, 0xFFEE6C1F},
            {0xFFF6CFA0, 0xFFC9805C}, {0xFF1565D8, 0xFF0F7A3A}, {0xFF12808C, 0xFFE58A45}, {0xFFF2EAD8, 0xFFA9BCB4},
            {0xFFC9A77C, 0xFF6B4A2B}, {0xFFE8E8E8, 0xFF7D7D7D}, {0xFF8A8A8A, 0xFF000000}, {0xFF4A5AA8, 0xFF0D1230}};
    // sepia, saturation, contrast, brightness, hue (degrees), grey, tint colour, blend (0 none, 1 soft light, 2 multiply),
    // tint strength, dark corners, grain, date stamp
    private static final float[][] TABLE = {
            {0, 1, 1, 1, 0, 0, 0x000000, 0, 0, 0, 0, 0},
            {0, 1.2f, 1.14f, 1.02f, 0, 0, 0x000000, 0, 0, 0, 0, 0},
            {.25f, .8f, .92f, 1.04f, 15, 0, 0x2f7a52, 1, .75f, .45f, .35f, 1},
            {.35f, 1.35f, 1.04f, 1.06f, -12, 0, 0xff9a2e, 1, .8f, .3f, .1f, 0},
            {.22f, 1.12f, .9f, 1.08f, -6, 0, 0xffcf8a, 2, .3f, .25f, .3f, 1},
            {0, 1.55f, 1.25f, .95f, 0, 0, 0x123a7a, 1, .3f, .35f, .12f, 0},
            {.3f, 1.15f, 1.1f, .98f, -8, 0, 0x0e7c86, 1, .8f, .45f, .2f, 0},
            {.18f, .9f, .82f, 1.14f, 0, 0, 0xf3e6c8, 1, .6f, .2f, .2f, 0},
            {.95f, .8f, .95f, 1.02f, 0, 0, 0x000000, 0, 0, .55f, .45f, 0},
            {0, 1, .98f, 1.06f, 0, 1, 0x000000, 0, 0, .2f, .3f, 0},
            {0, 1, 1.6f, .92f, 0, 1, 0x000000, 0, 0, .6f, .4f, 0},
            {0, .9f, 1.12f, .86f, 0, 0, 0x2b3f8f, 1, .85f, .55f, .55f, 0}};

    final int index;
    final float strength; // 0..1

    Looks(int index, float strength) {
        this.index = Math.floorMod(index, NAMES.length);
        this.strength = strength;
    }

    String name() { return NAMES[index]; }

    boolean plain() { return index == 0 || strength <= 0; }

    static volatile boolean dates = true; // the "Date on old-style filters" setting

    boolean stamped() { return dates && TABLE[index][11] > 0 && strength > 0; }

    /** {sepia, saturation, contrast, brightness, hue, grey}, {red, green, blue, blend}, {tint, corners, grain}. */
    float[][] values() {
        float[] t = TABLE[index], natural = TABLE[0];
        float[] tone = new float[6];
        for (int i = 0; i < 6; i++) tone[i] = natural[i] + (t[i] - natural[i]) * strength;
        int rgb = (int) t[6];
        return new float[][]{tone,
                {(rgb >> 16) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f, t[7]},
                {t[8] * strength, t[9] * strength, t[10] * strength}};
    }
}
