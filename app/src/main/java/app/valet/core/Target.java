package app.valet.core;

/**
 * The only things Valet can change in the car, and the only values it may send.
 * {@link app.valet.car.CarLink} refuses everything that {@link #allows} does not list.
 */
public enum Target {
    DRIVE_MODE(Sig.DRIVE_MODE, 0x22010101, 0x22010102, 0x22010103),
    REGEN(Sig.REGEN, 0, 0x20020501, 0x20020502, 0x20020503),
    /** Sport, Standard, Comfort. */
    STEERING_LEVEL(Sig.STEERING_LEVEL, 0x20070801, 0x20070802, 0x20070803),
    /** Comfort, Standard, Sport. */
    STEERING_FEEL(Sig.STEERING_FEEL, 0x22030901, 0x22030902, 0x22030903),
    SENTRY(Sig.SENTRY, 0, 1),
    REAR_CLIMATE(Sig.REAR_CLIMATE, 0, 1);

    public final Sig sig;
    private final int[] allowed;

    Target(Sig sig, int... allowed) {
        this.sig = sig;
        this.allowed = allowed;
    }

    public boolean allows(int value) {
        for (int a : allowed) {
            if (a == value) {
                return true;
            }
        }
        return false;
    }

    /** The number for a steering choice; only for the two steering targets. */
    public int steering(boolean sport) {
        if (this == STEERING_LEVEL) {
            return sport ? 0x20070801 : 0x20070803;
        }
        if (this == STEERING_FEEL) {
            return sport ? 0x22030903 : 0x22030901;
        }
        throw new IllegalStateException(name());
    }

    /** Whether a reading means the wanted value is in place. An armed or alarming sentry is on. */
    public boolean matches(Integer reading, int wanted) {
        if (reading == null) {
            return false;
        }
        if (this == SENTRY) {
            return (reading != 0) == (wanted != 0);
        }
        return reading == wanted;
    }
}
