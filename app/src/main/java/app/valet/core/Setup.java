package app.valet.core;

import java.util.Objects;

/**
 * What has been proven on this car, and what the driver switched on. A feature runs only when both are true.
 * Drive codes belong to one version of the car's software: after an update they have to be recorded again.
 */
public final class Setup {
    public enum Feature { PRESETS, SWITCH, SENTRY, ALERT, CLIMATE }

    /** The options the driver sets in the car's own menu so that Valet can record what the car calls them. */
    public enum Code {
        ECO(Target.DRIVE_MODE), COMFORT(Target.DRIVE_MODE), REGEN_LOW(Target.REGEN), REGEN_HIGH(Target.REGEN);

        public final Target target;

        Code(Target target) {
            this.target = target;
        }
    }

    public enum Check {
        PRESET_DAILY, PRESET_HIGHWAY, STEERING_TEST, SENTRY_TEST,
        /** The driver felt air in the back. The car's own answer was not enough: it only repeats the request. */
        CLIMATE_BLOWS, SOUND_INSIDE, SOUND_OUTSIDE, SOUND_LOCKED
    }

    public static final int DEFAULT_RADIUS = 300;
    public static final int MIN_RADIUS = 100;
    public static final int MAX_RADIUS = 1000;

    private final Store store;
    private final String carVersion;

    public Setup(Store store, String carVersion) {
        this.store = store;
        this.carVersion = carVersion == null || carVersion.trim().isEmpty() ? "unknown" : carVersion.trim();
    }

    public String carVersion() {
        return carVersion;
    }

    // ---------------------------------------------------------------- drive codes

    public boolean versionChanged() {
        String at = store.get("code.version");
        return at != null && !at.equals(carVersion);
    }

    public Integer code(Code c) {
        if (versionChanged()) {
            return null;
        }
        String v = store.get("code." + c);
        return v == null ? null : Integer.valueOf(v);
    }

    /** Stores what the car reports right now for an option. Returns null when fine, otherwise what is wrong. */
    public String record(Code c, Integer reading) {
        if (reading == null) {
            return "The car did not answer. Try again with the car on.";
        }
        if (!c.target.allows(reading)) {
            return "The car reports " + WriteJob.hex(reading) + ", which Valet does not know. Nothing was saved; "
                    + "please send the report.";
        }
        for (Code other : Code.values()) {
            if (other != c && other.target == c.target && Objects.equals(code(other), reading)) {
                return "This reads the same as " + label(other) + ". Check the choice in the car's menu, then try again.";
            }
        }
        if (versionChanged()) {
            for (Code old : Code.values()) {
                store.put("code." + old, null);
            }
        }
        if (!reading.equals(code(c))) {
            pass(Check.PRESET_DAILY, false);
            pass(Check.PRESET_HIGHWAY, false);
        }
        store.put("code.version", carVersion);
        store.put("code." + c, String.valueOf(reading));
        return null;
    }

    public void clearCodes() {
        for (Code c : Code.values()) {
            store.put("code." + c, null);
        }
        store.put("code.version", null);
        pass(Check.PRESET_DAILY, false);
        pass(Check.PRESET_HIGHWAY, false);
    }

    public static String label(Code c) {
        switch (c) {
            case ECO:
                return "Eco";
            case COMFORT:
                return "Comfort";
            case REGEN_LOW:
                return "regen Low";
            default:
                return "regen High";
        }
    }

    public boolean codesReady() {
        for (Code c : Code.values()) {
            if (code(c) == null) {
                return false;
            }
        }
        return true;
    }

    public Integer regenFor(Preset p) {
        return code(p == Preset.DAILY ? Code.REGEN_HIGH : Code.REGEN_LOW);
    }

    /** The job that sets a preset, or null when the codes are not recorded. Drive mode goes first. */
    public WriteJob job(Preset p, String name, Gate gate, long maxWaitMs) {
        if (!codesReady()) {
            return null;
        }
        WriteJob job = new WriteJob(name, gate, maxWaitMs)
                .step(Target.DRIVE_MODE, code(Code.ECO))
                .step(Target.REGEN, regenFor(p));
        Target steering = steering();
        return steering == null ? job : job.step(steering, steering.steering(p == Preset.HIGHWAY));
    }

