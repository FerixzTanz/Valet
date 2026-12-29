package com.ecarx.xui.adaptapi.car;

import android.content.Context;

import java.util.HashMap;
import java.util.Map;

/** Stands in for the head unit's class of the same name, so CarLink's reflection is tested for real. */
public final class Car {
    public static final Map<String, Number> VALUES = new HashMap<>();
    public static IWatcher watcher;
    public static ISensorListener sensors;

    public interface IWatcher {
        void onFunctionValueChanged(int id, int zone, int value);
    }

    public interface ISensorListener {
        void onSensorEventChanged(int type, int event);
    }

    public static final class Functions {
        public int getFunctionValue(int id) {
            return VALUES.getOrDefault(id + "/0", 255).intValue();
        }

        public int getFunctionValue(int id, int zone) {
            return VALUES.getOrDefault(id + "/" + zone, 255).intValue();
        }

        public float getCustomizeFunctionValue(int id, int zone) {
            return VALUES.getOrDefault(id + "/" + zone, 255f).floatValue();
        }

        public boolean setFunctionValue(int id, int value) {
            VALUES.put(id + "/0", value);
            return true;
        }

        public boolean setFunctionValue(int id, int zone, int value) {
            VALUES.put(id + "/" + zone, value);
            return true;
        }

        public boolean registerFunctionValueWatcher(int[] ids, IWatcher w) {
            watcher = w;
            return true;
        }
    }

    public static final class Sensors {
        public int getSensorEvent(int type) {
            return VALUES.getOrDefault("s" + type, -1).intValue();
        }

        public float getSensorLatestValue(int type) {
            return VALUES.getOrDefault("s" + type, 255f).floatValue();
        }

        public boolean registerListener(ISensorListener l, int type) {
            sensors = l;
            return true;
        }
    }

    public static Car create(Context context) {
        return new Car();
    }

    public Functions getICarFunction() {
        return new Functions();
    }

    public Sensors getSensorManager() {
        return new Sensors();
    }
}
