package app.valet.core;

/** What the left open alert watches. */
public enum OpenItem {
    DRIVER_WINDOW(Sig.DRIVER_WINDOW, Say.DRIVER_WINDOW_OPEN),
    PASSENGER_WINDOW(Sig.PASSENGER_WINDOW, Say.PASSENGER_WINDOW_OPEN),
    REAR_LEFT_WINDOW(Sig.REAR_LEFT_WINDOW, Say.REAR_LEFT_WINDOW_OPEN),
    REAR_RIGHT_WINDOW(Sig.REAR_RIGHT_WINDOW, Say.REAR_RIGHT_WINDOW_OPEN),
    TRUNK(Sig.TRUNK, Say.TRUNK_OPEN),
    FRUNK(Sig.FRUNK, Say.FRUNK_OPEN),
    CHARGE_PORT(Sig.CHARGE_PORT, Say.CHARGE_PORT_OPEN);

    /** A window resting a hair off its seal is not "left open". */
    static final float WINDOW_OPEN_PERCENT = 3f;

    public final Sig sig;
    public final Say say;

    OpenItem(Sig sig, Say say) {
        this.sig = sig;
        this.say = say;
    }

    /** True open, false closed, null unknown. */
    public Boolean open(CarState s) {
        Float v = s.f(sig);
        return v == null ? null : sig.isFloat() ? v >= WINDOW_OPEN_PERCENT : v == 1f;
    }
}
