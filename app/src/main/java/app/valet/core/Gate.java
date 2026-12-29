package app.valet.core;

/** Decides, from readings taken at that very moment, whether a value may be sent. */
public interface Gate {
    enum Verdict { GO, WAIT, STOP }

    Verdict check(Target target, CarState now);

    /** For everything automatic, and for the setup tests: only in P. */
    Gate PARKED = (target, now) -> {
        Integer gear = now.i(Sig.GEAR);
        return gear == null ? Verdict.WAIT : gear == Sig.GEAR_P ? Verdict.GO : Verdict.STOP;
    };

    /** Rear climate may change while driving; the car only has to be on. */
    Gate CAR_ON = (target, now) -> {
        Integer ign = now.i(Sig.IGNITION);
        return ign == null ? Verdict.WAIT
                : ign == Sig.IGNITION_ON || ign == Sig.IGNITION_DRIVING ? Verdict.GO : Verdict.STOP;
    };

    float MAX_STEER_RAD = 0.17f;      // about 10 degrees at the wheel
    float MIN_THROTTLE = 2f;
    float MAX_THROTTLE = 40f;

    /**
     * For a tap on the floating button. Parked is fine; in D the driver must not be braking or turning, and
     * regen also needs a light foot on the accelerator, because that is when a change in regen is not felt as
     * sudden braking. A reading that is missing counts as "not calm".
     */
    Gate CALM = (target, now) -> {
        Integer gear = now.i(Sig.GEAR);
        if (gear == null) {
            return Verdict.WAIT;
        }
        if (gear == Sig.GEAR_P) {
            return Verdict.GO;
        }
        if (gear != Sig.GEAR_D) {
            return Verdict.STOP;
        }
        Float steer = now.f(Sig.STEERING);
        if (!now.is(Sig.BRAKE, 0) || steer == null || Math.abs(steer) > MAX_STEER_RAD) {
            return Verdict.WAIT;
        }
        if (target == Target.REGEN) {
            Float t = now.f(Sig.THROTTLE);
            if (t == null || t < MIN_THROTTLE || t > MAX_THROTTLE) {
                return Verdict.WAIT;
            }
        }
        return Verdict.GO;
    };
}
