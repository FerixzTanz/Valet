package app.valet.core;

/** A yes/no reading that counts only once it has lasted. Unknown readings change nothing. */
public final class Steady {
    private final long trueAfterMs;
    private final long falseAfterMs;
    private Boolean steady;
    private Boolean pending;
    private long since;

    public Steady(long trueAfterMs, long falseAfterMs) {
        this.trueAfterMs = trueAfterMs;
        this.falseAfterMs = falseAfterMs;
    }

    /** Returns true if the steady value changed with this reading (also from unknown to known). */
    public boolean update(Boolean raw, long now) {
        if (raw == null) {
            return false;
        }
        if (raw.equals(steady)) {
            pending = null;
            return false;
        }
        if (!raw.equals(pending)) {
            pending = raw;
            since = now;
        }
        if (now - since < (raw ? trueAfterMs : falseAfterMs)) {
            return false;
        }
        steady = raw;
        pending = null;
        return true;
    }

    public Boolean get() {
        return steady;
    }
}