    /** Which of the two steering settings worked on this car, or null until the test has passed on this software. */
    public Target steering() {
        String via = store.get("steering.via");
        return via != null && passed(Check.STEERING_TEST) && carVersion.equals(store.get("steering.version"))
                ? Target.valueOf(via) : null;
    }

    public void steeringWorks(Target via) {
        store.put("steering.via", via.name());
        store.put("steering.version", carVersion);
        pass(Check.STEERING_TEST, true);
    }

    /** Which preset the car is in now, or null for anything else. */
    public Preset current(CarState s) {
        if (!codesReady() || !Objects.equals(s.i(Sig.DRIVE_MODE), code(Code.ECO))) {
            return null;
        }
        Target steering = steering();
        for (Preset p : Preset.values()) {
            if (Objects.equals(s.i(Sig.REGEN), regenFor(p)) && (steering == null
                    || Objects.equals(s.i(steering.sig), steering.steering(p == Preset.HIGHWAY)))) {
                return p;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- checks

    public boolean passed(Check c) {
        return "1".equals(store.get("check." + c));
    }

    public void pass(Check c, boolean ok) {
        store.put("check." + c, ok ? "1" : null);
    }

    /** Remembers that a yes/no reading has shown this side at least once, so it is known to work. */
    public void learn(String what, Boolean value) {
        if (value == null) {
            return;
        }
        String key = "saw." + what + (value ? ".yes" : ".no");
        if (store.get(key) == null) {
            store.put(key, "1");
        }
    }

    public boolean saw(String what, boolean value) {
        return store.get("saw." + what + (value ? ".yes" : ".no")) != null;
    }

    public boolean proven(String what) {
        return saw(what, true) && saw(what, false);
    }

    public static final String REAR = "REAR_SEATS";

    // ---------------------------------------------------------------- home

    public boolean hasHome() {
        return store.get("home.lat") != null && store.get("home.lon") != null;
    }

    public void saveHome(double lat, double lon) {
        store.put("home.lat", String.valueOf(lat));
        store.put("home.lon", String.valueOf(lon));
    }

    public void forgetHome() {
        store.put("home.lat", null);
        store.put("home.lon", null);
    }

    public PositionTrack.Place place(PositionTrack track) {
        return hasHome() ? track.place(Double.parseDouble(store.get("home.lat")),
                Double.parseDouble(store.get("home.lon")), radius()) : PositionTrack.Place.UNCLEAR;
    }

    public int radius() {
        String v = store.get("home.radius");
        return v == null ? DEFAULT_RADIUS : Integer.parseInt(v);
    }

    public void setRadius(int metres) {
        store.put("home.radius", String.valueOf(Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, metres))));
    }

    // ---------------------------------------------------------------- left open: still unlocked

    public boolean unlockedReminder() {
        return store.get("unlocked.off") == null;
    }

    public void setUnlockedReminder(boolean on) {
        store.put("unlocked.off", on ? null : "1");
    }

    // ---------------------------------------------------------------- outside volume

    /** 1 soft, 2 medium, 3 loud. */
    public int chimeLevel() {
        String v = store.get("chime.level");
        return v == null ? 2 : Integer.parseInt(v);
    }

    public void setChimeLevel(int level) {
        store.put("chime.level", String.valueOf(Math.max(1, Math.min(3, level))));
    }

    // ---------------------------------------------------------------- features

    public boolean ready(Feature f) {
        switch (f) {
            case PRESETS:
                return codesReady() && passed(Check.PRESET_DAILY) && passed(Check.PRESET_HIGHWAY);
            case SWITCH:
                return ready(Feature.PRESETS) && passed(Check.SOUND_INSIDE);
            case SENTRY:
                return hasHome() && passed(Check.SENTRY_TEST);
            case ALERT:
                return proven(OpenItem.DRIVER_DOOR.name()) && passed(Check.SOUND_INSIDE) && passed(Check.SOUND_OUTSIDE);
            default:
                return proven(REAR) && passed(Check.CLIMATE_BLOWS);
        }
    }

    public boolean wanted(Feature f) {
        return "1".equals(store.get("on." + f));
    }

    /** Switching on is refused until the check has passed. */
    public boolean want(Feature f, boolean on) {
        if (on && !ready(f)) {
            return false;
        }
        store.put("on." + f, on ? "1" : null);
        return true;
    }

    public boolean active(Feature f) {
        return wanted(f) && ready(f);
    }
}
