package app.valet.core;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * All of Valet's decisions. One thread, no Android: the service feeds it readings and time, it answers through
 * {@link CarPort} and {@link Out}. Times are elapsed real time, which keeps counting while the head unit sleeps.
 */
public final class Engine {
    static final long SEAT_IN_MS = 2_000;
    static final long SEAT_OUT_MS = 5_000;
    static final long REAR_IN_MS = 3_000;
    static final long REAR_OUT_MS = 60_000;
    static final long PARK_SETTLE_MS = 2_000;
    static final long DAILY_WAIT_MS = 120_000;
    static final long CALM_WAIT_MS = 15_000;
    static final long PARKED_WAIT_MS = 20_000;
    static final long CLIMATE_READY_MS = 5 * 60_000;
    static final long CLIMATE_TEST_MS = 30_000;
    static final long LOCK_TEST_MS = 10 * 60_000;

    private static final class Queued {
        final WriteJob job;
        final Consumer<WriteJob.Status> done;

        Queued(WriteJob job, Consumer<WriteJob.Status> done) {
            this.job = job;
            this.done = done;
        }
    }

    public final CarState state = new CarState();
    public final PositionTrack track = new PositionTrack();
    private final Setup setup;
    private final CarPort car;
    private final Out out;
    private final LeftOpen leftOpen;
    private final Deque<Queued> queue = new ArrayDeque<>();
    /** The last result of each setup test, for the setup page. */
    private final Map<Setup.Check, String> results = new ConcurrentHashMap<>();

    private final Steady driver = new Steady(SEAT_IN_MS, SEAT_OUT_MS);
    private final Steady rear = new Steady(REAR_IN_MS, REAR_OUT_MS);

    private boolean dailyPending;
    private boolean dailyChecked;
    private boolean presetChosen;
    private Integer lastGear;
    private long parkedAt = -1;
    private Boolean climateWanted;
    private long climateSince;
    private long climateDue;
    private long climateOffAt = -1;
    private long lastTick;
    private long lockTestUntil = -1;
    private long lockChimeAt = -1;
    private Boolean locked;

    public Engine(Setup setup, CarPort car, Out out) {
        this.setup = setup;
        this.car = car;
        this.out = out;
        this.leftOpen = new LeftOpen(setup, out);
    }

    // ---------------------------------------------------------------- the clock

    public void tick(long now) {
        lastTick = now;
        learn();
        track.move(state, now);
        visit(now);
        parking(now);
        rearClimate(now);
        leftOpen.tick(state, now, setup.active(Setup.Feature.ALERT));
        lockTest(now);
        endClimateTest(now);
        run(now);
    }

    private void run(long now) {
        Queued q = queue.peek();
        if (q == null) {
            return;
        }
        WriteJob.Status status = q.job.tick(now, car, state);
        if (status == WriteJob.Status.RUNNING) {
            return;
        }
        queue.poll();
        out.log(q.job.name + ": " + status + (q.job.detail().isEmpty() ? " (already set)" : " (" + q.job.detail() + ")"));
        q.done.accept(status);
    }

    private void enqueue(WriteJob job, Consumer<WriteJob.Status> done) {
        queue.add(new Queued(job, done));
    }

    public boolean busy() {
        return !queue.isEmpty();
    }

    /** Every reading seen both ways is proven to work; the setup page and the alert rely on it. */
    private void learn() {
        for (OpenItem item : OpenItem.values()) {
            setup.learn(item.name(), item.open(state));
        }
        Integer door = state.i(Sig.DRIVER_DOOR);
        setup.learn(Setup.DOOR, door == null ? null : door == 1);
        setup.learn(Setup.REAR, state.rearOccupied());
    }

    // ---------------------------------------------------------------- getting in: Daily

