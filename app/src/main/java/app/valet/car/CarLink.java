package app.valet.car;

import android.content.Context;
import android.os.Handler;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import app.valet.core.CarPort;
import app.valet.core.Sig;
import app.valet.core.Target;

/**
 * The car's own interface (ECARX AdaptAPI), which is on the head unit's boot class path and reached by reflection.
 * One object per process: creating the car takes about a second and sensor listeners cannot be taken off again.
 *
 * <p>{@link #write} is the only place in the app that changes anything in the car, and it takes only what
 * {@link Target} lists.</p>
 */
public final class CarLink implements CarPort {
    public interface Listener {
        void onReading(Sig sig, Object raw);
    }

    private static final String TAG = "CarLink";
    private static final String BASE = "com.ecarx.xui.adaptapi.";
    private static final String CAR = BASE + "car.Car";
    private static final int ALL_ZONES = 0x80000000;
    private static final int MAX_SCAN = 6000;

    private static CarLink instance;

    private volatile Handler handler;
    private volatile Listener listener;
    private Object function;
    private Object sensor;
    private Method get;
    private Method getZone;
    private Method getFloatZone;
    private Method set;
    private Method setZone;
    private Method sensorEvent;
    private Method sensorValue;
    private int rearClimateId;
    private volatile String status = "Not connected yet";
    private Map<Integer, String> scanIds;

    private CarLink() {
    }

    public static synchronized CarLink get() {
        if (instance == null) {
            instance = new CarLink();
        }
        return instance;
    }

    public void deliverTo(Handler h, Listener l) {
        handler = h;
        listener = l;
    }

    public boolean connected() {
        return function != null || sensor != null;
    }

    public String status() {
        return status;
    }

    public boolean rearClimateFound() {
        return rearClimateId != 0;
    }

    /** Takes about a second. Returns true once connected; call again later if not. */
    public boolean connect(Context context) {
        if (connected()) {
            return true;
        }
        try {
            Class<?> type = Class.forName(CAR);
            Method create = find(type, "create", Context.class);
            Object car = create == null ? null : create.invoke(null, context.getApplicationContext());
            if (car == null) {
                status = "The car's interface did not start";
                return false;
            }
            Object f = call(car, "getICarFunction");
            Object s = call(car, "getSensorManager");
            if (f != null) {
                get = find(f.getClass(), "getFunctionValue", int.class);
                getZone = find(f.getClass(), "getFunctionValue", int.class, int.class);
                getFloatZone = find(f.getClass(), "getCustomizeFunctionValue", int.class, int.class);
                set = find(f.getClass(), "setFunctionValue", int.class, int.class);
                setZone = find(f.getClass(), "setFunctionValue", int.class, int.class, int.class);
            }
            if (s != null) {
                sensorEvent = find(s.getClass(), "getSensorEvent", int.class);
                sensorValue = find(s.getClass(), "getSensorLatestValue", int.class);
            }
            Integer climate = constant("IHvac", "HVAC_FUNC_POWER");
            rearClimateId = climate == null ? 0 : climate;
            function = f;
            sensor = s;
            if (!connected()) {
                status = "The car's interface has nothing to read";
                return false;
            }
            status = "Connected; " + watchFunctions() + "; " + watchSensors()
                    + (rearClimateId == 0 ? "; rear climate not found" : "");
            return true;
        } catch (ClassNotFoundException e) {
            status = "No Zeekr car interface on this device";
        } catch (Throwable t) {
            status = "Could not connect: " + describe(t);
        }
        Log.w(TAG, status);
        return false;
    }

    // ---------------------------------------------------------------- reading

    @Override
    public Object read(Sig s) {
        int id = id(s);
        if (id == 0) {
            return null;
        }
        switch (s.kind) {
            case FUNC: {
                Object v = invoke(get, function, id);
                return s.decode(v) != null ? v : invokeOr(v, getZone, function, id, ALL_ZONES);
            }
            case ZONE:
                return invoke(getZone, function, id, s.zone);
            case ZONE_FLOAT:
                return invoke(getFloatZone, function, id, s.zone);
            case EVENT:
                return invoke(sensorEvent, sensor, id);
            default:
                return invoke(sensorValue, sensor, id);
        }
    }

    private int id(Sig s) {
        return s == Sig.REAR_CLIMATE ? rearClimateId : s.id;
    }

    private static Object invokeOr(Object fallback, Method m, Object target, Object... args) {
        Object v = invoke(m, target, args);
        return v == null ? fallback : v;
    }

    // ---------------------------------------------------------------- the only write

