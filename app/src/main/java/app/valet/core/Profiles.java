package app.valet.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Driving profiles kept on the device. The first two, Daily and Highway, are permanent: they are the low- and
 * high-speed anchors the Adaptive feature switches between, so they can never be removed or renamed, only their
 * recipes changed. On top of them the driver may add up to two of their own. Seeded with values confirmed on
 * software 2.3.
 */
public final class Profiles {
    /** Two permanent anchors plus up to two custom profiles. */
    public static final int MAX = 4;
    /** The permanent slots, kept first and in this order. */
    public static final int PERMANENT = 2;
    public static final int DAILY = 0;
    public static final int HIGHWAY = 1;

    private static final String[] PERMANENT_NAMES = {"Daily", "Highway"};

    private final Store store;

    public Profiles(Store store) {
        this.store = store;
        if (store.get("prof.count") == null) {
            set(0, new Profile("Daily", Profile.Drive.ECO, Profile.Regen.HIGH, Profile.Steer.COMFORT));
            set(1, new Profile("Highway", Profile.Drive.ECO, Profile.Regen.LOW, Profile.Steer.SPORT));
            store.put("prof.count", "2");
            store.put("prof.default", "0");
        }
    }

    /** The two permanent anchors always exist; the driver may add custom ones up to {@link #MAX}. */
    public int count() {
        return clamp(parse(store.get("prof.count"), PERMANENT), PERMANENT, MAX);
    }

    /** Daily and Highway cannot be removed or renamed. */
    public static boolean isPermanent(int i) {
        return i >= 0 && i < PERMANENT;
    }

    public List<Profile> list() {
        List<Profile> out = new ArrayList<>();
        for (int i = 0; i < count(); i++) {
            out.add(get(i));
        }
        return out;
    }

    public List<String> names() {
        List<String> out = new ArrayList<>();
        for (Profile p : list()) {
            out.add(p.name);
        }
        return out;
    }

    public Profile get(int i) {
        String b = "prof." + i + ".";
        return new Profile(
                isPermanent(i) ? PERMANENT_NAMES[i] : or(store.get(b + "name"), "Profile " + (i + 1)),
                pick(Profile.Drive.values(), store.get(b + "drive"), Profile.Drive.ECO),
                pick(Profile.Regen.values(), store.get(b + "regen"), Profile.Regen.HIGH),
                pick(Profile.Steer.values(), store.get(b + "steer"), Profile.Steer.COMFORT));
    }

    public void set(int i, Profile p) {
        String b = "prof." + i + ".";
        store.put(b + "name", p.name);
        store.put(b + "drive", p.drive.name());
        store.put(b + "regen", p.regen.name());
        store.put(b + "steer", p.steer.name());
    }

    public boolean add() {
        int n = count();
        if (n >= MAX) {
            return false;
        }
        set(n, new Profile("Profile " + (n + 1), Profile.Drive.ECO, Profile.Regen.HIGH, Profile.Steer.COMFORT));
        store.put("prof.count", String.valueOf(n + 1));
        return true;
    }

    public boolean remove(int i) {
        int n = count();
        if (isPermanent(i) || i >= n) {
            return false;
        }
        int def = defaultIndex();
        for (int j = i; j < n - 1; j++) {
            set(j, get(j + 1));
        }
        store.put("prof.count", String.valueOf(n - 1));
        store.put("prof.default", String.valueOf(def == i ? 0 : def > i ? def - 1 : def));
        return true;
    }

    public int defaultIndex() {
        return clamp(parse(store.get("prof.default"), 0), 0, count() - 1);
    }

    public void setDefault(int i) {
        if (i >= 0 && i < count()) {
            store.put("prof.default", String.valueOf(i));
        }
    }

    public Profile byDefault() {
        return get(defaultIndex());
    }

    /** Which profile the car is in now, or -1 for none. */
    public int currentIndex(CarState s) {
        for (int i = 0; i < count(); i++) {
            if (get(i).matches(s)) {
                return i;
            }
        }
        return -1;
    }

    private static int parse(String v, int d) {
        try {
            return v == null ? d : Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return d;
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(Math.max(lo, hi), v));
    }

    private static String or(String v, String d) {
        return v == null || v.isEmpty() ? d : v;
    }

    private static <E extends Enum<E>> E pick(E[] values, String name, E d) {
        if (name != null) {
            for (E e : values) {
                if (e.name().equals(name)) {
                    return e;
                }
            }
        }
        return d;
    }
}
