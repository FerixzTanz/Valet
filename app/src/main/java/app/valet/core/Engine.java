package app.valet.core;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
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
    static final long ENTRY_WAIT_MS = 120_000;
    static final long CALM_WAIT_MS = 15_000;
    static final long PARKED_WAIT_MS = 20_000;
    /** How long the car's drive mode must stay off Adaptive's band before it counts as a hand change, not a blip. */
    static final long OVERRIDE_DWELL_MS = 1_500;
    static final long CLIMATE_READY_MS = 5 * 60_000;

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
    public final Profiles profiles;
    private final Setup setup;
    private final CarPort car;
    private final Out out;
    private final LeftOpen leftOpen;
    private final Deque<Queued> queue = new ArrayDeque<>();

    private final Steady driver = new Steady(SEAT_IN_MS, SEAT_OUT_MS);
    private final Steady rear = new Steady(REAR_IN_MS, REAR_OUT_MS);
    private final Adaptive adaptive = new Adaptive();

    private boolean entryPending;
    private boolean entryChecked;
    private boolean driverChose;
    private int adaptiveHold = -1;
    private long divergedSince = -1;
    private Integer lastGear;
    private long parkedAt = -1;
    private Boolean climateWanted;
    private long climateSince;
    private long climateDue;

    public Engine(Setup setup, Profiles profiles, CarPort car, Out out) {
        this.setup = setup;
        this.profiles = profiles;
        this.car = car;
        this.out = out;
        this.leftOpen = new LeftOpen(out);
    }

    // ---------------------------------------------------------------- the clock

    public void tick(long now) {
        track.move(state, now);
        visit(now);
        adapt(now);
        parking(now);
        rearClimate(now);
        leftOpen.tick(state, now, setup.active(Setup.Feature.ALERT));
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

    /** The job that sets a profile: drive mode first, then regen, then steering. */
    private WriteJob job(Profile p, String name, Gate gate, long maxWaitMs) {
        return new WriteJob(name, gate, maxWaitMs)
                .step(Target.DRIVE_MODE, p.drive.code)
                .step(Target.REGEN, p.regen.code)
                .step(Target.STEERING_LEVEL, p.steer.code);
    }

    // ---------------------------------------------------------------- getting in: the default profile

    private void visit(long now) {
        if (driver.update(state.driverSeated(), now)) {
            if (Boolean.TRUE.equals(driver.get())) {
                entryPending = true;
                entryChecked = false;
                driverChose = false;
                climateWanted = rear.get();
                climateSince = now;
                climateDue = Boolean.FALSE.equals(climateWanted) ? now + REAR_OUT_MS : now;
            } else {
                entryPending = false;
            }
        }
        Integer gear = state.i(Sig.GEAR);
        if (gear != null && gear != Sig.GEAR_P) {
            entryPending = false;
            entryChecked = true;
        }
        if (!setup.active(Setup.Feature.DRIVE_ENTRY) || driverChose) {
            return;
        }
        boolean ready = state.is(Sig.IGNITION, Sig.IGNITION_DRIVING);
        boolean again = ready && !entryPending && !entryChecked && Boolean.TRUE.equals(driver.get());
        if ((entryPending || again) && state.parked() && !busy()) {
            entryPending = false;
            if (ready) {
                entryChecked = true;
            }
            enqueue(job(profiles.byDefault(), "Default on getting in", Gate.PARKED, ENTRY_WAIT_MS), status -> {
                if (status != WriteJob.Status.DONE && Boolean.TRUE.equals(driver.get())) {
                    out.speak(Collections.singletonList(Say.PROFILE_FAILED));
                }
            });
        }
    }

    // ---------------------------------------------------------------- the driver's choice

    /** The floating button, or a profile button in the app. Speaks only when it did not work. */
    public void apply(int slot, boolean speak) {
        if (slot < 0 || slot >= profiles.count() || !setup.codesTrusted() || busy()) {
            return;
        }
        Profile p = profiles.get(slot);
        // While moving, only through the button the driver turned on.
        Gate gate = setup.active(Setup.Feature.BUTTON) ? Gate.CALM : Gate.PARKED;
        driverChose = true;
        enqueue(job(p, p.name + " chosen", gate, CALM_WAIT_MS), status -> {
            if (speak && status != WriteJob.Status.DONE) {
                out.speak(Collections.singletonList(status == WriteJob.Status.BLOCKED ? Say.NOT_CALM : Say.PROFILE_FAILED));
            }
        });
    }

    /** Which profile the car is in now, or -1. */
    public int currentIndex() {
        return profiles.currentIndex(state);
    }

    // ---------------------------------------------------------------- adaptive: profile by speed

    /**
     * Switches Daily and Highway by road speed, unless the driver has chosen a profile by hand this drive.
     *
     * <p>Adaptive remembers the band it is holding ({@link #adaptiveHold}). While the car stays in that band it
     * keeps following speed. But if the drive mode leaves that band and Adaptive did not move it there — the
     * driver reached for the car's own control, e.g. Sport to overtake — that is a hand change: Adaptive stands
     * down for the rest of the drive, exactly like a pick in the app, rather than fighting it back on the next
     * tick. A short dwell ({@link #OVERRIDE_DWELL_MS}) keeps a momentary unreadable mode from tripping it.</p>
     */
    private void adapt(long now) {
        boolean on = setup.active(Setup.Feature.ADAPTIVE);
        int slot = adaptive.want(on, driverChose, state.i(Sig.GEAR), state.f(Sig.SPEED),
                setup.adaptiveUp(), setup.adaptiveDown(), now);
        if (slot < 0) {
            // Off, paused by a hand pick, or not driving: Adaptive holds nothing.
            adaptiveHold = -1;
            divergedSince = -1;
            return;
        }
        int cur = currentIndex();
        if (adaptiveHold < 0) {
            // Engaging for this drive: take the wanted band. Silent if the car is already in it.
            divergedSince = -1;
            if (cur == slot) {
                adaptiveHold = slot;
            } else if (!busy()) {
                applyAdaptive(slot);
            }
            return;
        }
        if (cur == adaptiveHold) {
            // Still in control: follow speed, switching band when it changes.
            divergedSince = -1;
            if (slot != adaptiveHold && !busy()) {
                applyAdaptive(slot);
            }
            return;
        }
        // The drive mode left the band Adaptive was holding, and Adaptive did not move it.
        if (busy()) {
            // One of our own writes may still be settling; do not judge a hand change yet.
            return;
        }
        if (divergedSince < 0) {
            divergedSince = now;
        }
        if (now - divergedSince >= OVERRIDE_DWELL_MS) {
            // The driver changed drive mode on the car: stand down until the next drive or a tap of Auto.
            driverChose = true;
            adaptiveHold = -1;
            divergedSince = -1;
            out.log("Drive mode changed on the car; Adaptive standing down for this drive");
        }
    }

    /** Applies an Adaptive band through the calm gate, silently, and remembers it as held once it lands. */
    private void applyAdaptive(int slot) {
        Profile p = profiles.get(slot);
        // Through the same calm gate as the moving button, and silent: just the badge on screen.
        enqueue(job(p, "Adaptive to " + p.name, Gate.CALM, CALM_WAIT_MS), status -> {
            if (status == WriteJob.Status.DONE) {
                adaptiveHold = slot;
                divergedSince = -1;
            }
        });
    }

    /** The "Auto" control: hand speed-based switching back now, after a manual pick paused it. */
    public void resumeAdaptive() {
        driverChose = false;
        adaptiveHold = -1;
        divergedSince = -1;
        adaptive.reset();
    }

    public boolean adaptiveOn() {
        return setup.active(Setup.Feature.ADAPTIVE);
    }

    /** True when Adaptive is on but a manual pick has paused it for this drive. */
    public boolean adaptivePaused() {
        return setup.active(Setup.Feature.ADAPTIVE) && driverChose;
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

    // ---------------------------------------------------------------- home

    public boolean saveHome() {
        double[] at = track.current();
        if (at == null) {
            return false;
        }
        setup.saveHome(at[0], at[1]);
        out.log("Home saved");
        return true;
    }
}
