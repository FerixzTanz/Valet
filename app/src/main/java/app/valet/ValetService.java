package app.valet;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import app.valet.car.CarLink;
import app.valet.core.CarState;
import app.valet.core.Engine;
import app.valet.core.Out;
import app.valet.core.Preset;
import app.valet.core.Say;
import app.valet.core.Setup;
import app.valet.core.Sig;
import app.valet.core.SnapshotDiff;

/** Keeps Valet running: reads the car, gives the {@link Engine} its clock, and does what it asks. */
public class ValetService extends Service implements LocationListener, CarLink.Listener, Out {
    private static final String TAG = "Valet";
    private static final String CHANNEL = "valet";
    private static final long TICK_MS = 200;
    private static final long FLOATS_MS = 1_000;
    private static final long RECONCILE_MS = 3_000;
    private static final long RECONNECT_MS = 10_000;
    /** A pause this long between ticks means the head unit slept: read everything before deciding anything. */
    private static final long SLEPT_MS = 5_000;
    private static final int LOG_LINES = 200;

    /** What the screens show. Built on the car thread, never changed afterwards. */
    public static final class View {
        public final CarState state;
        public final Preset preset;
        public final boolean busy;
        public final boolean position;

        View(CarState state, Preset preset, boolean busy, boolean position) {
            this.state = state;
            this.preset = preset;
            this.busy = busy;
            this.position = position;
        }
    }

    private static volatile ValetService running;

    private final Deque<String> log = new ArrayDeque<>();
    private final List<Map<String, Integer>> shots = new ArrayList<>();
    private volatile String scan = "Not recorded";
    private volatile int scanShots;
    private volatile View view = new View(new CarState(), null, false, false);
    private final CarLink car = CarLink.get();
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread thread;
    private Handler handler;
    private Setup setup;
    private Engine engine;
    private Sounds sounds;
    private FloatingButton button;
    private LocationManager locations;
    private boolean locating;
    private long lastTick;
    private long lastFloats;
    private long lastReconcile;
    private long lastConnect = -RECONNECT_MS;

    public static void start(Context context) {
        try {
            context.startForegroundService(new Intent(context, ValetService.class));
        } catch (RuntimeException e) {
            Log.w(TAG, "cannot start: " + e);
        }
    }

