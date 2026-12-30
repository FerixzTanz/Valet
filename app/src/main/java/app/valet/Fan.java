package app.valet;

/**
 * Where the profile chips sit around the floating button, and which one a finger has slid to. An arc that always opens
 * towards the middle of the screen, with every chip kept on screen, so it works wherever the button is docked. Pure maths.
 */
final class Fan {
    private Fan() {
    }

    /** Chip centres for n profiles (1..3), on an arc from the button towards the screen's interior. */
    static int[][] points(int cx, int cy, int screenW, int screenH, int n,
            int reach, int halfW, int halfH, int margin) {
        n = Math.max(1, Math.min(3, n));
        double axis = Math.atan2(screenH / 2.0 - cy, screenW / 2.0 - cx);
        double spread = Math.toRadians(n == 1 ? 0 : n == 2 ? 64 : 108);
        int[][] out = new int[n][2];
        for (int i = 0; i < n; i++) {
            double t = n == 1 ? 0 : i / (double) (n - 1) - 0.5;
            double a = axis + t * spread;
            int x = (int) Math.round(cx + reach * Math.cos(a));
            int y = (int) Math.round(cy + reach * Math.sin(a));
            out[i][0] = clamp(x, halfW + margin, screenW - halfW - margin);
            out[i][1] = clamp(y, halfH + margin, screenH - halfH - margin);
        }
        return out;
    }

    /** The chip the finger is over, or -1 (including when it rests on the button, within dead). */
    static int pick(int[][] points, int cx, int cy, int fx, int fy, int hit, int dead) {
        if (dist2(fx, fy, cx, cy) < (long) dead * dead) {
            return -1;
        }
        int best = -1;
        long bestD = (long) hit * hit;
        for (int i = 0; i < points.length; i++) {
            long d = dist2(fx, fy, points[i][0], points[i][1]);
            if (d <= bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private static long dist2(int ax, int ay, int bx, int by) {
        long dx = ax - bx;
        long dy = ay - by;
        return dx * dx + dy * dy;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(Math.max(lo, hi), v));
    }
}
