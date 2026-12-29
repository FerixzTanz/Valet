package app.valet.core;

import java.util.EnumMap;
import java.util.Map;

/** The latest decoded readings. Missing means unknown. */
public final class CarState {
    private final Map<Sig, Number> values = new EnumMap<>(Sig.class);

    public CarState() {
    }

    public CarState(CarState other) {
        values.putAll(other.values);
    }

    /** Takes a raw reading; returns true if the decoded value changed. */
    public boolean set(Sig sig, Object raw) {
        Number v = sig.decode(raw);
        Number before = v == null ? values.remove(sig) : values.put(sig, v);
        return v == null ? before != null : !v.equals(before);
    }

    public void refresh(CarPort car, Sig... sigs) {
        for (Sig s : sigs) {
            set(s, car.read(s));
        }
    }

    public Integer i(Sig sig) {
        Number n = values.get(sig);
        return n == null ? null : n.intValue();
    }

    public Float f(Sig sig) {
        Number n = values.get(sig);
        return n == null ? null : n.floatValue();
    }

    public boolean is(Sig sig, int value) {
        Integer v = i(sig);
        return v != null && v == value;
    }

    public boolean parked() {
        return is(Sig.GEAR, Sig.GEAR_P);
    }

    public Boolean driverSeated() {
        Integer v = i(Sig.DRIVER_SEAT);
        return v == null ? null : v == 0x00203302;
    }

    /** True if any back seat is occupied, false only if all three say empty, otherwise unknown. */
    public Boolean rearOccupied() {
        boolean allEmpty = true;
        for (Sig s : new Sig[] {Sig.REAR_LEFT_SEAT, Sig.REAR_MIDDLE_SEAT, Sig.REAR_RIGHT_SEAT}) {
            Integer v = i(s);
            if (v == null) {
                allEmpty = false;
            } else if (v == 2) {
                return true;
            }
        }
        return allEmpty ? Boolean.FALSE : null;
    }
}