    /** The running service, or null. */
    public static ValetService get() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        setup = new Setup(new PrefsStore(this), carVersion());
        engine = new Engine(setup, car, this);
        sounds = new Sounds(this, this::log);
        button = new FloatingButton(this, () -> command(Engine::toggle));
        foreground();
        thread = new HandlerThread("valet-car");
        thread.start();
        handler = new Handler(thread.getLooper());
        car.deliverTo(handler, this);
        lastTick = SystemClock.elapsedRealtime();
        handler.post(this::loop);
        locate();
        running = this;
        log("Valet started");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        foreground();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = null;
        car.deliverTo(null, null);
        handler.removeCallbacksAndMessages(null);
        thread.quitSafely();
        if (locations != null) {
            locations.removeUpdates(this);
        }
        sounds.close();
        button.hide();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        // Day and night have their own colours: drawn again at the next tick.
        button.hide();
    }

    private void foreground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.app_name),
                NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_valet)
                .setContentTitle(getString(R.string.notification))
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true).build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(1, n, hasLocationPermission() ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                        : ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(1, n);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "foreground refused: " + e);
        }
    }

    // ---------------------------------------------------------------- the clock

    private void loop() {
        long now = SystemClock.elapsedRealtime();
        try {
            if (!car.connected()) {
                if (now - lastConnect >= RECONNECT_MS) {
                    lastConnect = now;
                    if (car.connect(this)) {
                        readAll();
                    }
                    log(car.status());
                    now = SystemClock.elapsedRealtime();
                }
            } else if (now - lastTick > SLEPT_MS || now - lastReconcile >= RECONCILE_MS) {
                readAll();
                lastReconcile = now;
            } else if (now - lastFloats >= FLOATS_MS) {
                for (Sig s : Sig.values()) {
                    if (s.isFloat()) {
                        engine.state.set(s, car.read(s));
                    }
                }
                lastFloats = now;
            }
            lastTick = now;
            if (car.connected()) {
                engine.tick(now);
            }
            publish();
        } catch (RuntimeException e) {
            // One bad reading must not end the app's work for the rest of the drive.
            Log.e(TAG, "tick", e);
            log("Error: " + e);
        }
        handler.postDelayed(this::loop, TICK_MS);
    }

    private void readAll() {
        engine.state.refresh(car, Sig.values());
    }

    @Override
    public void onReading(Sig sig, Object raw) {
        engine.state.set(sig, raw);
    }

    private void publish() {
        View v = new View(new CarState(engine.state), setup.current(engine.state), engine.busy(),
                engine.track.current() != null);
        view = v;
        Integer gear = v.state.i(Sig.GEAR);
        boolean show = setup.active(Setup.Feature.SWITCH) && gear != null && (gear == Sig.GEAR_P || gear == Sig.GEAR_D);
        main.post(() -> button.update(show, v.preset, v.busy));
    }

    // ---------------------------------------------------------------- for the screens

    public View view() {
        return view;
    }

    public Setup setup() {
        return setup;
    }

    public String result(Setup.Check c) {
        return engine.result(c);
    }

    public String carStatus() {
        return car.status();
    }

    public boolean connected() {
        return car.connected();
    }

    /** Runs something on the car thread. */
    public void command(Consumer<Engine> what) {
        handler.post(() -> {
            what.accept(engine);
            publish();
        });
    }

    public void record(Setup.Code code, Consumer<String> answer) {
        command(e -> {
            String problem = e.record(code);
            main.post(() -> answer.accept(problem));
        });
    }

    public void saveHome(Consumer<Boolean> answer) {
        command(e -> {
            boolean ok = e.saveHome();
            main.post(() -> answer.accept(ok));
        });
    }

    public void testVoice() {
        sounds.speak(java.util.Collections.singletonList(Say.SOUND_TEST));
    }

    public int scanShots() {
        return scanShots;
    }

    public String scan() {
        return scan;
    }

    /** Notes every readable setting with the rear climate off, on and off; then lists what moved. Reads only. */
    public void recordClimate(Runnable done) {
        command(e -> {
            if (shots.size() >= SnapshotDiff.SHOTS) {
                shots.clear();
            }
            shots.add(car.snapshot());
            scanShots = shots.size();
            scan = "Recorded " + shots.size() + " of " + SnapshotDiff.SHOTS;
            if (shots.size() == SnapshotDiff.SHOTS) {
                List<String> moved = SnapshotDiff.switched(shots);
                StringBuilder s = new StringBuilder("Settings read: " + shots.get(0).size() + "\nMoved: " + moved.size());
                append(s, moved);
                scan = s.toString();
            }
            main.post(done);
        });
    }

    public boolean steeringAsked() {
        return engine.steeringAsked();
    }

    private static void append(StringBuilder s, List<String> lines) {
        for (String line : lines.subList(0, Math.min(60, lines.size()))) {
            s.append("\n  ").append(line);
        }
    }

    public String report() {
        return Report.build(this, setup, view, car, sounds.hasOutside(), hasLocationPermission(), scan, logLines());
    }

    public List<String> logLines() {
        synchronized (log) {
            return new ArrayList<>(log);
        }
    }

    // ---------------------------------------------------------------- what the engine asks for

    @Override
    public void speak(List<Say> lines) {
        sounds.speak(lines);
    }

    @Override
    public void chimeOutside() {
        sounds.chimeOutside(setup.chimeLevel());
    }

    @Override
    public void stayAwake(long ms) {
        PowerManager pm = getSystemService(PowerManager.class);
        pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "valet:chime").acquire(ms);
    }

    @Override
    public void log(String line) {
        Log.i(TAG, line);
        synchronized (log) {
            log.addLast(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + line);
            while (log.size() > LOG_LINES) {
                log.removeFirst();
            }
        }
    }

    // ---------------------------------------------------------------- position

    public boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Call again after the permission was granted. */
    public void locate() {
        if (locating || !hasLocationPermission()) {
            return;
        }
        locations = getSystemService(LocationManager.class);
        for (String provider : new String[] {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                locations.requestLocationUpdates(provider, 1_000, 0f, this, thread.getLooper());
                locating = true;
            } catch (SecurityException e) {
                log("No position from " + provider + ": not allowed");
            } catch (RuntimeException e) {
                log("No position from " + provider + ": " + e.getClass().getSimpleName());
            }
        }
    }

    @Override
    public void onLocationChanged(Location l) {
        // A stale fix handed over on starting would be taken for where the car is now.
        long ageMs = (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000;
        if (l.hasAccuracy() && ageMs < 10_000) {
            engine.track.fix(l.getLatitude(), l.getLongitude(), l.getAccuracy(), engine.state.parked());
        }
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
        // called by Android 9; the default method is missing there
    }

    @Override
    public void onProviderEnabled(String provider) {
        // nothing to do: updates resume by themselves
    }

    @Override
    public void onProviderDisabled(String provider) {
        // the position simply becomes unclear, which turns sentry on
    }

    // ---------------------------------------------------------------- the car's software version

    /** App Lab disguises the device's name but not this property. */
    private static String carVersion() {
        try {
            Process p = new ProcessBuilder("getprop", "ro.build.display.id").redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = r.readLine();
                if (line != null && !line.trim().isEmpty()) {
                    return line.trim();
                }
            }
        } catch (java.io.IOException | RuntimeException e) {
            Log.w(TAG, "getprop: " + e);
        }
        return Build.DISPLAY;
    }
}
