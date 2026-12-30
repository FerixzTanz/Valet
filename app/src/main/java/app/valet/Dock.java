package app.valet;

/** Where the floating button rests: against the nearer side, and always on screen. Pure maths, so it can be tested. */
final class Dock {
    static final int MARGIN_DP = 12;

    private Dock() {
    }

    /** Left-edge x for a button of this size, snapped to whichever side its centre is nearer, inset by margin. */
    static int snapX(int centreX, int size, int screenW, int margin) {
        int x = centreX >= screenW / 2 ? screenW - size - margin : margin;
        return clamp(x, 0, Math.max(0, screenW - size));
    }

    static boolean onRight(int leftX, int size, int screenW) {
        return leftX + size / 2 >= screenW / 2;
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(Math.max(lo, hi), v));
    }
}
