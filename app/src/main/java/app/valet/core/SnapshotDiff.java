package app.valet.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Finds an unknown setting. The driver sets option 1, 2, 3 and 1 again, and everything readable is noted each time.
 * The setting is the one that differed each time and came back with option 1.
 */
public final class SnapshotDiff {
    public static final int SHOTS = 4;

    private SnapshotDiff() {
    }

    public static List<String> candidates(List<Map<String, Integer>> shots, boolean strict) {
        List<String> found = new ArrayList<>();
        if (shots.size() < SHOTS) {
            return found;
        }
        for (Map.Entry<String, Integer> e : shots.get(0).entrySet()) {
            Integer a = e.getValue();
            Integer b = shots.get(1).get(e.getKey());
            Integer c = shots.get(2).get(e.getKey());
            Integer d = shots.get(3).get(e.getKey());
            if (a == null || b == null || c == null || !Objects.equals(a, d)) {
                continue;
            }
            boolean allDiffer = !a.equals(b) && !b.equals(c) && !a.equals(c);
            boolean someDiffer = !a.equals(b) || !a.equals(c);
            if (strict ? allDiffer : someDiffer && !allDiffer) {
                found.add(e.getKey() + ": " + WriteJob.hex(a) + ", " + WriteJob.hex(b) + ", " + WriteJob.hex(c));
            }
        }
        return found;
    }
}
