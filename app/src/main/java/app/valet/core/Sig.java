package app.valet.core;

/**
 * Every car reading Valet uses, and what counts as a real answer.
 *
 * <p>The numbers were found on Zeekr 7X cars by the projects credited in NOTICE.md. Anything outside the
 * accepted values decodes to null, which means "the car did not say" and never "closed" or "off".</p>
 */
public enum Sig {
    GEAR(Kind.EVENT, 0x00200200, 0),
    IGNITION(Kind.FUNC, 0x20259000, 0),
    SPEED(Kind.VALUE, 0x00100100, 0),
    THROTTLE(Kind.VALUE, 0x00101400, 0),
    STEERING(Kind.VALUE, 0x00101000, 0),
    BRAKE(Kind.FUNC, 0x20317A00, 0),
    DRIVER_SEAT(Kind.EVENT, 0x00203300, 0),
    REAR_LEFT_SEAT(Kind.ZONE, 0x2D492100, 0x10),
    REAR_MIDDLE_SEAT(Kind.ZONE, 0x2D492100, 0x80),
    REAR_RIGHT_SEAT(Kind.ZONE, 0x2D492100, 0x40),
    DRIVER_DOOR(Kind.ZONE, 0x21020100, 0x1),
    FRUNK(Kind.ZONE, 0x21020100, 0x10000000),
    TRUNK(Kind.ZONE, 0x21020100, 0x20000000),
    CHARGE_PORT(Kind.FUNC, 0x21020500, 0),
    DRIVER_WINDOW(Kind.ZONE_FLOAT, 0x21030300, 0x10),
    PASSENGER_WINDOW(Kind.ZONE_FLOAT, 0x21030300, 0x20),
    REAR_LEFT_WINDOW(Kind.ZONE_FLOAT, 0x21030300, 0x100),
    REAR_RIGHT_WINDOW(Kind.ZONE_FLOAT, 0x21030300, 0x200),
    LOCK(Kind.FUNC, 0x20100900, 0),
    DRIVE_MODE(Kind.FUNC, 0x22010100, 0),
    REGEN(Kind.FUNC, 0x20020500, 0),
    /** Two names for one choice on this car: they move together, with opposite numbering. */
    STEERING_LEVEL(Kind.FUNC, 0x20070800, 0),
    STEERING_FEEL(Kind.FUNC, 0x22030900, 0),
    SENTRY(Kind.FUNC, 0x20240100, 0),
    /** The function number is looked up by name on the car (IHvac.HVAC_FUNC_POWER), so the id here is 0. */
    REAR_CLIMATE(Kind.ZONE, 0, 0x80);

    public enum Kind { FUNC, ZONE, ZONE_FLOAT, EVENT, VALUE }

    public static final int GEAR_N = 0x00200210;
    public static final int GEAR_D = 0x00200220;
    public static final int GEAR_P = 0x00200230;
    public static final int GEAR_R = 0x00200240;
    public static final int IGNITION_ON = 0x00200105;
    public static final int IGNITION_DRIVING = 0x00200107;

    public final Kind kind;
    public final int id;
    public final int zone;

    Sig(Kind kind, int id, int zone) {
        this.kind = kind;
        this.id = id;
        this.zone = zone;
    }

    public boolean isFloat() {
        return kind == Kind.VALUE || kind == Kind.ZONE_FLOAT;
    }

    /** The raw answer as a Float (float kinds) or Integer, or null when it is not a real answer. */
    public Number decode(Object raw) {
        if (!(raw instanceof Number)) {
            return null;
        }
        if (isFloat()) {
            float v = ((Number) raw).floatValue();
            if (Float.isNaN(v) || Float.isInfinite(v) || (v != 0f && Math.abs(v) < 1e-6f)) {
                return null;
            }
            switch (this) {
                case SPEED:
                    return v >= 0f && v < 100f ? v : null;
                case STEERING:
                    return Math.abs(v) < 15f ? v : null;
                default:
                    return v >= 0f && v <= 100f ? v : null;
            }
        }
        int v = ((Number) raw).intValue();
        boolean ok;
        switch (this) {
            case GEAR:
                ok = v == GEAR_P || v == GEAR_R || v == GEAR_N || v == GEAR_D;
                break;
            case IGNITION:
                ok = (v & 0xFFFFFF00) == 0x00200100;
                break;
            case DRIVER_SEAT:
                ok = v == 0x00203301 || v == 0x00203302;
                break;
            case REAR_LEFT_SEAT:
            case REAR_MIDDLE_SEAT:
            case REAR_RIGHT_SEAT:
                ok = v == 1 || v == 2;
                break;
            case DRIVE_MODE:
                ok = (v & 0xFFFFFF00) == 0x22010100 && v != 0x22010100;
                break;
            case REGEN:
                ok = v == 0 || ((v & 0xFFFFFF00) == 0x20020500 && v != 0x20020500);
                break;
            case STEERING_LEVEL:
            case STEERING_FEEL:
                ok = v > id && v <= id + 3;
                break;
            case SENTRY:
                ok = v >= 0 && v <= 4;
                break;
            default:
                ok = v == 0 || v == 1;
        }
        return ok ? v : null;
    }
}
