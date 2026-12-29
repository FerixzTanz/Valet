package app.valet.core;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * A door or the trunk forgotten by a driver who is leaving. Locking is a sure sign of leaving, so it is checked soon
 * after. Without locking, something counts as forgotten once it has stood open a while with no door or trunk moving:
 * people getting out and unloading keep the alert quiet. This car does not lock with a door open, so that is the check
 * that catches a door which did not latch. Outside there is only a slow chime: strangers need not know more.
 */
final class LeftOpen {
    /** Open this long when the driver opens the door to leave: worth a word. Shorter is somebody getting out. */
    static final long SPEAK_AFTER_MS = 20_000;
    static final long SPEAK_AGAIN_MS = 30_000;
    /** The slow chime: this often, until it is closed, or for this long at most. */
    static final long APART_MS = 3_000;
    static final long RING_MS = 60_000;
    /** All closed, everybody out, and still not locked. */
    static final long UNLOCKED_MS = 60_000;
    static final int UNLOCKED_CHIMES = 2;
    static final long LOCK_WATCH_MS = 20_000;
    /** After a gap this long the car has slept and the moment has passed. */
    static final long STALE_MS = 30_000;
    private static final Sig[] SEATS = {Sig.DRIVER_SEAT, Sig.REAR_LEFT_SEAT, Sig.REAR_MIDDLE_SEAT, Sig.REAR_RIGHT_SEAT};
    private static final long SEATED_GRACE_MS = 3_000;
    private static final long AWAKE_MS = 30_000;

    private final Setup setup;
    private final Out out;
    private final BooleanSupplier notHome;

    private final Map<OpenItem, Boolean> last = new EnumMap<>(OpenItem.class);
    private final Map<OpenItem, Long> openedAt = new EnumMap<>(OpenItem.class);
    private final Map<Sig, Integer> seats = new EnumMap<>(Sig.class);
    /** Already chimed for since it was opened. */
    private final Set<OpenItem> told = EnumSet.noneOf(OpenItem.class);
    private Boolean locked;
    private long lastTick = Long.MIN_VALUE / 2;
    private long movedAt;
    private long seatedAt = Long.MIN_VALUE / 2;
    private long spokeAt = Long.MIN_VALUE / 2;
    private long awakeUntil;
    private boolean leaving;
    /** Locked since the driver got out: from here on only locking counts, not somebody fetching something. */
    private boolean left;
    private long lockedAt = -1;
    private long ringUntil = -1;
    private long nextChime;
    private boolean wasLocked;
    private int unlockedChimes;

    LeftOpen(Setup setup, Out out, BooleanSupplier notHome) {
        this.notHome = notHome;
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
        Integer l = s.i(Sig.LOCK);
        boolean justLocked = l != null && l == 1 && Boolean.FALSE.equals(locked);
        if (l != null) {
            locked = l == 1;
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
        wasLocked |= justLocked;
        if (justLocked && setup.passed(Setup.Check.SOUND_LOCKED)) {
            left = true;
            lockedAt = now;
            awake(now);
        }
        if (ringUntil >= 0) {
            ring(s, now);
        } else if (lockedAt >= 0) {
            afterLocking(s, now);
        } else if (!left && seated != null) {
            forgotten(s, now);
            stillUnlocked(s, now);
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

    /** The trunk first gets time to finish closing, since many people lock while it still moves. */
    private void afterLocking(CarState s, long now) {
        List<OpenItem> found = new ArrayList<>();
        for (OpenItem item : open(s)) {
            if (now - lockedAt >= item.afterLockMs) {
                found.add(item);
            }
        }
        if (!found.isEmpty()) {
            lockedAt = -1;
            startRinging(s, now, found, "after locking");
        } else if (now - lockedAt >= LOCK_WATCH_MS) {
            lockedAt = -1;
        }
    }

    private void startRinging(CarState s, long now, List<OpenItem> found, String why) {
        told.addAll(found);
        ringUntil = now + RING_MS;
        nextChime = now;
        out.log("Chiming outside, " + why + ": " + found);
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

    /** Forgotten to lock, or a door that did not latch while the car believes it is closed. */
    private void stillUnlocked(CarState s, long now) {
        if (wasLocked || unlockedChimes >= UNLOCKED_CHIMES || !setup.unlockedReminder() || !open(s).isEmpty()
                || !Boolean.FALSE.equals(locked) || !Boolean.FALSE.equals(s.rearOccupied()) || !notHome.getAsBoolean()) {
            return;
        }
        awake(now);
        if (now - movedAt >= UNLOCKED_MS + unlockedChimes * APART_MS) {
            if (unlockedChimes++ == 0) {
                out.log("Chimed outside, still unlocked");
            }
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
            startRinging(s, now, found, "left open");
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
        left = false;
        lockedAt = -1;
        ringUntil = -1;
        wasLocked = false;
        unlockedChimes = 0;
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
