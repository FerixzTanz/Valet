package app.valet.core;

/**
 * Where the car was last known to be, and how far it has driven since. Covered car parks have no reception, so
 * the last good fix before the entrance has to do; it is trusted only while the car has not gone far since.
 * Held in memory only.
 */
public final class PositionTrack {
    public enum Place { HOME, AWAY, UNCLEAR }

    static final float GOOD_ACCURACY_M = 50f;
    static final double MIN_TRUST_M = 600;
    /** So many fixes in a row that disagree with the distance driven, and the new place is believed. */
    static final int JUMPS_TO_BELIEVE = 10;
    static final long BLIND_LIMIT_MS = 10_000;

    private boolean has;
    private double lat;
    private double lon;
    private double sinceFix;
    private long blindMs;
    private int jumps;
    private long lastMove = -1;

    /** Adds the distance driven since the last call. */
    public void move(CarState s, long now) {
        long dt = lastMove < 0 ? 0 : now - lastMove;
        lastMove = now;
        if (dt <= 0 || s.parked()) {
            return;
        }
        Float speed = s.f(Sig.SPEED);
        if (speed == null || dt > 5000) {
            blindMs += dt;
        } else {
            sinceFix += speed * dt / 1000.0;
        }
    }

    /** Takes a fix. In P a fix is ignored once there is one: a parked car's position drifts indoors. */
    public void fix(double newLat, double newLon, float accuracy, boolean parked) {
        if (!(accuracy > 0f) || accuracy > GOOD_ACCURACY_M || (parked && has)) {
            return;
        }
        if (has && blindMs < BLIND_LIMIT_MS
                && metres(lat, lon, newLat, newLon) > sinceFix * 1.2 + 2 * GOOD_ACCURACY_M
                && ++jumps < JUMPS_TO_BELIEVE) {
            return;
        }
        has = true;
        lat = newLat;
        lon = newLon;
        sinceFix = 0;
        blindMs = 0;
        jumps = 0;
    }

    public boolean trusted(double radius) {
        return has && blindMs < BLIND_LIMIT_MS && sinceFix <= Math.max(MIN_TRUST_M, 2 * radius);
    }

    public Place place(double homeLat, double homeLon, double radius) {
        if (!trusted(radius)) {
            return Place.UNCLEAR;
        }
        return metres(lat, lon, homeLat, homeLon) <= radius ? Place.HOME : Place.AWAY;
    }

    /** {lat, lon} for saving home, or null if the position is not good enough. */
    public double[] current() {
        return trusted(0) ? new double[] {lat, lon} : null;
    }

    static double metres(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double a = Math.pow(Math.sin((p2 - p1) / 2), 2)
                + Math.cos(p1) * Math.cos(p2) * Math.pow(Math.sin(Math.toRadians(lon2 - lon1) / 2), 2);
        return 2 * 6_371_000 * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