    @Override
    public boolean write(Target target, int value) {
        int id = id(target.sig);
        if (!target.allows(value) || function == null || id == 0) {
            Log.w(TAG, "refused " + target + " " + value);
            return false;
        }
        if (target.sig.kind == Sig.Kind.ZONE) {
            return accepted(invoke(setZone, function, id, target.sig.zone, value));
        }
        return accepted(invoke(set, function, id, value))
                || accepted(invoke(setZone, function, id, ALL_ZONES, value));
    }

    private static boolean accepted(Object answer) {
        return Boolean.TRUE.equals(answer);
    }

    // ---------------------------------------------------------------- being told about changes

    private String watchFunctions() {
        if (function == null) {
            return "no functions";
        }
        Method many = findCallback(function, "registerFunctionValueWatcher", 1, int[].class);
        Method one = findCallback(function, "registerFunctionValueWatcher", 1, int.class);
        Method any = many != null ? many : one;
        if (any == null) {
            return "functions are polled";
        }
        Set<Integer> ids = new HashSet<>();
        for (Sig s : Sig.values()) {
            if ((s.kind == Sig.Kind.FUNC || s.kind == Sig.Kind.ZONE) && id(s) != 0) {
                ids.add(id(s));
            }
        }
        Object proxy = proxy(any.getParameterTypes()[1], (name, args) -> {
            if ("onFunctionValueChanged".equals(name) && args.length == 3) {
                functionChanged((Integer) args[0], (Integer) args[1], args[2]);
            }
        });
        if (many != null) {
            int[] list = new int[ids.size()];
            int i = 0;
            for (int id : ids) {
                list[i++] = id;
            }
            if (invokeOk(many, function, list, proxy)) {
                return "watching " + list.length + " functions";
            }
        }
        int n = 0;
        if (one != null) {
            for (int id : ids) {
                if (invokeOk(one, function, id, proxy)) {
                    n++;
                }
            }
        }
        return n == 0 ? "functions are polled" : "watching " + n + " functions";
    }

    private void functionChanged(int id, int zone, Object raw) {
        for (Sig s : Sig.values()) {
            if (id(s) == id && (s.kind == Sig.Kind.FUNC || (s.kind == Sig.Kind.ZONE && s.zone == zone))) {
                deliver(s, raw);
            }
        }
    }

    private String watchSensors() {
        Method register = sensor == null ? null : findCallback(sensor, "registerListener", 0, int.class);
        if (register == null) {
            return "sensors are polled";
        }
        Object proxy = proxy(register.getParameterTypes()[0], (name, args) -> {
            if ("onSensorEventChanged".equals(name) && args.length == 2) {
                for (Sig s : Sig.values()) {
                    if (s.kind == Sig.Kind.EVENT && s.id == (Integer) args[0]) {
                        deliver(s, args[1]);
                    }
                }
            }
        });
        int n = 0;
        for (Sig s : Sig.values()) {
            if (s.kind == Sig.Kind.EVENT && invokeOk(register, sensor, proxy, s.id)) {
                n++;
            }
        }
        return "watching " + n + " sensors";
    }

    private void deliver(Sig s, Object raw) {
        Handler h = handler;
        Listener l = listener;
        if (h != null && l != null) {
            h.post(() -> l.onReading(s, raw));
        }
    }

    // ---------------------------------------------------------------- looking for an unknown setting (read only)

    /** Every setting the car can report right now, by name. Reads only; takes a few seconds. */
    public Map<String, Integer> snapshot() {
        Map<String, Integer> out = new TreeMap<>();
        if (function == null) {
            return out;
        }
        if (scanIds == null) {
            scanIds = collectIds();
        }
        for (Map.Entry<Integer, String> e : scanIds.entrySet()) {
            for (int zone : new int[] {0, ALL_ZONES, Sig.REAR_CLIMATE.zone}) {
                Object v = zone == 0 ? invoke(get, function, e.getKey()) : invoke(getZone, function, e.getKey(), zone);
                if (v instanceof Number) {
                    out.put(e.getValue() + " 0x" + Integer.toHexString(e.getKey()) + (zone == 0 ? "" : zone == ALL_ZONES ? " all" : " rear"),
                            ((Number) v).intValue());
                }
            }
        }
        return out;
    }

