package app.valet.core;

/** Private on-device settings. */
public interface Store {
    String get(String key);

    /** null removes the key. */
    void put(String key, String value);
}
