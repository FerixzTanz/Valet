package app.valet.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The speed-based Daily/Highway switch: the pure decision logic, then the whole engine through a fake car. */
public class AdaptiveTest {
    private static final int UP = 95;
    private static final int DOWN = 80;
    // Clear of the thresholds in both directions (km/h = m/s * 3.6).
    private static final float TOWN = 10f;   // 36 km/h
    private static final float BAND = 24f;   // ~86 km/h, between down and up
    private static final float OPEN = 28f;   // ~101 km/h

    private static Adaptive fresh() {
        return new Adaptive(5_000, 10_000);
    }

    private static int want(Adaptive a, Float mps, long now) {
        return a.want(true, false, Sig.GEAR_D, mps, UP, DOWN, now);
    }

    @Test
    public void startsInWhicheverBandTheSpeedIsIn() {
        assertEquals("rolling start in town", Profiles.DAILY, want(fresh(), TOWN, 0));
        assertEquals("joined already fast", Profiles.HIGHWAY, want(fresh(), OPEN, 0));
    }

    @Test
    public void highwayNeedsSpeedHeldOverTheLimit() {
        Adaptive a = fresh();
        assertEquals(Profiles.DAILY, want(a, TOWN, 0));
        assertEquals("over, but only just now", Profiles.DAILY, want(a, OPEN, 1_000));
        assertEquals("a dip resets the clock", Profiles.DAILY, want(a, BAND, 2_000));
        assertEquals(Profiles.DAILY, want(a, OPEN, 3_000));
        assertEquals("still inside the dwell", Profiles.DAILY, want(a, OPEN, 7_999));
        assertEquals("held over the limit long enough", Profiles.HIGHWAY, want(a, OPEN, 8_000));
    }

    @Test
    public void dailyNeedsSpeedHeldUnderTheLimit() {
        Adaptive a = fresh();
        want(a, OPEN, 0);
        assertTrue(a.high());
        assertEquals("under, but only just now", Profiles.HIGHWAY, want(a, TOWN, 1_000));
        assertEquals("a surge resets the clock", Profiles.HIGHWAY, want(a, OPEN, 5_000));
        assertEquals(Profiles.HIGHWAY, want(a, TOWN, 6_000));
        assertEquals("still inside the longer dwell", Profiles.HIGHWAY, want(a, TOWN, 15_999));
        assertEquals("held under the limit long enough", Profiles.DAILY, want(a, TOWN, 16_000));
    }

    @Test
    public void theBandBetweenThresholdsHolds() {
        Adaptive low = fresh();
        want(low, TOWN, 0);
        assertEquals("86 km/h never pulls Daily up to Highway", Profiles.DAILY, want(low, BAND, 60_000));
        Adaptive high = fresh();
        want(high, OPEN, 0);
        assertEquals("86 km/h never drops Highway back to Daily", Profiles.HIGHWAY, want(high, BAND, 60_000));
    }

    @Test
    public void offOverriddenOrNotDrivingMeansNoOpinion() {
        Adaptive a = fresh();
        want(a, OPEN, 0);
        assertTrue(a.engaged());
        assertEquals("switched off", -1, a.want(false, false, Sig.GEAR_D, OPEN, UP, DOWN, 1_000));
        assertFalse("and it forgets its band", a.engaged());

        want(a, OPEN, 2_000);
        assertEquals("a manual pick overrides it", -1, a.want(true, true, Sig.GEAR_D, OPEN, UP, DOWN, 3_000));
        assertFalse(a.engaged());

        assertEquals("parked", -1, a.want(true, false, Sig.GEAR_P, 0f, UP, DOWN, 4_000));
    }

    @Test
    public void aMissingSpeedNeverSwitches() {
        Adaptive a = fresh();
        assertEquals("nothing to go on before any reading", -1,
                a.want(true, false, Sig.GEAR_D, null, UP, DOWN, 0));
        want(a, OPEN, 1_000);
        assertEquals("holds the band when the reading drops out", Profiles.HIGHWAY,
                a.want(true, false, Sig.GEAR_D, null, UP, DOWN, 30_000));
    }

    // ---------------------------------------------------------------- through the whole engine

    @Test
    public void engineSettlesIntoDailyThenHighwayThenDaily() {
        Fake f = new Fake();
        assertTrue(f.setup.want(Setup.Feature.ADAPTIVE, true));

        f.drive(TOWN);
        f.run(8);
        assertEquals("Daily at town speed", Profiles.DAILY, f.engine.currentIndex());

        f.drive(OPEN);
        f.run(2);
        assertEquals("not yet, still inside the dwell", Profiles.DAILY, f.engine.currentIndex());
        f.run(14);
        assertEquals("Highway once speed holds over the limit", Profiles.HIGHWAY, f.engine.currentIndex());

        f.drive(15f);
        f.run(16);
        assertEquals("Daily once speed holds below the limit", Profiles.DAILY, f.engine.currentIndex());
    }