    private void visit(long now) {
        if (driver.update(state.driverSeated(), now)) {
            if (Boolean.TRUE.equals(driver.get())) {
                dailyPending = true;
                dailyChecked = false;
                presetChosen = false;
                climateWanted = rear.get();
                climateSince = now;
                // Someone may still be about to get in, so an empty back is acted on a minute later.
                climateDue = Boolean.FALSE.equals(climateWanted) ? now + REAR_OUT_MS : now;
            } else {
                dailyPending = false;
            }
        }
        Integer gear = state.i(Sig.GEAR);
        if (gear != null && gear != Sig.GEAR_P) {
            // The drive has begun: nothing automatic until the driver next gets in.
            dailyPending = false;
            dailyChecked = true;
        }
        if (!setup.active(Setup.Feature.PRESETS) || presetChosen) {
            return;
        }
        // Once on getting in, and once more when the car becomes ready to drive, in case starting up reset it.
        boolean ready = state.is(Sig.IGNITION, Sig.IGNITION_DRIVING);
        boolean again = ready && !dailyPending && !dailyChecked && Boolean.TRUE.equals(driver.get());
        if ((dailyPending || again) && state.parked() && !busy()) {
            dailyPending = false;
            if (ready) {
                dailyChecked = true;
            }
            enqueue(setup.job(Preset.DAILY, "Daily on getting in", Gate.PARKED, DAILY_WAIT_MS), status -> {
                if (status != WriteJob.Status.DONE && Boolean.TRUE.equals(driver.get())) {
                    out.speak(Collections.singletonList(Say.DAILY_FAILED));
                }
            });
        }
    }

    // ---------------------------------------------------------------- the driver's choice

    /** The floating button, or a preset button in the app. Speaks only when it did not work. */
    public void choose(Preset p, boolean speak) {
        if (!setup.ready(Setup.Feature.PRESETS) || busy()) {
            return;
        }
        // While moving, only through the switch the driver turned on.
        Gate gate = setup.active(Setup.Feature.SWITCH) ? Gate.CALM : Gate.PARKED;
        presetChosen = true;
        enqueue(setup.job(p, p + " chosen", gate, CALM_WAIT_MS), status -> {
            if (!speak || status == WriteJob.Status.DONE) {
                return;
            }
            boolean daily = p == Preset.DAILY;
            out.speak(Collections.singletonList(status == WriteJob.Status.BLOCKED ? Say.NOT_CALM
                    : daily ? Say.DAILY_FAILED : Say.HIGHWAY_FAILED));
        });
    }

    public void toggle() {
        choose(setup.current(state) == Preset.HIGHWAY ? Preset.DAILY : Preset.HIGHWAY, true);
    }

    // ---------------------------------------------------------------- parking: sentry

    private void parking(long now) {
        Integer gear = state.i(Sig.GEAR);
        if (gear == null) {
            return;
        }
        if (gear == Sig.GEAR_P && lastGear != null && lastGear != Sig.GEAR_P) {
            parkedAt = now;
        } else if (gear != Sig.GEAR_P) {
            parkedAt = -1;
        }
        lastGear = gear;
        if (parkedAt < 0 || now - parkedAt < PARK_SETTLE_MS) {
            return;
        }
        parkedAt = -1;
        if (!setup.active(Setup.Feature.SENTRY)) {
            return;
        }
        PositionTrack.Place place = setup.place(track);
        if (place == PositionTrack.Place.HOME) {
            out.log("Parked at home, sentry left alone");
            return;
        }
        enqueue(new WriteJob(place == PositionTrack.Place.AWAY ? "Sentry on, parked away"
                : "Sentry on, position unclear", Gate.PARKED, PARKED_WAIT_MS).step(Target.SENTRY, 1), status -> {
            if (status == WriteJob.Status.FAILED) {
                out.speak(Collections.singletonList(Say.SENTRY_FAILED));
            }
        });
    }

    // ---------------------------------------------------------------- rear climate

    /** Acts when the back fills or empties, and once per drive; in between, the driver's own changes stand. */
    private void rearClimate(long now) {
        if (rear.update(state.rearOccupied(), now)) {
            climateWanted = rear.get();
            climateSince = now;
            climateDue = now;
        }
        if (climateWanted == null) {
            return;
        }
        if (!setup.active(Setup.Feature.CLIMATE) || now - climateSince > CLIMATE_READY_MS) {
            climateWanted = null;
            return;
        }
        if (now < climateDue) {
            return;
        }
        if (Gate.CAR_ON.check(Target.REAR_CLIMATE, state) != Gate.Verdict.GO) {
            return;
        }
        int value = climateWanted ? 1 : 0;
        climateWanted = null;
        enqueue(new WriteJob(value == 1 ? "Rear climate on" : "Rear climate off", Gate.CAR_ON, PARKED_WAIT_MS)
                .step(Target.REAR_CLIMATE, value), status -> { });
    }

