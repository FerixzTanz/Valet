package app.valet.core;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A door or the trunk left open by a driver who walks away. It counts as forgotten once it has stood open a while with
 * no door, trunk or seat changing, so people getting out and unloading keep the alert quiet. Whether the car is locked
 * plays no part. Outside there is only a slow chime: strangers need not know more.
 */
final class LeftOpen {
    /** Open this long when the driver opens the door to leave: worth a word. Shorter is somebody getting out. */
    static final long SPEAK_AFTER_MS = 20_000;
    static final long SPEAK_AGAIN_MS = 30_000;
    /** The slow chime: this often, until it is closed, or for this long at most. */
    static final long APART_MS = 2_000;
    static final long RING_MS = 60_000;
    /** All closed this long after getting out: the driver has left, and whoever opens something later is another story. */
    static final long GONE_MS = 5 * 60_000;
    /** After a gap this long the car has slept and the moment has passed. */
    static final long STALE_MS = 30_000;
    private static final Sig[] SEATS = {Sig.DRIVER_SEAT, Sig.REAR_LEFT_SEAT, Sig.REAR_MIDDLE_SEAT, Sig.REAR_RIGHT_SEAT};
    private static final long SEATED_GRACE_MS = 3_000;
    private static final long AWAKE_MS = 30_000;

    private final Setup setup;
    private final Out out;

    private final Map<OpenItem, Boolean> last = new EnumMap<>(OpenItem.class);
    private final Map<OpenItem, Long> openedAt = new EnumMap<>(OpenItem.class);
    private final Map<Sig, Integer> seats = new EnumMap<>(Sig.class);
    /** Already chimed for since it was opened. */
    private final Set<OpenItem> told = EnumSet.noneOf(OpenItem.class);
    private long lastTick = Long.MIN_VALUE / 2;
    private long movedAt;
    private long seatedAt = Long.MIN_VALUE / 2;
    private long spokeAt = Long.MIN_VALUE / 2;
    private long awakeUntil;
    private boolean leaving;
    private long ringUntil = -1;
    private long nextChime;

    LeftOpen(Setup setup, Out out) {
        this.setup = setup;
        this.out = out;
    }

    void tick(CarState s, long now, boolean active) {
        boolean slept = now - lastTick > STALE_MS;
        lastTick = now;
        boolean doorOpened = watch(s, now);
        Boolean seated = s.driverSeated();
        if (Boolean.TRUE.equals(seated)) {
            seatedAt = now;
        }
        Integer gear = s.i(Sig.GEAR);
        if (!active || (gear != null && gear != Sig.GEAR_P) || slept) {
            reset();
            return;
        }
        if (doorOpened && now - seatedAt <= SEATED_GRACE_MS) {
            reset();
            leaving = true;
            told.clear();
            speak(s, now);
        }
        if (!leaving) {
            return;
        }
        if (Boolean.TRUE.equals(seated)) {
            if (Boolean.FALSE.equals(last.get(OpenItem.DRIVER_DOOR))) {
                reset();
            }
            return;
        }
        if (ringUntil >= 0) {
            ring(s, now);
        } else if (openedAt.isEmpty() && now - movedAt >= GONE_MS) {
            reset();
        } else if (seated != null) {
            forgotten(s, now);
        }
    }

    /** Follows every door, the trunk and the seats; true when the driver's door has just opened. */
    private boolean watch(CarState s, long now) {
        boolean doorOpened = false;
        for (Sig seat : SEATS) {
            Integer v = s.i(seat);
            Integer before = v == null ? null : seats.put(seat, v);
            if (before != null && !before.equals(v)) {
                movedAt = now;
            }
        }
        for (OpenItem item : OpenItem.values()) {
            Boolean open = item.open(s);
            if (open == null) {
                continue;
            }
            Boolean before = last.put(item, open);
            if (before != null && !before.equals(open)) {
                movedAt = now;
                doorOpened |= open && item == OpenItem.DRIVER_DOOR;
            }
            if (!open) {
                openedAt.remove(item);
                told.remove(item);
            } else if (!openedAt.containsKey(item)) {
                openedAt.put(item, now);
            }
        }
        return doorOpened;
    }

    private void speak(CarState s, long now) {
        List<Say> lines = new ArrayList<>();
        for (OpenItem item : open(s)) {
            if (item.say != null && now - openedAt.get(item) >= SPEAK_AFTER_MS) {
                lines.add(item.say);
            }
        }
        if (!lines.isEmpty() && now - spokeAt >= SPEAK_AGAIN_MS) {
            spokeAt = now;
            out.speak(lines);
            out.log("Told the driver: " + lines);
        }
    }

    private void startRinging(CarState s, long now, List<OpenItem> found) {
        told.addAll(found);
        ringUntil = now + RING_MS;
        nextChime = now;
        out.log("Chiming outside, left open: " + found);
        ring(s, now);
    }

    /** Goes on until what it rings for is closed. */
    private void ring(CarState s, long now) {
        boolean stillOpen = false;
        for (OpenItem item : told) {
            stillOpen |= Boolean.TRUE.equals(last.get(item));
        }
        if (!stillOpen || now >= ringUntil) {
            ringUntil = -1;
            out.log(stillOpen ? "Chime ended, still open: " + told : "Chime ended, closed");
            return;
        }
        awake(now);
        if (now >= nextChime) {
            nextChime = now + APART_MS;
            out.chimeOutside();
        }
    }

    /** Left standing open while nobody gets out and nothing else moves. */
    private void forgotten(CarState s, long now) {
        List<OpenItem> found = new ArrayList<>();
        for (OpenItem item : open(s)) {
            if (told.contains(item)) {
                continue;
            }
            if (now - Math.max(openedAt.get(item), movedAt) >= item.forgottenMs) {
                found.add(item);
            } else {
                awake(now);
            }
        }
        if (!found.isEmpty()) {
            startRinging(s, now, found);
        }
    }

    private void awake(long now) {
        if (now >= awakeUntil - AWAKE_MS / 3) {
            awakeUntil = now + AWAKE_MS;
            out.stayAwake(AWAKE_MS);
        }
    }

    private void reset() {
        leaving = false;
        ringUntil = -1;
    }

    /** Only things whose reading has been seen both open and closed on this car. */
    private List<OpenItem> open(CarState s) {
        List<OpenItem> list = new ArrayList<>();
        for (OpenItem item : OpenItem.values()) {
            if (setup.proven(item.name()) && Boolean.TRUE.equals(item.open(s))) {
                list.add(item);
            }
        }
        return list;
    }
}
