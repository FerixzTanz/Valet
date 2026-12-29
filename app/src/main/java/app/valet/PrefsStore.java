package app.valet;

import android.content.Context;
import android.content.SharedPreferences;

import app.valet.core.Store;

/** The app's private preferences. Never backed up (allowBackup is off). */
final class PrefsStore implements Store {
    private final SharedPreferences prefs;

    PrefsStore(Context context) {
        prefs = context.getSharedPreferences("valet", Context.MODE_PRIVATE);
    }

    @Override
    public String get(String key) {
        return prefs.getString(key, null);
    }

    @Override
    public void put(String key, String value) {
        if (value == null) {
            prefs.edit().remove(key).apply();
        } else {
            prefs.edit().putString(key, value).apply();
        }
    }
}
