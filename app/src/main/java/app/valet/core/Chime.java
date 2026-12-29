package app.valet.core;

/** The outside chime: two soft falling bell notes. LeftOpen repeats it slowly. Made here so the peak level is known and never clips. */
public final class Chime {
    public static final int RATE = 48_000;
    private static final float[] NOTES = {783.99f, 659.26f};
    private static final float[] STARTS = {0.05f, 0.55f};
    /** Pitch as a multiple of the note, level, and how fast it fades. */
    private static final double[][] PARTIALS = {{1, 1, 3.2}, {2, 0.18, 6}, {3, 0.04, 9}};
    private static final double ATTACK_S = 0.012;
    static final float LENGTH_S = 1.5f;

    private Chime() {
    }

    public static float peak(int level) {
        return level <= 1 ? 0.25f : level == 2 ? 0.5f : 0.89f;
    }

    public static float[] samples(int level) {
        float[] x = new float[(int) (RATE * LENGTH_S)];
        for (int n = 0; n < NOTES.length; n++) {
            int from = (int) (STARTS[n] * RATE);
            for (int i = from; i < x.length; i++) {
                double t = (i - from) / (double) RATE;
                double attack = 0.5 - 0.5 * Math.cos(Math.PI * Math.min(1, t / ATTACK_S));
                for (double[] p : PARTIALS) {
                    x[i] += (float) (attack * p[1] * Math.exp(-p[2] * t) * Math.sin(2 * Math.PI * NOTES[n] * p[0] * t));
                }
            }
        }
        float max = 0f;
        for (float v : x) {
            max = Math.max(max, Math.abs(v));
        }
        int fade = RATE / 4;
        for (int i = 0; i < x.length; i++) {
            x[i] *= peak(level) / max * Math.min(1f, (x.length - 1 - i) / (float) fade);
        }
        return x;
    }
}