    @Test
    public void aHandPickPausesAdaptiveUntilAuto() {
        Fake f = new Fake();
        assertTrue(f.setup.want(Setup.Feature.ADAPTIVE, true));
        assertTrue(f.setup.want(Setup.Feature.BUTTON, true));

        f.drive(OPEN);
        f.run(18);
        assertEquals(Profiles.HIGHWAY, f.engine.currentIndex());

        f.engine.apply(Profiles.DAILY, false);
        f.run(8);
        assertEquals("the hand-picked profile takes hold", Profiles.DAILY, f.engine.currentIndex());
        assertTrue(f.engine.adaptivePaused());
        f.run(14);
        assertEquals("and Adaptive stays paused for the drive", Profiles.DAILY, f.engine.currentIndex());

        f.engine.resumeAdaptive();
        assertFalse(f.engine.adaptivePaused());
        f.run(14);
        assertEquals("Auto hands speed control back", Profiles.HIGHWAY, f.engine.currentIndex());
    }

    @Test
    public void reseatingResumesAdaptiveNextDrive() {
        Fake f = new Fake();
        assertTrue(f.setup.want(Setup.Feature.ADAPTIVE, true));
        assertTrue(f.setup.want(Setup.Feature.BUTTON, true));

        f.drive(OPEN);
        f.run(18);
        f.engine.apply(Profiles.DAILY, false);
        f.run(8);
        assertTrue("paused by the hand pick", f.engine.adaptivePaused());

        // End the drive and get back in: the pause clears on its own.
        f.park();
        f.seat(false);
        f.run(8);
        f.seat(true);
        f.run(3);
        assertFalse("a fresh drive is no longer paused", f.engine.adaptivePaused());
        f.drive(OPEN);
        f.run(16);
        assertEquals("Adaptive is back in charge", Profiles.HIGHWAY, f.engine.currentIndex());
    }

    @Test
    public void aCarSideChangePausesAdaptiveUntilAuto() {
        Fake f = new Fake();
        assertTrue(f.setup.want(Setup.Feature.ADAPTIVE, true));

        f.drive(OPEN);
        f.run(18);
        assertEquals(Profiles.HIGHWAY, f.engine.currentIndex());
        f.writes.clear();

        // The driver reaches for the car's own control and picks a mode Valet has no profile for (Sport).
        f.raw.put(Sig.DRIVE_MODE, 0x22010103);
        f.run(4);
        assertEquals("no profile matches the hand-picked mode", -1, f.engine.currentIndex());

        assertTrue("a change on the car pauses Adaptive, like a pick in the app", f.engine.adaptivePaused());
        assertTrue("and Adaptive does not force its band back", f.writes.isEmpty());
        assertEquals("the driver's own mode stands", 0x22010103, f.raw.get(Sig.DRIVE_MODE));

        // It stays stood down for the rest of the drive, even as speed keeps changing.
        f.drive(15f);
        f.run(16);
        assertTrue(f.engine.adaptivePaused());
        assertTrue(f.writes.isEmpty());

        // Auto hands speed control back, and Adaptive takes charge again.
        f.engine.resumeAdaptive();
        assertFalse(f.engine.adaptivePaused());
        f.drive(OPEN);
        f.run(16);
        assertEquals("Adaptive is back in charge", Profiles.HIGHWAY, f.engine.currentIndex());
    }

    @Test
    public void aBlipInTheReadingDoesNotTripTheStandDown() {
        Fake f = new Fake();
        assertTrue(f.setup.want(Setup.Feature.ADAPTIVE, true));

        f.drive(OPEN);
        f.run(18);
        assertEquals(Profiles.HIGHWAY, f.engine.currentIndex());
        f.writes.clear();

        // A single unreadable tick, then the mode is back: shorter than the dwell, so it is not a hand change.
        f.raw.put(Sig.DRIVE_MODE, 0x22010103);
        f.run(1);
        f.raw.put(Sig.DRIVE_MODE, 0x22010101);
        f.run(4);
        assertFalse("a momentary blip must not stand Adaptive down", f.engine.adaptivePaused());
        assertEquals("still in charge at Highway", Profiles.HIGHWAY, f.engine.currentIndex());
    }
}
