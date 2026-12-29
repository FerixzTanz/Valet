package app.valet.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Finds an unknown setting: everything readable is noted with it off, on and off again.
 */
public final class SnapshotDiff {
    public static final int SHOTS = 3;

    private SnapshotDiff() {
    }

    /** Off, on, off again: what moved when it was switched on and came back. */
    public static List<String> switched(List<Map<String, Integer>> shots) {
        List<String> found = new ArrayList<>();
        for (Map.Entry<String, Integer> e : shots.get(0).entrySet()) {
            Integer on = shots.get(1).get(e.getKey());
            if (on != null && !on.equals(e.getValue()) && Objects.equals(e.getValue(), shots.get(2).get(e.getKey()))) {
                found.add(e.getKey() + ": " + WriteJob.hex(e.getValue()) + ", " + WriteJob.hex(on));
            }
        }
        return found;
    }
}
