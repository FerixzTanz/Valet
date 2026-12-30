package app.valet;

/** Where the profile chips sit around the floating button, and which one a finger has slid to. Pure maths. */
final class Fan {
    private Fan() {
    }

    /** Offset (dx, dy) from the button centre for each chip: a short column towards the screen. */
    static int[][] offsets(int count, boolean dockedRight, int reach) {
        int inward = dockedRight ? -reach : reach;
        switch (Math.max(1, Math.min(3, count))) {
            case 1:
                return new int[][] {{inward, 0}};
            case 2:
                return new int[][] {{inward, -reach}, {inward, reach}};
            default:
                return new int[][] {{inward, -reach}, {inward, 0}, {inward, reach}};
        }
    }

    /** The chip the finger is over, or -1 (including when it rests on the button). Same space for every point. */
    static int pick(int cx, int cy, int fx, int fy, int count, boolean dockedRight, int reach, int hit) {
        int[][] off = offsets(count, dockedRight, reach);
        int best = -1;
        long bestD = (long) hit * hit;
        for (int i = 0; i < off.length; i++) {
            long dx = fx - (cx + off[i][0]);
            long dy = fy - (cy + off[i][1]);
            long d = dx * dx + dy * dy;
            if (d <= bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }
}