    // ---------------------------------------------------------------- setup

    /** Records what the car reports now. Returns null when saved, otherwise what is wrong. */
    public String record(Setup.Code c) {
        state.refresh(car, c.target.sig);
        // Shown undecoded values too: an unknown number is exactly what the report has to carry.
        Object raw = car.read(c.target.sig);
        String problem = setup.record(c, raw instanceof Number ? ((Number) raw).intValue() : null);
        out.log("Recorded " + c + " = " + (raw instanceof Number ? WriteJob.hex(((Number) raw).intValue()) : raw)
                + (problem == null ? "" : ": not accepted"));
        return problem;
    }

    public String result(Setup.Check c) {
        return results.get(c);
    }

    public void testPreset(Preset p) {
        Setup.Check check = p == Preset.DAILY ? Setup.Check.PRESET_DAILY : Setup.Check.PRESET_HIGHWAY;
        WriteJob job = setup.job(p, "Test " + p, Gate.PARKED, PARKED_WAIT_MS);
        if (job == null || busy()) {
            return;
        }
        presetChosen = true;
        test(check, job, false);
    }

    // ---- steering: which of the two settings works, judged by the car's menu

    private Target steeringVia;
    private Integer steeringWas;
    private boolean steeringSport;

    /** Sets the other end of the range, so there is something to see. */
    public void testSteering() {
        if (busy()) {
            return;
        }
        state.refresh(car, Sig.STEERING_LEVEL, Sig.STEERING_FEEL);
        Integer level = state.i(Sig.STEERING_LEVEL);
        steeringSport = level == null || level != Target.STEERING_LEVEL.steering(true);
        trySteering(Target.STEERING_LEVEL, Target.STEERING_FEEL);
    }

    private void trySteering(Target via, Target next) {
        Setup.Check check = Setup.Check.STEERING_TEST;
        state.refresh(car, via.sig);
        steeringVia = null;
        steeringWas = state.i(via.sig);
        results.put(check, "Testing…");
        enqueue(new WriteJob("Test " + via, Gate.PARKED, PARKED_WAIT_MS).step(via, via.steering(steeringSport)), status -> {
            Target twin = via == Target.STEERING_LEVEL ? Target.STEERING_FEEL : Target.STEERING_LEVEL;
            state.refresh(car, twin.sig);
            boolean both = twin.matches(state.i(twin.sig), twin.steering(steeringSport));
            if (status == WriteJob.Status.DONE && (both || next == null)) {
                steeringVia = via;
                results.put(check, "Does the car's menu show " + (steeringSport ? "Sport" : "Comfort") + " steering?");
            } else if (status != WriteJob.Status.BLOCKED && next != null) {
                trySteering(next, null);
            } else {
                results.put(check, status == WriteJob.Status.BLOCKED ? "Not run: the car must be in P."
                        : "The car did not follow.");
            }
        });
    }

    public boolean steeringAsked() {
        return steeringVia != null;
    }

    /** The driver's answer; the steering then goes back to what it was. */
    public void steeringSeen(boolean yes) {
        Target via = steeringVia;
        if (via == null) {
            return;
        }
        steeringVia = null;
        if (yes) {
            setup.steeringWorks(via);
            results.put(Setup.Check.STEERING_TEST, "Passed");
        } else {
            setup.pass(Setup.Check.STEERING_TEST, false);
            results.put(Setup.Check.STEERING_TEST, "Not working. Please send the report.");
        }
        out.log("Steering via " + via + ": menu " + (yes ? "agreed" : "did not agree"));
        if (steeringWas != null) {
            enqueue(new WriteJob("Steering put back", Gate.PARKED, PARKED_WAIT_MS).step(via, steeringWas), status -> { });
        }
    }

    // ---- rear climate: long enough to feel

