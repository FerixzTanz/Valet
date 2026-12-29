package app.valet.core;

/** The outside chime: two falling bell notes, twice. Made here so the peak level is known and never clips. */
public final class Chime {
    public static final int RATE = 48_000;
    private static final float[] NOTES = {1318.5f, 1046.5f, 1318.5f, 1046.5f};
    private static final float[] STARTS = {0.2f, 0.5f, 1.2f, 1.5f};
    private static final float LENGTH_S = 2.5f;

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
                double attack = Math.min(1, t / 0.005);
                double w = 2 * Math.PI * NOTES[n] * t;
                x[i] += (float) (attack * (Math.exp(-5 * t) * Math.sin(w) + 0.4 * Math.exp(-8 * t) * Math.sin(2 * w)));
            }
        }
        float max = 0f;
        for (float v : x) {
            max = Math.max(max, Math.abs(v));
        }
        int fade = RATE / 10;
        for (int i = 0; i < x.length; i++) {
            x[i] *= peak(level) / max * Math.min(1f, (x.length - 1 - i) / (float) fade);
        }
        return x;
    }
}
