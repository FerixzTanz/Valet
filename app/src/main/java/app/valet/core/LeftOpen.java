package app.valet.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Something left open. The driver hears what it is while still in the seat; once out with the door closed, the
 * outside speaker chimes, and once more when the car is locked. No words outside: strangers need not know.
 */
final class LeftOpen {
    static final long SPEAK_AGAIN_MS = 30_000;
    static final long CHIME_AFTER_MS = 4_000;
    static final long LOCK_CHIME_MS = 1_500;
    static final long APART_MS = 3_000;
    /** A chime this late is about a moment that has passed, for instance because the car slept. */
    static final long STALE_MS = 30_000;
    private static final long SEATED_GRACE_MS = 3_000;

    private final Setup setup;
    private final Out out;

    private Boolean door;
    private Boolean locked;
    private long seatedAt = Long.MIN_VALUE / 2;
    private long spokeAt = Long.MIN_VALUE / 2;
    private boolean leaving;
    private boolean closedChimeDone;
    private boolean lockChimeDone;
    private long chimeAt = -1;
    private long lockChimeAt = -1;

    LeftOpen(Setup setup, Out out) {
        this.setup = setup;
        this.out = out;
    }

    void tick(CarState s, long now, boolean active) {
        Boolean seated = s.driverSeated();
        if (Boolean.TRUE.equals(seated)) {
            seatedAt = now;
        }
        Integer d = s.i(Sig.DRIVER_DOOR);
        Boolean doorNow = d == null ? null : d == 1;
        boolean opened = Boolean.TRUE.equals(doorNow) && Boolean.FALSE.equals(door);
        if (doorNow != null) {
            door = doorNow;
        }
        Integer l = s.i(Sig.LOCK);
        boolean justLocked = l != null && l == 1 && Boolean.FALSE.equals(locked);
        if (l != null) {
            locked = l == 1;
        }
        Integer gear = s.i(Sig.GEAR);
        boolean stopped = gear == null || gear == Sig.GEAR_P;
        if (!active || !stopped) {
            reset();
            return;
        }

        if (opened && now - seatedAt <= SEATED_GRACE_MS) {
            leaving = true;
            closedChimeDone = false;
            lockChimeDone = false;
            List<Say> lines = open(s);
            if (!lines.isEmpty() && now - spokeAt >= SPEAK_AGAIN_MS) {
                spokeAt = now;
                out.speak(lines);
                out.log("Told the driver: " + lines);
            }
        }
        if (!leaving) {
            return;
        }
        if (Boolean.TRUE.equals(seated) && Boolean.FALSE.equals(door)) {
            reset();
            return;
        }
        boolean outAndClosed = Boolean.FALSE.equals(seated) && Boolean.FALSE.equals(door);
        if (!outAndClosed) {
            chimeAt = -1;
        } else if (!closedChimeDone && chimeAt < 0 && !open(s).isEmpty()) {
            chimeAt = now + CHIME_AFTER_MS;
            out.stayAwake(20_000);
        }
        if (justLocked && !lockChimeDone && setup.passed(Setup.Check.SOUND_LOCKED)) {
            lockChimeAt = Math.max(now + LOCK_CHIME_MS, chimeAt < 0 ? 0 : chimeAt + APART_MS);
            out.stayAwake(20_000);
        }
        if (chimeAt >= 0 && now >= chimeAt) {
            closedChimeDone = true;
            chime(s, now - chimeAt, "after closing the door");
            chimeAt = -1;
        }
        if (lockChimeAt >= 0 && now >= lockChimeAt) {
            lockChimeDone = true;
            chime(s, now - lockChimeAt, "after locking");
            lockChimeAt = -1;
        }
    }

    private void chime(CarState s, long late, String when) {
        List<Say> open = open(s);
        if (!open.isEmpty() && late < STALE_MS) {
            out.chimeOutside();
            out.log("Chimed outside " + when + ": " + open);
        }
    }

    private void reset() {
        leaving = false;
        chimeAt = -1;
        lockChimeAt = -1;
    }

    /** Only things whose reading has been seen both open and closed on this car. */
    private List<Say> open(CarState s) {
        List<Say> list = new ArrayList<>();
        for (OpenItem item : OpenItem.values()) {
            if (setup.proven(item.name()) && Boolean.TRUE.equals(item.open(s))) {
                list.add(item.say);
            }
        }
        return list;
    }
}