    /** Leaves the rear climate on until the driver has answered, or for half a minute. */
    public void testClimate(long now) {
        Setup.Check check = Setup.Check.CLIMATE_BLOWS;
        if (busy()) {
            return;
        }
        state.refresh(car, Sig.REAR_CLIMATE);
        Integer on = state.i(Sig.REAR_CLIMATE);
        if (on == null) {
            results.put(check, "The car did not answer. Try again with the car on.");
            return;
        }
        if (on == 1 && climateOffAt < 0) {
            results.put(check, "The car says it is already on. Turn it off in the car's own menu, then test again.");
            return;
        }
        results.put(check, "Switching on…");
        enqueue(new WriteJob("Test rear climate on", Gate.PARKED, PARKED_WAIT_MS).step(Target.REAR_CLIMATE, 1), status -> {
            if (status == WriteJob.Status.DONE) {
                climateOffAt = lastTick + CLIMATE_TEST_MS;
                results.put(check, "On for 30 seconds. Is air coming out in the back, and does the car's climate page show it on?");
            } else {
                results.put(check, status == WriteJob.Status.BLOCKED ? "Not run: the car must be in P." : "The car did not follow.");
            }
        });
    }

    public void climateFelt(boolean yes) {
        setup.pass(Setup.Check.CLIMATE_BLOWS, yes);
        results.put(Setup.Check.CLIMATE_BLOWS, yes ? "Passed" : "Not working. Do the recording below, then send the report.");
        out.log("Rear climate test: " + (yes ? "air felt" : "no air"));
        if (climateOffAt >= 0) {
            climateOffAt = lastTick;
        }
    }

    private void endClimateTest(long now) {
        if (climateOffAt >= 0 && now >= climateOffAt && !busy()) {
            climateOffAt = -1;
            enqueue(new WriteJob("Test rear climate off", Gate.CAR_ON, PARKED_WAIT_MS).step(Target.REAR_CLIMATE, 0), status -> { });
        }
    }

    /** Switches sentry to the other state and back, so the test leaves the car as it was. */
    public void testSentry() {
        Target target = Target.SENTRY;
        Setup.Check check = Setup.Check.SENTRY_TEST;
        if (busy()) {
            return;
        }
        state.refresh(car, target.sig);
        Integer now = state.i(target.sig);
        if (now == null) {
            results.put(check, "The car did not answer. Try again with the car on.");
            return;
        }
        int was = now == 0 ? 0 : 1;
        test(check, new WriteJob("Test " + target, Gate.PARKED, PARKED_WAIT_MS)
                .step(target, 1 - was).step(target, was), true);
    }

    private void test(Setup.Check check, WriteJob job, boolean passes) {
        results.put(check, "Testing…");
        enqueue(job, status -> {
            if (status == WriteJob.Status.DONE) {
                results.put(check, "The car followed.");
                if (passes) {
                    setup.pass(check, true);
                }
            } else {
                setup.pass(check, false);
                results.put(check, (status == WriteJob.Status.BLOCKED ? "Not run: the car must be in P. "
                        : "The car did not follow. ") + job.detail());
            }
        });
    }

    public boolean saveHome() {
        double[] at = track.current();
        if (at == null) {
            return false;
        }
        setup.saveHome(at[0], at[1]);
        out.log("Home saved");
        return true;
    }

    /** After this, the next locking within ten minutes plays one chime, to learn whether the speaker still works. */
    public void armLockTest(long now) {
        lockTestUntil = now + LOCK_TEST_MS;
        results.put(Setup.Check.SOUND_LOCKED, "Get out, close the door and lock the car. Listen for a chime.");
    }

    private void lockTest(long now) {
        Integer l = state.i(Sig.LOCK);
        boolean justLocked = l != null && l == 1 && Boolean.FALSE.equals(locked);
        if (l != null) {
            locked = l == 1;
        }
        if (justLocked && now < lockTestUntil) {
            lockTestUntil = -1;
            lockChimeAt = now + 3_000;
            out.stayAwake(15_000);
        }
        if (lockChimeAt >= 0 && now >= lockChimeAt) {
            lockChimeAt = -1;
            out.chimeOutside();
            out.log("Lock test chime sent");
            results.put(Setup.Check.SOUND_LOCKED, "The chime was sent after locking. Did you hear it outside?");
        }
    }
}
