package app.valet.core;

/** One driving profile: a name and a choice of drive mode, regen and steering. Every code is confirmed on the car. */
public final class Profile {
    /** Drive modes Valet can set. */
    public enum Drive {
        ECO("Eco", 0x22010101), COMFORT("Comfort", 0x22010102);
        public final String label;
        public final int code;
        Drive(String label, int code) { this.label = label; this.code = code; }
    }

    /** Regen levels. */
    public enum Regen {
        NONE("None", 0), LOW("Low", 0x20020501), MEDIUM("Medium", 0x20020502), HIGH("High", 0x20020503);
        public final String label;
        public final int code;
        Regen(String label, int code) { this.label = label; this.code = code; }
    }

    /** Steering feel, through the setting proven on this car. */
    public enum Steer {
        COMFORT("Comfort", 0x20070803), STANDARD("Standard", 0x20070802), SPORT("Sport", 0x20070801);
        public final String label;
        public final int code;
        Steer(String label, int code) { this.label = label; this.code = code; }
    }

    public final String name;
    public final Drive drive;
    public final Regen regen;
    public final Steer steer;

    public Profile(String name, Drive drive, Regen regen, Steer steer) {
        this.name = name;
        this.drive = drive;
        this.regen = regen;
        this.steer = steer;
    }

    public Profile withName(String n) { return new Profile(n, drive, regen, steer); }
    public Profile withDrive(Drive d) { return new Profile(name, d, regen, steer); }
    public Profile withRegen(Regen r) { return new Profile(name, drive, r, steer); }
    public Profile withSteer(Steer st) { return new Profile(name, drive, regen, st); }

    public String summary() {
        return drive.label + ", regen " + regen.label + ", " + steer.label + " steering";
    }

    /** True if the car's live readings are exactly this profile. */
    public boolean matches(CarState s) {
        return eq(s.i(Sig.DRIVE_MODE), drive.code) && eq(s.i(Sig.REGEN), regen.code)
                && eq(s.i(Sig.STEERING_LEVEL), steer.code);
    }

    private static boolean eq(Integer a, int b) {
        return a != null && a == b;
    }

    public static <E extends Enum<E>> E next(E value, E[] all) {
        return all[(value.ordinal() + 1) % all.length];
    }
}
