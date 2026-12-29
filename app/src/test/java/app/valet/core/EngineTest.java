package app.valet.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class EngineTest {
    private static final double LAT = 1.3000;
    private static final double LON = 103.8000;
    /** About 111 m per 0.001 degree. */
    private Fake f = new Fake().ready();

    private void sitDown() {
        f.run(6);
        f.seat(true);
        f.run(10);
    }

    // ------------------------------------------------------------ Daily

    @Test
    public void gettingInSetsDailyDriveModeFirst() {
        sitDown();
        assertEquals(Arrays.asList("DRIVE_MODE=22010101@P", "REGEN=20020503@P"), f.writes);
        assertTrue(f.said.isEmpty());
        assertEquals(Preset.DAILY, f.setup.current(f.engine.state));
    }

    @Test
    public void startingUpMayResetItAndDailyIsPutBackOnce() {
        sitDown();
        f.raw.put(Sig.REGEN, 0x20020502);
        f.raw.put(Sig.IGNITION, Sig.IGNITION_DRIVING);
        f.run(6);
        assertEquals(0x20020503, f.raw.get(Sig.REGEN));
        f.raw.put(Sig.REGEN, 0x20020502);
        f.run(20);
        assertEquals("the driver's own change stands", 0x20020502, f.raw.get(Sig.REGEN));
    }

    @Test
    public void nothingAutomaticIsEverWrittenOutOfPark() {
        f.run(6);
        f.seat(true);
        f.run(1);
        f.drive(5);
        f.run(30);
        assertTrue(f.writes.toString(), f.writes.isEmpty());
    }

    @Test
    public void parkingAtTheEndOfADriveDoesNotResetTheDriversChoice() {
        sitDown();
        f.drive(10);
        f.run(5);
        f.raw.put(Sig.REGEN, 0x20020502);
        f.engine.track.fix(LAT, LON, 5, false);
        f.park();
        f.run(20);
        assertEquals(0x20020502, f.raw.get(Sig.REGEN));
    }

    @Test
    public void highwayLastsForOneDrive() {
        sitDown();
        f.engine.choose(Preset.HIGHWAY, true);
        f.run(8);
        assertEquals(Preset.HIGHWAY, f.setup.current(f.engine.state));
        f.raw.put(Sig.IGNITION, Sig.IGNITION_DRIVING);
        f.run(8);
        assertEquals("becoming ready must not undo it", Preset.HIGHWAY, f.setup.current(f.engine.state));
        f.seat(false);
        f.run(10);
        f.seat(true);
        f.run(10);
        assertEquals(Preset.DAILY, f.setup.current(f.engine.state));
    }

    @Test
    public void aCarThatDoesNotFollowIsReportedNotAssumed() {
        f.obeys = false;
        f.run(6);
        f.seat(true);
        f.run(20);
        assertEquals("three tries, no more", 3, f.writes.size());
        assertEquals(Collections.singletonList(Say.DAILY_FAILED), f.said);
    }

    @Test
    public void unreadableSettingIsNeverWritten() {
        f.raw.put(Sig.DRIVE_MODE, 255);
        f.run(6);
        f.seat(true);
        f.run(30);
        assertTrue(f.writes.isEmpty());
        f.raw.put(Sig.DRIVE_MODE, 0x22010102);
        f.run(10);
        assertEquals("set as soon as the car answers", Preset.DAILY, f.setup.current(f.engine.state));
    }

    @Test
    public void newCarSoftwarePausesPresets() {
        f.setup = new Setup(f, "2.4");
        f.engine = new Engine(f.setup, f, f);
        sitDown();
        assertTrue(f.writes.isEmpty());
        assertFalse(f.setup.ready(Setup.Feature.PRESETS));
        assertFalse(f.setup.ready(Setup.Feature.SWITCH));
        assertTrue("the others do not depend on it", f.setup.active(Setup.Feature.SENTRY));
    }

    // ------------------------------------------------------------ switch while driving

    @Test
    public void switchWaitsForACalmMoment() {
        sitDown();
        f.writes.clear();
        f.drive(25);
        f.raw.put(Sig.BRAKE, 1);
        f.run(1);
        f.engine.toggle();
        f.run(3);
        assertTrue("not while braking", f.writes.isEmpty());
        f.raw.put(Sig.BRAKE, 0);
        f.raw.put(Sig.STEERING, 0.5f);
        f.run(3);
        assertTrue("not while turning", f.writes.isEmpty());
        f.raw.put(Sig.STEERING, 0.02f);
        f.raw.put(Sig.THROTTLE, 0f);
        f.run(3);
        assertTrue("not with the foot off the accelerator", f.writes.isEmpty());
        f.raw.put(Sig.THROTTLE, 12f);
        f.run(4);
        assertEquals(Collections.singletonList("REGEN=20020501@moving"), f.writes);
        assertTrue("success is not announced", f.said.isEmpty());
    }

    @Test
    public void switchGivesUpAndSaysSo() {
        sitDown();
        f.writes.clear();
        f.drive(25);
        f.raw.put(Sig.STEERING, 255f);
        f.run(1);
        f.engine.toggle();
        f.run(20);
        assertTrue("unknown is not calm", f.writes.isEmpty());
        assertEquals(Collections.singletonList(Say.NOT_CALM), f.said);
    }

    @Test
    public void appButtonsWriteNothingWhileMovingUnlessTheSwitchIsOn() {
        sitDown();
        f.writes.clear();
        f.setup.want(Setup.Feature.SWITCH, false);
        f.drive(25);
        f.run(1);
        f.engine.choose(Preset.HIGHWAY, false);
        f.run(5);
        assertTrue(f.writes.isEmpty());
    }

    // ------------------------------------------------------------ sentry

    private void arrive(double lat, double metresSince) {
        sitDown();
        f.drive(10);
        f.run(1);
        f.engine.track.fix(lat, LON, 5, false);
        f.run(metresSince / 10);
        f.park();
        f.run(10);
    }

    @Test
    public void sentryOnAwayFromHome() {
        arrive(LAT + 0.02, 50);
        assertEquals(1, f.raw.get(Sig.SENTRY));
    }

    @Test
    public void sentryLeftAloneAtHomeEvenAfterTheRampDown() {
        arrive(LAT + 0.001, 200);
        assertEquals(0, f.raw.get(Sig.SENTRY));
        assertTrue(f.log.toString(), f.log.contains("Parked at home, sentry left alone"));
    }

    @Test
    public void unclearPositionTurnsSentryOn() {
        arrive(LAT, 2000);
        assertEquals("too far since the last fix", 1, f.raw.get(Sig.SENTRY));
    }

    @Test
    public void turningSentryOffByHandStands() {
        arrive(LAT + 0.02, 50);
        f.raw.put(Sig.SENTRY, 0);
        f.run(60);
        assertEquals(0, f.raw.get(Sig.SENTRY));
    }

    @Test
    public void armedSentryCountsAsOnAndIsNotWritten() {
        f.raw.put(Sig.SENTRY, 2);
        sitDown();
        f.writes.clear();
        arrive(LAT + 0.02, 50);
        assertFalse(f.writes.toString(), f.writes.toString().contains("SENTRY"));
    }

    @Test
    public void sentryFailureIsSpoken() {
        sitDown();
        f.obeys = false;
        arrive(LAT + 0.02, 50);
        f.run(10);
        assertTrue(f.said.contains(Say.SENTRY_FAILED));
    }

    @Test
    public void noLogLineCarriesAPosition() {
        arrive(LAT + 0.02, 50);
        f.engine.saveHome();
        for (String line : f.log) {
            assertFalse(line, line.contains("103.") || line.contains("1.3"));
        }
    }

    // ------------------------------------------------------------ rear climate

    @Test
    public void rearClimateFollowsTheBackSeats() {
        sitDown();
        f.raw.put(Sig.IGNITION, Sig.IGNITION_DRIVING);
        f.rear(1, 2, 1);
        f.run(5);
        assertEquals("a bag in the middle counts", 1, f.raw.get(Sig.REAR_CLIMATE));
        f.rear(1, 1, 1);
        f.run(30);
        assertEquals("not at once", 1, f.raw.get(Sig.REAR_CLIMATE));
        f.run(40);
        assertEquals(0, f.raw.get(Sig.REAR_CLIMATE));
    }

    @Test
    public void rearClimateChangedByHandStaysUntilTheSeatsChange() {
        sitDown();
        f.raw.put(Sig.IGNITION, Sig.IGNITION_DRIVING);
        f.rear(2, 1, 1);
        f.run(5);
        f.raw.put(Sig.REAR_CLIMATE, 0);
        f.run(300);
        assertEquals(0, f.raw.get(Sig.REAR_CLIMATE));
    }

    @Test
    public void aChildSeatThatNeverMovesStillGetsClimateEachDrive() {
        f.rear(2, 1, 1);
        f.run(400);
        f.seat(true);
        f.run(10);
        assertEquals("the car is not on yet", 0, f.raw.get(Sig.REAR_CLIMATE));
        f.raw.put(Sig.IGNITION, Sig.IGNITION_ON);
        f.run(5);
        assertEquals(1, f.raw.get(Sig.REAR_CLIMATE));
    }

    // ------------------------------------------------------------ left open

    private void parkedInTheSeat() {
        sitDown();
        f.said.clear();
    }

    private void getOut() {
        f.raw.put(Sig.DRIVER_DOOR, 1);
        f.run(1);
        f.seat(false);
        f.run(3);
        f.raw.put(Sig.DRIVER_DOOR, 0);
        f.run(1);
    }

    @Test
    public void lockingWithADoorOpenChimesSlowly() {
        parkedInTheSeat();
        f.raw.put(Sig.REAR_LEFT_DOOR, 1);
        getOut();
        assertTrue("somebody getting out is not worth a word", f.said.isEmpty());
        f.run(10);
        assertEquals(0, f.chimes);
        f.raw.put(Sig.LOCK, 1);
        f.run(3);
        assertEquals(1, f.chimes);
        f.run(9);
        assertEquals("slow and steady", 4, f.chimes);
        f.run(300);
        assertEquals("not for ever", 20, f.chimes);
    }

    @Test
    public void aLockTheCarTakesBackStillChimes() {
        parkedInTheSeat();
        f.raw.put(Sig.PASSENGER_DOOR, 1);
        getOut();
        f.raw.put(Sig.LOCK, 1);
        f.run(0.6);
        f.raw.put(Sig.LOCK, 0);
        f.run(4);
        assertEquals(1, f.chimes);
        f.raw.put(Sig.PASSENGER_DOOR, 0);
        f.run(100);
        assertEquals("stops when closed", 1, f.chimes);
    }

    @Test
    public void aTrunkStillClosingWhenLockedIsFine() {
        parkedInTheSeat();
        f.raw.put(Sig.TRUNK, 1);
        getOut();
        f.raw.put(Sig.LOCK, 1);
        f.run(8);
        f.raw.put(Sig.TRUNK, 0);
        f.run(60);
        assertEquals(0, f.chimes);
        f.raw.put(Sig.LOCK, 0);
        f.raw.put(Sig.TRUNK, 1);
        f.run(300);
        assertEquals("fetching something later is not leaving", 0, f.chimes);
        f.raw.put(Sig.LOCK, 1);
        f.run(12);
        assertEquals("but locking always checks", 1, f.chimes);
    }

    @Test
    public void unloadingStaysQuietUntilNothingMoves() {
        parkedInTheSeat();
        f.raw.put(Sig.TRUNK, 1);
        getOut();
        for (int i = 0; i < 4; i++) {
            f.raw.put(Sig.REAR_RIGHT_DOOR, 1);
            f.run(15);
            f.raw.put(Sig.REAR_RIGHT_DOOR, 0);
            f.run(20);
        }
        assertEquals(0, f.chimes);
        f.run(42);
        assertEquals("forgotten", 1, f.chimes);
        f.run(300);
        assertEquals("not again", 20, f.chimes);
    }

    @Test
    public void anOwnDoorLeftOpenChimes() {
        parkedInTheSeat();
        f.raw.put(Sig.DRIVER_DOOR, 1);
        f.run(1);
        f.seat(false);
        f.run(7);
        assertEquals(0, f.chimes);
        f.run(5);
        assertEquals(2, f.chimes);
        f.seat(true);
        f.run(30);
        assertEquals("back in the seat", 2, f.chimes);
        assertTrue(f.said.isEmpty());
    }

    @Test
    public void passengersLeavingWithTheDriverStayUnflagged() {
        f.rear(2, 1, 1);
        parkedInTheSeat();
        f.raw.put(Sig.PASSENGER_DOOR, 1);
        f.run(2);
        getOut();
        f.raw.put(Sig.REAR_LEFT_DOOR, 1);
        f.run(8);
        f.raw.put(Sig.PASSENGER_DOOR, 0);
        f.run(15);
        f.rear(1, 1, 1);
        f.run(15);
        f.raw.put(Sig.REAR_LEFT_DOOR, 0);
        f.run(5);
        f.raw.put(Sig.LOCK, 1);
        f.run(120);
        assertTrue(f.said.isEmpty());
        assertEquals(0, f.chimes);
    }

    @Test
    public void aDoorThatDidNotLatchIsCaughtWithoutLocking() {
        parkedInTheSeat();
        f.raw.put(Sig.REAR_LEFT_DOOR, 1);
        getOut();
        f.run(17);
        assertEquals(0, f.chimes);
        f.run(3);
        assertEquals(1, f.chimes);
        f.raw.put(Sig.REAR_LEFT_DOOR, 0);
        f.run(60);
        assertEquals("closed after the first", 1, f.chimes);
    }

    @Test
    public void stillUnlockedAMinuteAfterEverybodyLeft() {
        parkedInTheSeat();
        getOut();
        f.run(55);
        assertEquals(0, f.chimes);
        f.run(300);
        assertEquals(2, f.chimes);
    }

    @Test
    public void noUnlockedReminderWhenItHasNoPlace() {
        for (int why = 0; why < 5; why++) {
            f = new Fake().ready();
            parkedInTheSeat();
            if (why == 0) {
                f.setup.forgetHome();
            } else if (why == 1) {
                f.setup.setUnlockedReminder(false);
            } else if (why == 2) {
                f.rear(1, 2, 1);
            } else if (why == 3) {
                f.engine.track.fix(1.3, 103.8, 5f, false);
            }
            getOut();
            if (why == 4) {
                f.raw.put(Sig.LOCK, 1);
                f.run(2);
                f.raw.put(Sig.LOCK, 0);
            }
            f.run(300);
            assertEquals("case " + why, 0, f.chimes);
        }
    }

    @Test
    public void theVoiceNamesWhatHasBeenOpenAWhile() {
        parkedInTheSeat();
        f.raw.put(Sig.TRUNK, 1);
        f.run(25);
        f.raw.put(Sig.REAR_LEFT_DOOR, 1);
        f.run(2);
        f.raw.put(Sig.DRIVER_DOOR, 1);
        f.run(1);
        assertEquals(Collections.singletonList(Say.TRUNK_OPEN), f.said);
        f.run(120);
        assertEquals("still in the seat", 0, f.chimes);
    }

    @Test
    public void silentWhenAllIsClosedOrClosedInTime() {
        parkedInTheSeat();
        f.raw.put(Sig.REAR_LEFT_DOOR, 1);
        getOut();
        f.run(5);
        f.raw.put(Sig.REAR_LEFT_DOOR, 0);
        f.run(2);
        f.raw.put(Sig.LOCK, 1);
        f.run(60);
        assertTrue(f.said.isEmpty());
        assertEquals(0, f.chimes);
    }

    @Test
    public void silentWhenGettingIn() {
        f.raw.put(Sig.TRUNK, 1);
        f.run(100);
        f.raw.put(Sig.DRIVER_DOOR, 1);
        f.run(2);
        f.seat(true);
        f.run(1);
        f.raw.put(Sig.DRIVER_DOOR, 0);
        f.run(100);
        assertFalse(f.said.contains(Say.TRUNK_OPEN));
        assertEquals(0, f.chimes);
    }

    @Test
    public void aChimeOverdueAfterSleepIsDropped() {
        parkedInTheSeat();
        f.raw.put(Sig.TRUNK, 1);
        getOut();
        f.now += 3_600_000;
        f.run(100);
        assertEquals(0, f.chimes);
    }

    @Test
    public void aReadingStuckOnOpenIsNotAnnounced() {
        f.prefs.remove("saw.REAR_LEFT_DOOR.no");
        f.engine.state.set(Sig.REAR_LEFT_DOOR, 1);
        f.raw.put(Sig.REAR_LEFT_DOOR, 1);
        parkedInTheSeat();
        f.run(25);
        getOut();
        f.raw.put(Sig.LOCK, 1);
        f.run(60);
        assertTrue(f.said.isEmpty());
        assertEquals(0, f.chimes);
    }

    // ------------------------------------------------------------ setup

    @Test
    public void nothingRunsBeforeItsCheck() {
        Fake raw = new Fake();
        for (Setup.Feature x : Setup.Feature.values()) {
            assertFalse(raw.setup.want(x, true));
            assertFalse(raw.setup.active(x));
        }
        raw.run(6);
        raw.seat(true);
        raw.run(10);
        raw.drive(10);
        raw.run(10);
        raw.park();
        raw.run(10);
        assertTrue(raw.writes.isEmpty());
        assertTrue(raw.said.isEmpty());
    }

    @Test
    public void recordingRefusesUnknownAndRepeatedCodes() {
        Fake n = new Fake();
        n.raw.put(Sig.DRIVE_MODE, 0x22010109);
        assertTrue(n.engine.record(Setup.Code.ECO).contains("does not know"));
        assertNull(n.setup.code(Setup.Code.ECO));
        n.raw.put(Sig.DRIVE_MODE, 0x22010101);
        assertNull(n.engine.record(Setup.Code.ECO));
        assertTrue(n.engine.record(Setup.Code.COMFORT).contains("same as Eco"));
        n.raw.put(Sig.REGEN, null);
        assertTrue(n.engine.record(Setup.Code.REGEN_LOW).contains("did not answer"));
    }

    @Test
    public void testsPutTheSettingBack() {
        Fake n = new Fake();
        n.run(1);
        n.engine.testSentry();
        n.run(10);
        assertEquals(Arrays.asList("SENTRY=1@P", "SENTRY=0@P"), n.writes);
        assertTrue(n.setup.passed(Setup.Check.SENTRY_TEST));
    }

    @Test
    public void lockTestChimesOnce() {
        Fake n = new Fake();
        n.run(1);
        n.engine.armLockTest(n.now);
        n.raw.put(Sig.LOCK, 1);
        n.run(20);
        assertEquals(1, n.chimes);
    }

    @Test
    public void steeringJoinsThePresetsOnlyAfterTheDriverConfirmed() {
        f.run(1);
        f.engine.testSteering();
        f.run(5);
        assertEquals(0x20070801, f.raw.get(Sig.STEERING_LEVEL));
        assertNull(f.setup.steering());
        f.engine.steeringSeen(true);
        f.run(5);
        assertEquals("put back", 0x20070802, f.raw.get(Sig.STEERING_LEVEL));
        assertEquals(Target.STEERING_LEVEL, f.setup.steering());
        f.engine.choose(Preset.HIGHWAY, true);
        f.run(8);
        assertEquals(0x20070801, f.raw.get(Sig.STEERING_LEVEL));
        assertEquals(Preset.HIGHWAY, f.setup.current(f.engine.state));
        f.engine.toggle();
        f.run(8);
        assertEquals(0x20070803, f.raw.get(Sig.STEERING_LEVEL));
        assertEquals(Preset.DAILY, f.setup.current(f.engine.state));
        assertNull("not after a car update", new Setup(f, "2.4").steering());
    }

    @Test
    public void steeringFallsBackToTheOtherSetting() {
        f.levelIgnored = true;
        f.run(1);
        f.engine.testSteering();
        f.run(10);
        f.engine.steeringSeen(true);
        assertEquals(Target.STEERING_FEEL, f.setup.steering());
    }

    @Test
    public void climateTestStaysOnLongEnoughToFeelAndNeedsTheDriversWord() {
        Fake n = new Fake();
        n.raw.put(Sig.IGNITION, Sig.IGNITION_ON);
        n.run(1);
        n.engine.testClimate(n.now);
        n.run(25);
        assertEquals(1, n.raw.get(Sig.REAR_CLIMATE));
        assertFalse(n.setup.passed(Setup.Check.CLIMATE_BLOWS));
        n.run(15);
        assertEquals(0, n.raw.get(Sig.REAR_CLIMATE));
        n.engine.climateFelt(true);
        assertTrue(n.setup.passed(Setup.Check.CLIMATE_BLOWS));
    }
}