    private Map<Integer, String> collectIds() {
        Map<Integer, String> found = new TreeMap<>();
        ClassLoader loader = function.getClass().getClassLoader();
        String path = System.getProperty("java.boot.class.path", "");
        String env = System.getenv("BOOTCLASSPATH");
        Set<String> jars = new HashSet<>();
        for (String jar : (path + ":" + (env == null ? "" : env)).split(":")) {
            if (jar.toLowerCase(java.util.Locale.US).contains("ecarx")) {
                jars.add(jar);
            }
        }
        for (String jar : jars) {
            try {
                @SuppressWarnings("deprecation")
                dalvik.system.DexFile dex = new dalvik.system.DexFile(jar);
                Enumeration<String> names = dex.entries();
                while (names.hasMoreElements()) {
                    String name = names.nextElement();
                    if (name.startsWith(BASE)) {
                        try {
                            collectFrom(Class.forName(name, false, loader), found);
                        } catch (Throwable ignored) {
                            // one class that does not load must not end the scan
                        }
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "cannot list " + jar + ": " + describe(t));
            }
        }
        if (found.isEmpty()) {
            List<Class<?>> todo = new ArrayList<>();
            for (Class<?> c = function.getClass(); c != null; c = c.getSuperclass()) {
                java.util.Collections.addAll(todo, c.getInterfaces());
            }
            for (int i = 0; i < todo.size() && i < 500; i++) {
                collectFrom(todo.get(i), found);
                java.util.Collections.addAll(todo, todo.get(i).getInterfaces());
                java.util.Collections.addAll(todo, todo.get(i).getDeclaredClasses());
            }
        }
        return found;
    }

    private static void collectFrom(Class<?> type, Map<Integer, String> into) {
        for (Field f : type.getDeclaredFields()) {
            int mod = f.getModifiers();
            if (into.size() >= MAX_SCAN || f.getType() != int.class || !Modifier.isStatic(mod)
                    || !Modifier.isFinal(mod) || !f.getName().contains("FUNC")) {
                continue;
            }
            try {
                f.setAccessible(true);
                int v = f.getInt(null);
                if ((v & 0xFFFF0000) != 0 && !into.containsKey(v)) {
                    into.put(v, f.getName());
                }
            } catch (Throwable ignored) {
                // not readable: skip this one name
            }
        }
    }

    // ---------------------------------------------------------------- reflection

    private static Integer constant(String iface, String field) {
        for (String pkg : new String[] {"car.hvac.", "car.vehicle.", "car.base.", "car."}) {
            try {
                Field f = Class.forName(BASE + pkg + iface).getField(field);
                if (Modifier.isStatic(f.getModifiers()) && f.getType() == int.class) {
                    return f.getInt(null);
                }
            } catch (Throwable ignored) {
                // try the next package
            }
        }
        return null;
    }

    private static Method find(Class<?> type, String name, Class<?>... params) {
        for (Method m : type.getMethods()) {
            if (m.getName().equals(name) && java.util.Arrays.equals(m.getParameterTypes(), params)) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    /** A two-argument method with an interface at one position and the given type at the other. */
    private static Method findCallback(Object target, String name, int callbackAt, Class<?> other) {
        for (Method m : target.getClass().getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getName().equals(name) && p.length == 2 && p[callbackAt].isInterface() && p[1 - callbackAt] == other) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    private static Object call(Object target, String name) throws Exception {
        Method m = find(target.getClass(), name);
        return m == null ? null : m.invoke(target);
    }

    private static Object invoke(Method m, Object target, Object... args) {
        if (m == null || target == null) {
            return null;
        }
        try {
            return m.invoke(target, args);
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean invokeOk(Method m, Object target, Object... args) {
        try {
            return !Boolean.FALSE.equals(m.invoke(target, args));
        } catch (Throwable t) {
            return false;
        }
    }

    private interface Callback {
        void on(String name, Object[] args);
    }

    private static Object proxy(Class<?> type, Callback callback) {
        InvocationHandler h = (self, method, args) -> {
            switch (method.getName()) {
                case "toString":
                    return "Valet";
                case "hashCode":
                    return System.identityHashCode(self);
                case "equals":
                    return args != null && args.length == 1 && self == args[0];
                default:
            }
            try {
                callback.on(method.getName(), args == null ? new Object[0] : args);
            } catch (RuntimeException e) {
                Log.w(TAG, "callback " + method.getName() + ": " + e);
            }
            Class<?> r = method.getReturnType();
            return r == boolean.class ? Boolean.FALSE : r == int.class ? (Object) 0 : r == long.class ? (Object) 0L
                    : r == float.class ? (Object) 0f : null;
        };
        return Proxy.newProxyInstance(CarLink.class.getClassLoader(), new Class<?>[] {type}, h);
    }

    private static String describe(Throwable t) {
        Throwable c = t.getCause() == null ? t : t.getCause();
        return c.getClass().getSimpleName() + (c.getMessage() == null ? "" : ": " + c.getMessage());
    }
}
