package app.valet.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Sends a short list of values, one at a time, and believes only what the car reads back.
 *
 * <p>For each: read; skip if already right; check the gate against fresh readings; send; wait for the reading to
 * follow; try up to three times. When something was sent, the end state is read once more a second later, because
 * one setting can move another. Never blocks: call {@link #tick} until it returns something other than RUNNING.</p>
 */
public final class WriteJob {
    public enum Status {
        RUNNING, DONE,
        /** The gate said stop, or no calm moment came in time. */
        BLOCKED,
        /** Sent, but the car did not follow, or it could not be read. */
        FAILED
    }

    static final long READ_BACK_MS = 2500;
    static final long SETTLE_MS = 500;
    static final long FINAL_CHECK_MS = 1000;
    static final int MAX_TRIES = 3;

    private static final Sig[] GATE_SIGS = {Sig.GEAR, Sig.IGNITION, Sig.BRAKE, Sig.STEERING, Sig.THROTTLE};

    private static final class Step {
        final Target target;
        final int value;

        Step(Target target, int value) {
            this.target = target;
            this.value = value;
        }
    }

    public final String name;
    private final Gate gate;
    private final long maxWaitMs;
    private final List<Step> steps = new ArrayList<>();
    private final StringBuilder detail = new StringBuilder();

    private int at;
    private int tries;
    private long sentAt = -1;
    private long notBefore;
    private long waitingSince = -1;
    private boolean unreadable;
    private boolean wrote;
    private boolean repeated;
    private long finalAt = -1;

    public WriteJob(String name, Gate gate, long maxWaitMs) {
        this.name = name;
        this.gate = gate;
        this.maxWaitMs = maxWaitMs;
    }

    public WriteJob step(Target target, int value) {
        if (!target.allows(value)) {
            throw new IllegalArgumentException(target + " may not be set to " + value);
        }
        steps.add(new Step(target, value));
        return this;
    }

    public String detail() {
        return detail.toString();
    }

    public Status tick(long now, CarPort car, CarState state) {
        if (now < notBefore) {
            return Status.RUNNING;
        }
        while (at < steps.size()) {
            Step s = steps.get(at);
            state.refresh(car, s.target.sig);
            Integer reading = state.i(s.target.sig);
            if (s.target.matches(reading, s.value)) {
                boolean justSent = sentAt >= 0;
                next();
                if (justSent) {
                    note(s, "ok");
                    notBefore = now + SETTLE_MS;
                    return Status.RUNNING;
                }
                continue;
            }
            if (sentAt >= 0) {
                if (now - sentAt < READ_BACK_MS) {
                    return Status.RUNNING;
                }
                sentAt = -1;
                if (tries >= MAX_TRIES) {
                    note(s, "still reads " + hex(reading));
                    return Status.FAILED;
                }
            }
            if (waitingSince < 0) {
                waitingSince = now;
            }
            state.refresh(car, GATE_SIGS);
            Gate.Verdict verdict = gate.check(s.target, state);
            if (verdict == Gate.Verdict.STOP) {
                note(s, "not sent, conditions changed");
                return Status.BLOCKED;
            }
            // A setting that cannot be read is never written: there would be no way to tell what happened.
            unreadable = reading == null;
            if (verdict == Gate.Verdict.WAIT || unreadable) {
                if (now - waitingSince >= maxWaitMs) {
                    note(s, unreadable ? "cannot be read" : "no calm moment");
                    return unreadable ? Status.FAILED : Status.BLOCKED;
                }
                return Status.RUNNING;
            }
            tries++;
            wrote = true;
            waitingSince = -1;
            boolean accepted = car.write(s.target, s.value);
            sentAt = now;
            if (!accepted) {
                note(s, "refused");
            }
            return Status.RUNNING;
        }
        if (!wrote) {
            return Status.DONE;
        }
        if (finalAt < 0) {
            finalAt = now + FINAL_CHECK_MS;
            return Status.RUNNING;
        }
        if (now < finalAt) {
            return Status.RUNNING;
        }
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            if (!lastFor(i)) {
                continue;
            }
            state.refresh(car, s.target.sig);
            if (!s.target.matches(state.i(s.target.sig), s.value)) {
                if (repeated) {
                    note(s, "did not stay, reads " + hex(state.i(s.target.sig)));
                    return Status.FAILED;
                }
                repeated = true;
                at = i;
                tries = 0;
                finalAt = -1;
                return Status.RUNNING;
            }
        }
        return Status.DONE;
    }

    private void next() {
        at++;
        tries = 0;
        sentAt = -1;
        waitingSince = -1;
    }

    private boolean lastFor(int index) {
        for (int i = index + 1; i < steps.size(); i++) {
            if (steps.get(i).target == steps.get(index).target) {
                return false;
            }
        }
        return true;
    }

    private void note(Step s, String text) {
        if (detail.length() > 0) {
            detail.append("; ");
        }
        detail.append(s.target).append(' ').append(hex(s.value)).append(' ').append(text);
    }

    static String hex(Integer v) {
        return v == null ? "nothing" : v >= 0 && v < 10 ? String.valueOf(v) : String.format(Locale.US, "0x%08X", v);
    }
}
