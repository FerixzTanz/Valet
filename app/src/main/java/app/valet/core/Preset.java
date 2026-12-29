package app.valet.core;

/** The two drive presets. The codes come from the setup check on the car, not from here. */
public enum Preset {
    /** Eco, regen High. */
    DAILY,
    /** Eco, regen Low. */
    HIGHWAY;

    public Preset other() {
        return this == DAILY ? HIGHWAY : DAILY;
    }
}
