package app.valet.core;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A pretend car, driver and clock for the rule tests. */
final class Fake implements CarPort, Out, Store {
    final Map<Sig, Object> raw = new EnumMap<>(Sig.class);
    final Map<String, String> prefs = new HashMap<>();
    final List<String> writes = new ArrayList<>();
    final List<Say> said = new ArrayList<>();
    final List<String> log = new ArrayList<>();
    int chimes;
    boolean obeys = true;
    /** The first steering setting echoes the number but changes nothing. */
    boolean levelIgnored;
    long now = 1_000_000;
    Setup setup = new Setup(this, "2.3");
    Engine engine = new Engine(setup, this, this);

    Fake() {
        raw.put(Sig.GEAR, Sig.GEAR_P);
        raw.put(Sig.IGNITION, 0x00200104);
        raw.put(Sig.SPEED, 0f);
        raw.put(Sig.THROTTLE, 0f);
        raw.put(Sig.STEERING, 0f);
        raw.put(Sig.BRAKE, 0);
        seat(false);
        rear(1, 1, 1);
        for (Sig s : new Sig[] {Sig.DRIVER_DOOR, Sig.FRUNK, Sig.TRUNK, Sig.CHARGE_PORT, Sig.SENTRY, Sig.REAR_CLIMATE}) {
            raw.put(s, 0);
        }
        for (OpenItem i : OpenItem.values()) {
            raw.put(i.sig, i.sig.isFloat() ? (Object) 0f : (Object) 0);
        }
        raw.put(Sig.LOCK, 0);
        raw.put(Sig.DRIVE_MODE, 0x22010102);
        raw.put(Sig.REGEN, 0x20020502);
        raw.put(Sig.STEERING_LEVEL, 0x20070802);
        raw.put(Sig.STEERING_FEEL, 0x22030902);
    }

    /** Everything recorded, tested and switched on. */
    Fake ready() {
        put("code.version", "2.3");
        code(Setup.Code.ECO, 0x22010101);
        code(Setup.Code.COMFORT, 0x22010102);
        code(Setup.Code.REGEN_LOW, 0x20020501);
        code(Setup.Code.REGEN_HIGH, 0x20020503);
        for (Setup.Check c : Setup.Check.values()) {
            setup.pass(c, true);
        }
        for (OpenItem i : OpenItem.values()) {
            setup.learn(i.name(), true);
            setup.learn(i.name(), false);
        }
        for (String s : new String[] {Setup.DOOR, Setup.REAR}) {
            setup.learn(s, true);
            setup.learn(s, false);
        }
        setup.saveHome(1.3000, 103.8000);
        for (Setup.Feature f : Setup.Feature.values()) {
            if (!setup.want(f, true)) {
                throw new AssertionError(f);
            }
        }
        return this;
    }

    private void code(Setup.Code c, int v) {
        put("code." + c, String.valueOf(v));
    }

    void seat(boolean taken) {
        raw.put(Sig.DRIVER_SEAT, taken ? 0x00203302 : 0x00203301);
    }

    void rear(int l, int m, int r) {
        raw.put(Sig.REAR_LEFT_SEAT, l);
        raw.put(Sig.REAR_MIDDLE_SEAT, m);
        raw.put(Sig.REAR_RIGHT_SEAT, r);
    }

    void drive(float mps) {
        raw.put(Sig.GEAR, Sig.GEAR_D);
        raw.put(Sig.IGNITION, Sig.IGNITION_DRIVING);
        raw.put(Sig.SPEED, mps);
        raw.put(Sig.THROTTLE, mps > 0 ? 10f : 0f);
    }

    void park() {
        raw.put(Sig.GEAR, Sig.GEAR_P);
        raw.put(Sig.SPEED, 0f);
        raw.put(Sig.THROTTLE, 0f);
    }

    /** Lets time pass, ticking five times a second as the service does. */
    Fake run(double seconds) {
        for (long end = now + (long) (seconds * 1000); now < end; now += 200) {
            engine.state.refresh(this, Sig.values());
            engine.tick(now);
        }
        return this;
    }

    @Override
    public Object read(Sig sig) {
        return raw.get(sig);
    }

    @Override
    public boolean write(Target target, int value) {
        if (!target.allows(value)) {
            throw new AssertionError(target + " " + value);
        }
        writes.add(target + "=" + Integer.toHexString(value) + "@" + (raw.get(Sig.GEAR).equals(Sig.GEAR_P) ? "P" : "moving"));
        if (obeys) {
            raw.put(target.sig, value);
            // the car's two steering settings move together, numbered in opposite order
            if (target == Target.STEERING_LEVEL && !levelIgnored) {
                raw.put(Sig.STEERING_FEEL, 0x22030904 - (value - 0x20070800));
            } else if (target == Target.STEERING_FEEL) {
                raw.put(Sig.STEERING_LEVEL, 0x20070804 - (value - 0x22030900));
            }
        }
        return true;
    }

    @Override
    public void speak(List<Say> lines) {
        said.addAll(lines);
    }

    @Override
    public void chimeOutside() {
        chimes++;
    }

    @Override
    public void stayAwake(long ms) {
    }

    @Override
    public void log(String line) {
        log.add(line);
    }

    @Override
    public String get(String key) {
        return prefs.get(key);
    }

    @Override
    public void put(String key, String value) {
        if (value == null) {
            prefs.remove(key);
        } else {
            prefs.put(key, value);
        }
    }
}
