package app.valet.core;

/**
 * Chooses between the Daily and Highway profiles by road speed, so the car settles itself into the right mode
 * without a tap. No Android, no side effects: {@link #want} is given the readings and the tunable thresholds and
 * returns the profile slot it wants, leaving the {@link Engine} to apply it through the usual calm-gated path.
 *
 * <p>Hysteresis keeps it from flip-flopping. Highway engages only once speed holds strictly above the up
 * threshold for {@link #UP_DWELL_MS}; Daily returns only once speed holds strictly below the down threshold for
 * {@link #DOWN_DWELL_MS}. Between the two thresholds the current band simply holds. Sitting exactly on a
 * threshold (a posted limit) therefore never switches — you have to genuinely cross it.</p>
 */
public final class Adaptive {
    /** Quick to commit when you reach open road. */
    public static final long UP_DWELL_MS = 5_000;
    /** Slower to relax, so a brief slow-down in traffic does not drop you out of Highway. */
    public static final long DOWN_DWELL_MS = 10_000;

    private static final double MPS_TO_KMH = 3.6;

    private final long upDwellMs;
    private final long downDwellMs;

    private boolean engaged;
    private boolean high;
    private long overSince = -1;
    private long underSince = -1;

    public Adaptive() {
        this(UP_DWELL_MS, DOWN_DWELL_MS);
    }

    public Adaptive(long upDwellMs, long downDwellMs) {
        this.upDwellMs = upDwellMs;
        this.downDwellMs = downDwellMs;
    }

    /** Forget the current band; the next driving reading fixes it afresh (used on resume and when not driving). */
    public void reset() {
        engaged = false;
        overSince = -1;
        underSince = -1;
    }

    /**
     * The profile slot wanted now: {@link Profiles#DAILY}, {@link Profiles#HIGHWAY}, or -1 for no opinion —
     * Adaptive off, overridden by a manual pick, not in Drive, or speed not readable.
     *
     * @param speedMps the car's speed in metres per second (the raw {@link Sig#SPEED} unit)
     * @param upKmh    engage Highway above this many km/h
     * @param downKmh  return to Daily below this many km/h
     */
    public int want(boolean on, boolean overridden, Integer gear, Float speedMps, int upKmh, int downKmh, long now) {
        if (!on || overridden || gear == null || gear != Sig.GEAR_D) {
            reset();
            return -1;
        }
        if (speedMps == null) {
            // Never switch on a missing reading: hold the current band and its timers.
            return engaged ? band() : -1;
        }
        double kmh = speedMps * MPS_TO_KMH;
        if (!engaged) {
            engaged = true;
            high = kmh > upKmh;
            overSince = -1;
            underSince = -1;
            return band();
        }
        if (!high) {
            underSince = -1;
            if (kmh > upKmh) {
                if (overSince < 0) {
                    overSince = now;
                }
                if (now - overSince >= upDwellMs) {
                    high = true;
                    overSince = -1;
                }
            } else {
                overSince = -1;
            }
        } else {
            overSince = -1;
            if (kmh < downKmh) {
                if (underSince < 0) {
                    underSince = now;
                }
                if (now - underSince >= downDwellMs) {
                    high = false;
                    underSince = -1;
                }
            } else {
                underSince = -1;
            }
        }
        return band();
    }

    private int band() {
        return high ? Profiles.HIGHWAY : Profiles.DAILY;
    }

    /** Whether a band has been fixed for the current stretch of driving. */
    public boolean engaged() {
        return engaged;
    }

    /** The current band, meaningful only while {@link #engaged()}. */
    public boolean high() {
        return high;
    }
}
