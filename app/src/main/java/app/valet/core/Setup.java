package app.valet.core;

/**
 * What the driver has switched on, plus home and the outside volume. The drive values are baked in and known good for
 * one car software version; if the car reports a different version, the drive features pause until the driver confirms.
 */
public final class Setup {
    public enum Feature { DRIVE_ENTRY, BUTTON, SENTRY, ALERT, CLIMATE, ADAPTIVE }

    public static final int DEFAULT_RADIUS = 300;
    public static final int MIN_RADIUS = 100;
    public static final int MAX_RADIUS = 1000;

    /** Adaptive speed thresholds, in km/h. Up is where Highway engages; down is where Daily comes back. */
    public static final int ADAPT_UP_DEFAULT = 95;
    public static final int ADAPT_DOWN_DEFAULT = 80;
    public static final int ADAPT_UP_MIN = 50;
    public static final int ADAPT_UP_MAX = 130;
    public static final int ADAPT_DOWN_MIN = 20;
    /** Down is always kept at least this far below up, so the two can never cross. */
    public static final int ADAPT_GAP = 10;

    /** The back seats, for the rear-climate page. */
    public static final String REAR = "REAR_SEATS";

    private final Store store;
    private final String carVersion;

    public Setup(Store store, String carVersion) {
        this.store = store;
        this.carVersion = carVersion == null || carVersion.trim().isEmpty() ? "unknown" : carVersion.trim();
    }

    public String carVersion() {
        return carVersion;
    }

    // ---------------------------------------------------------------- car software version

    /** True while the car is on the software the baked-in drive values are known good for. */
    public boolean codesTrusted() {
        String known = store.get("car.version");
        if (known == null) {
            store.put("car.version", carVersion);
            return true;
        }
        return known.equals(carVersion);
    }

    public String trustedVersion() {
        String known = store.get("car.version");
        return known == null ? carVersion : known;
    }

    /** The driver has checked the drive settings still work after a software change. */
    public void trustThisVersion() {
        store.put("car.version", carVersion);
    }

    // ---------------------------------------------------------------- features

    public boolean ready(Feature f) {
        switch (f) {
            case DRIVE_ENTRY:
            case BUTTON:
            case ADAPTIVE:
                return codesTrusted();
            case SENTRY:
                return hasHome();
            default:
                return true;
        }
    }

    public boolean wanted(Feature f) {
        return "1".equals(store.get("on." + f));
    }

    /** Switching on is refused until the feature is ready. */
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

    // ---------------------------------------------------------------- adaptive thresholds

    /** Speed at or above which Highway engages, in km/h. */
    public int adaptiveUp() {
        return clamp(num("adapt.up", ADAPT_UP_DEFAULT), ADAPT_UP_MIN, ADAPT_UP_MAX);
    }

    /** Speed below which Daily comes back, in km/h; always at least {@link #ADAPT_GAP} under up. */
    public int adaptiveDown() {
        return clamp(num("adapt.down", ADAPT_DOWN_DEFAULT), ADAPT_DOWN_MIN, adaptiveUp() - ADAPT_GAP);
    }

    public void setAdaptiveUp(int kmh) {
        int up = clamp(kmh, ADAPT_UP_MIN, ADAPT_UP_MAX);
        store.put("adapt.up", String.valueOf(up));
        // Keep down valid against the new up.
        store.put("adapt.down", String.valueOf(clamp(num("adapt.down", ADAPT_DOWN_DEFAULT), ADAPT_DOWN_MIN, up - ADAPT_GAP)));
    }

    public void setAdaptiveDown(int kmh) {
        store.put("adapt.down", String.valueOf(clamp(kmh, ADAPT_DOWN_MIN, adaptiveUp() - ADAPT_GAP)));
    }

    private int num(String key, int def) {
        String v = store.get(key);
        if (v == null) {
            return def;
        }
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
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
}
