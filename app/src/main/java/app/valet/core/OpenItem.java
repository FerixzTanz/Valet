package app.valet.core;

/** What the left open alert watches. */
public enum OpenItem {
    /** Never spoken: the driver is the one opening it. */
    DRIVER_DOOR(Sig.DRIVER_DOOR, null, 15_000, 1_500),
    PASSENGER_DOOR(Sig.PASSENGER_DOOR, Say.PASSENGER_DOOR_OPEN, 20_000, 1_500),
    REAR_LEFT_DOOR(Sig.REAR_LEFT_DOOR, Say.REAR_LEFT_DOOR_OPEN, 20_000, 1_500),
    REAR_RIGHT_DOOR(Sig.REAR_RIGHT_DOOR, Say.REAR_RIGHT_DOOR_OPEN, 20_000, 1_500),
    TRUNK(Sig.TRUNK, Say.TRUNK_OPEN, 60_000, 10_000);

    public final Sig sig;
    /** Spoken inside, or null. */
    public final Say say;
    /** Standing open this long with nothing moving means forgotten. */
    final long forgottenMs;
    /** Time to finish closing after the car is locked. */
    final long afterLockMs;

    OpenItem(Sig sig, Say say, long forgottenMs, long afterLockMs) {
        this.sig = sig;
        this.say = say;
        this.forgottenMs = forgottenMs;
        this.afterLockMs = afterLockMs;
    }

    /** True open, false closed, null unknown. */
    public Boolean open(CarState s) {
        Integer v = s.i(sig);
        return v == null ? null : v == 1;
    }
}
