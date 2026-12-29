package app.valet;

import android.Manifest;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import com.google.android.material.button.MaterialButton;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import app.valet.core.Engine;
import app.valet.core.OpenItem;
import app.valet.core.Preset;
import app.valet.core.Setup;

/** The whole interface: a list of sections on the left, one page on the right. */
public class MainActivity extends AppCompatActivity {
    enum Page {
        TODAY("Today"), PRESETS("Drive presets"), SENTRY("Sentry"), ALERT("Left open"), CLIMATE("Rear climate"),
        REPORT("Report"), ABOUT("About");

        final String title;

        Page(String title) {
            this.title = title;
        }
    }

    private static final long REFRESH_MS = 500;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final StringBuilder signature = new StringBuilder();
    private Page page = Page.TODAY;
    private String shown = "";
    private String message = "";
    private String reportText;
    private LinearLayout list;
    private LinearLayout content;
    private ScrollView scroll;
    private boolean building;
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            render(false);
            main.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) {
            page = Page.valueOf(saved.getString("page", Page.TODAY.name()));
        }
        LinearLayout root = new LinearLayout(this);
        root.setFitsSystemWindows(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(24), dp(16), dp(24));
        ScrollView left = new ScrollView(this);
        left.addView(list);
        root.addView(left, new LinearLayout.LayoutParams(dp(280), ViewGroup.LayoutParams.MATCH_PARENT));
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(24), dp(32), dp(48));
        scroll = new ScrollView(this);
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        setContentView(root);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("page", page.name());
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Each time, not only the first: a service started in the background may not use location until the app was seen.
        ValetService.start(this);
        ValetService s = ValetService.get();
        if (s != null) {
            s.locate();
        }
        refresh.run();
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(refresh);
        super.onPause();
    }

    void show(Page p) {
        page = p;
        message = "";
        reportText = null;
        scroll.scrollTo(0, 0);
        render(true);
    }

    /** Describes the page twice: first only as text, and builds views only if that text changed. */
    private void render(boolean force) {
        building = false;
        signature.setLength(0);
        signature.append(page);
        page();
        if (!force && signature.toString().equals(shown)) {
            return;
        }
        shown = signature.toString();
        building = true;
        int y = scroll.getScrollY();
        content.removeAllViews();
        sections();
        page();
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private void sections() {
        list.removeAllViews();
        for (Page p : Page.values()) {
            TextView t = text(p.title, R.style.TextAppearance_Valet_Row, p == page ? R.color.text_primary : R.color.text_secondary);
            t.setPadding(dp(20), dp(17), dp(20), dp(17));
            if (p == page) {
                t.setBackgroundResource(R.drawable.bg_card);
                t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            }
            t.setOnClickListener(v -> show(p));
            list.addView(t);
        }
    }

    private void page() {
        heading(page.title);
        if (page == Page.ABOUT) {
            about();
            return;
        }
        ValetService s = ValetService.get();
        if (s == null) {
            note("Starting…");
            return;
        }
        if (page == Page.REPORT) {
            report(s);
            return;
        }
        if (!s.connected()) {
            card("Car not connected", s.carStatus());
        }
        if (!message.isEmpty()) {
            card("", message);
        }
        switch (page) {
            case TODAY:
                today(s);
                break;
            case PRESETS:
                presets(s);
                break;
            case SENTRY:
                sentry(s);
                break;
            case ALERT:
                alert(s);
                break;
            default:
                climate(s);
        }
    }

    // ---------------------------------------------------------------- pages

    private void today(ValetService s) {
        Setup setup = s.setup();
        ValetService.View v = s.view();
        if (setup.versionChanged()) {
            card("The car's software has changed", "Drive presets are paused until the options are recorded again under Drive presets.");
        }
        if (setup.ready(Setup.Feature.PRESETS)) {
            boolean can = !v.busy && (v.state.parked() || setup.active(Setup.Feature.SWITCH));
            card("Now: " + (v.busy ? "changing…" : v.preset == Preset.DAILY ? "Daily" : v.preset == Preset.HIGHWAY ? "Highway" : "neither preset"),
                    "Daily is Eco with regen High. Highway is Eco with regen Low."
                            + (setup.steering() == null ? "" : " Steering: Comfort for Daily, Sport for Highway."),
                    action("Daily", can, () -> s.command(e -> e.choose(Preset.DAILY, false))),
                    action("Highway", can, () -> s.command(e -> e.choose(Preset.HIGHWAY, false))));
        }
        toggle(setup, Setup.Feature.PRESETS, "Daily when I get in", "Set in P each time you sit down. Highway lasts for one drive.");
        toggle(setup, Setup.Feature.SWITCH, "Floating switch button", "Switches Daily and Highway with one tap, also while driving. It waits until you are not braking or turning.");
        if (setup.active(Setup.Feature.SWITCH) && !Settings.canDrawOverlays(this)) {
            card("The button needs permission", "Allow Valet to show over other apps.", action("Allow", true, () ->
                    open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))));
        }
        toggle(setup, Setup.Feature.SENTRY, "Sentry away from home", "Turns on when you shift to P, unless you are home. If the position is unclear, it turns on.");
        toggle(setup, Setup.Feature.ALERT, "Left open alert", "Chimes slowly outside when you walk away from an open door or trunk, until it is closed.");
        toggle(setup, Setup.Feature.CLIMATE, "Rear climate follows the back seats", "On when someone or something is on a back seat, off a minute after all are empty.");
    }

    private void presets(ValetService s) {
        Setup setup = s.setup();
        boolean parked = s.view().state.parked();
        note("Park first. For each option: choose it in the car's own menu, come back here, then tap Record.");
        if (setup.versionChanged()) {
            note("The car's software has changed since these were recorded, so they need recording again.");
        }
        for (Setup.Code c : Setup.Code.values()) {
            Integer code = setup.code(c);
            String name = Setup.label(c);
            card(Character.toUpperCase(name.charAt(0)) + name.substring(1), code == null ? "Not recorded" : "Recorded: 0x" + Integer.toHexString(code),
                    action("Record", parked, () -> s.record(c, problem -> {
                        message = problem == null ? "" : problem;
                        render(true);
                    })));
        }
        boolean ready = setup.codesReady() && parked && !s.view().busy;
        presetTest(s, Preset.HIGHWAY, Setup.Check.PRESET_HIGHWAY, "Low", ready);
        presetTest(s, Preset.DAILY, Setup.Check.PRESET_DAILY, "High", ready);
        String steering = s.result(Setup.Check.STEERING_TEST);
        card("Steering", steering != null ? steering : setup.steering() != null ? "Passed"
                        : "Adds steering to the presets: Comfort for Daily, Sport for Highway. The test changes it, asks you, and puts it back.",
                action("Test", parked && !s.view().busy, () -> s.command(Engine::testSteering)),
                action("Yes, it does", s.steeringAsked(), () -> s.command(e -> e.steeringSeen(true))),
                action("No", s.steeringAsked(), () -> s.command(e -> e.steeringSeen(false))));
        card("Start over", "Forgets the recorded drive options.", action("Clear", true, () -> {
            setup.clearCodes();
            render(true);
        }));
    }

    private void presetTest(ValetService s, Preset p, Setup.Check check, String regen, boolean ready) {
        Setup setup = s.setup();
        String result = s.result(check);
        String name = p == Preset.DAILY ? "Daily" : "Highway";
        boolean followed = "The car followed.".equals(result);
        card("Test " + name, setup.passed(check) ? "Passed" : result == null ? "Sets Eco and regen " + regen + "."
                        : followed ? "The car followed. Does its menu show Eco and " + regen + "?" : result,
                action("Test", ready, () -> s.command(e -> e.testPreset(p))),
                action("Yes, it does", followed && !setup.passed(check), () -> setup.pass(check, true)));
    }

    private void sentry(ValetService s) {
        Setup setup = s.setup();
        if (!s.hasLocationPermission()) {
            card("Location", "Needed to know whether you are home. The position stays in this app; Valet cannot use the internet.",
                    action("Allow", true, () -> requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION}, 1)));
        }
        card("Home", (setup.hasHome() ? "Saved. " : "Not saved. ") + (s.view().position
                        ? "Park at home, then save. In a covered car park the last good position before the entrance is used."
                        : "No good position yet. Drive outside for a minute with Valet running, then park at home."),
                action("Save this place as home", s.view().position && s.view().state.parked(), () -> s.saveHome(ok -> {
                    message = ok ? "" : "No good position. Nothing was saved.";
                    render(true);
                })),
                action("Delete", setup.hasHome(), setup::forgetHome));
        card("Home is within " + setup.radius() + " m", "Make it wider if sentry turns on at home.",
                action("− 50", setup.radius() > Setup.MIN_RADIUS, () -> setup.setRadius(setup.radius() - 50)),
                action("+ 50", setup.radius() < Setup.MAX_RADIUS, () -> setup.setRadius(setup.radius() + 50)));
        String result = s.result(Setup.Check.SENTRY_TEST);
        card("Test sentry", result != null ? result : setup.passed(Setup.Check.SENTRY_TEST) ? "Passed"
                        : "Switches it and puts it back as it was. In P only.",
                action("Test", s.view().state.parked() && !s.view().busy, () -> s.command(Engine::testSentry)));
    }

    private void alert(ValetService s) {
        Setup setup = s.setup();
        note("Open and close each one once with Valet running. Only those seen both open and closed are watched, "
                + "so check that the right name changes.");
        StringBuilder items = new StringBuilder();
        for (OpenItem item : OpenItem.values()) {
            Boolean open = item.open(s.view().state);
            items.append(items.length() == 0 ? "" : "\n").append(label(item)).append(": ")
                    .append(open == null ? "no reading" : open ? "open" : "closed").append(proof(setup, item.name()));
        }
        card("Watched", items.toString());
        card("Voice inside", setup.passed(Setup.Check.SOUND_INSIDE) ? "Passed" : "Play it, then answer.",
                action("Play", true, s::testVoice), heard(setup, Setup.Check.SOUND_INSIDE, true), heard(setup, Setup.Check.SOUND_INSIDE, false));
        card("Chime outside", setup.passed(Setup.Check.SOUND_OUTSIDE) ? "Passed" : "Open your door and listen outside.",
                action("Play", true, () -> s.command(e -> s.chimeOutside())), heard(setup, Setup.Check.SOUND_OUTSIDE, true), heard(setup, Setup.Check.SOUND_OUTSIDE, false));
        String locked = s.result(Setup.Check.SOUND_LOCKED);
        card("Chime after locking", setup.passed(Setup.Check.SOUND_LOCKED) ? "Passed" : locked != null ? locked
                        : "Finds out whether the outside speaker still works once the car is locked. Needed for the chime when you lock.",
                action("Start", true, () -> s.command(e -> e.armLockTest(android.os.SystemClock.elapsedRealtime()))),
                heard(setup, Setup.Check.SOUND_LOCKED, true), heard(setup, Setup.Check.SOUND_LOCKED, false));
        boolean unlocked = setup.unlockedReminder();
        card("Still unlocked: " + (unlocked ? "on" : "off"), "Two chimes if the car is not locked a minute after everybody got out. "
                        + "Not at home, and not while a back seat is taken." + (setup.hasHome() ? "" : "\nWaiting for home: save it under Sentry."),
                action(unlocked ? "Turn off" : "Turn on", true, () -> setup.setUnlockedReminder(!unlocked)));
        String[] levels = {"soft", "medium", "loud"};
        card("Chime volume: " + levels[setup.chimeLevel() - 1], "Applies outside only.",
                action("−", setup.chimeLevel() > 1, () -> setup.setChimeLevel(setup.chimeLevel() - 1)),
                action("+", setup.chimeLevel() < 3, () -> setup.setChimeLevel(setup.chimeLevel() + 1)));
    }

    private Action heard(Setup setup, Setup.Check c, boolean yes) {
        return action(yes ? "I heard it" : "I did not", setup.passed(c) != yes, () -> setup.pass(c, yes));
    }

    private void climate(ValetService s) {
        Setup setup = s.setup();
        Boolean taken = s.view().state.rearOccupied();
        card("Back seats", (taken == null ? "No reading" : taken ? "Taken" : "Empty") + proof(setup, Setup.REAR)
                + "\nPress firmly on a back seat, or put your bag or child seat there, to see whether the car notices.");
        String result = s.result(Setup.Check.CLIMATE_BLOWS);
        boolean parked = s.view().state.parked();
        boolean asked = result != null && result.startsWith("On for");
        card("Test rear climate", result != null ? result : setup.passed(Setup.Check.CLIMATE_BLOWS) ? "Passed"
                        : "Switches it on for 30 seconds so that you can feel for air in the back.",
                action("Test", parked && !s.view().busy && !asked, () -> s.command(e -> e.testClimate(android.os.SystemClock.elapsedRealtime()))),
                action("Air is blowing", asked, () -> s.command(e -> e.climateFelt(true))),
                action("Nothing", asked, () -> s.command(e -> e.climateFelt(false))));
        String[] next = {"off", "on", "off again"};
        card("If nothing blows", "Set the rear climate in the car's own menu to off, on, then off again, tapping Record after each. "
                        + "Valet lists what moved, for the report.\n" + s.scan(),
                action("Record " + next[s.scanShots() % 3], parked, () -> s.recordClimate(() -> render(true))));
    }

    private static String proof(Setup setup, String what) {
        return setup.proven(what) ? "  ✓" : setup.saw(what, true) || setup.saw(what, false) ? "  (seen one way only)" : "";
    }

    static String label(OpenItem item) {
        switch (item) {
            case DRIVER_DOOR:
                return "Your door";
            case PASSENGER_DOOR:
                return "Front passenger door";
            case REAR_LEFT_DOOR:
                return "Rear left door";
            case REAR_RIGHT_DOOR:
                return "Rear right door";
            default:
                return "Trunk";
        }
    }

    private void report(ValetService s) {
        if (reportText == null) {
            reportText = s.report();
        }
        note("Everything Valet has found on this car. It leaves out where you are and where home is, but the log shows "
                + "times and whether you parked at home or away.");
        card("", "", action("Save to Downloads", true, () -> save(reportText)), action("Refresh", true, () -> {
            reportText = s.report();
            render(true);
        }));
        note(reportText);
    }

    private void about() {
        card("Valet " + BuildConfig.VERSION_NAME, "An independent, experimental app for the Zeekr 7X. Not made or approved by Zeekr. "
                + "It has no internet permission.");
        card("Thanks to dts88", "Based on Zeekr Shortcut by dts88 (https://github.com/dts88/zeekr-shortcut-car)\n\n"
                + "Found how to control sentry and the rear climate, how to reach the outside speaker, and to read back every change.");
        card("Thanks to nagy592", "ZeekCommand by nagy592 (https://github.com/nagy592/ZeekCommand)\n\n"
                + "The idea for this app, and the regen, door, lock and back seat readings.");
        note(asset("NOTICE.md"));
        note(asset("LICENSE"));
    }

    // ---------------------------------------------------------------- actions

    private void save(String text) {
        if (Build.VERSION.SDK_INT < 29) {
            Toast.makeText(this, "Not possible on this Android version. Photograph the page instead.", Toast.LENGTH_LONG).show();
            return;
        }
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, "valet-report.txt");
        v.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        String answer = "Could not save. Photograph the page instead.";
        try {
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri != null) {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out != null) {
                        out.write(text.getBytes(StandardCharsets.UTF_8));
                        answer = "Saved in Downloads as valet-report.txt";
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            answer = "Could not save (" + e.getClass().getSimpleName() + "). Photograph the page instead.";
        }
        Toast.makeText(this, answer, Toast.LENGTH_LONG).show();
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            Toast.makeText(this, "This head unit has no such settings page.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        ValetService s = ValetService.get();
        if (s != null) {
            s.locate();
        }
    }

    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n = in.read(b); n > 0; n = in.read(b)) {
                out.write(b, 0, n);
            }
            return out.toString("UTF-8");
        } catch (IOException e) {
            return name + " is missing from this build.";
        }
    }

    // ---------------------------------------------------------------- building blocks

    private static final class Action {
        final String label;
        final boolean enabled;
        final Runnable run;

        Action(String label, boolean enabled, Runnable run) {
            this.label = label;
            this.enabled = enabled;
            this.run = run;
        }
    }

    private static Action action(String label, boolean enabled, Runnable run) {
        return new Action(label, enabled, run);
    }

    private void heading(String s) {
        if (building) {
            add(text(s, R.style.TextAppearance_Valet_Title, R.color.text_primary), 16);
        }
    }

    private void note(String s) {
        signature.append(s);
        if (building) {
            add(text(s, R.style.TextAppearance_Valet_Caption, R.color.text_secondary), 16);
        }
    }

    private void card(String title, String body, Action... actions) {
        signature.append('|').append(title).append('|').append(body);
        for (Action a : actions) {
            signature.append(a.label).append(a.enabled);
        }
        if (!building) {
            return;
        }
        LinearLayout box = box();
        if (!title.isEmpty()) {
            box.addView(text(title, R.style.TextAppearance_Valet_Row, R.color.text_primary));
        }
        if (!body.isEmpty()) {
            TextView b = text(body, R.style.TextAppearance_Valet_Caption, R.color.text_secondary);
            b.setPadding(0, dp(4), 0, 0);
            box.addView(b);
        }
        if (actions.length > 0) {
            LinearLayout row = new LinearLayout(this);
            row.setPadding(0, title.isEmpty() && body.isEmpty() ? 0 : dp(14), 0, 0);
            for (Action a : actions) {
                MaterialButton button = new MaterialButton(new androidx.appcompat.view.ContextThemeWrapper(this,
                        R.style.Theme_Valet), null, com.google.android.material.R.attr.materialButtonStyle);
                button.setText(a.label);
                button.setAllCaps(false);
                button.setTextAppearance(R.style.TextAppearance_Valet_Body);
                button.setTextColor(getColor(R.color.text_primary));
                button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.surface)));
                button.setCornerRadius(dp(10));
                button.setMinHeight(dp(56));
                button.setEnabled(a.enabled);
                button.setAlpha(a.enabled ? 1f : 0.4f);
                button.setOnClickListener(v -> {
                    a.run.run();
                    render(false);
                });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                p.setMarginEnd(dp(12));
                row.addView(button, p);
            }
            box.addView(row);
        }
        add(box, 12);
    }

    private void toggle(Setup setup, Setup.Feature f, String title, String body) {
        boolean ready = setup.ready(f);
        boolean on = setup.active(f);
        String under = ready ? body : body + "\nNot ready: " + missing(setup, f);
        signature.append('|').append(title).append(under).append(on);
        if (!building) {
            return;
        }
        LinearLayout box = box();
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(title, R.style.TextAppearance_Valet_Row, R.color.text_primary));
        TextView b = text(under, R.style.TextAppearance_Valet_Caption, R.color.text_secondary);
        b.setPadding(0, dp(4), 0, 0);
        words.addView(b);
        box.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        SwitchCompat sw = new SwitchCompat(this);
        sw.setContentDescription(title);
        sw.setChecked(on);
        sw.setEnabled(ready);
        sw.setAlpha(ready ? 1f : 0.4f);
        sw.setOnCheckedChangeListener((v, want) -> {
            setup.want(f, want);
            render(false);
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(56));
        p.setMarginStart(dp(20));
        box.addView(sw, p);
        add(box, 12);
    }

    private static String missing(Setup setup, Setup.Feature f) {
        switch (f) {
            case PRESETS:
                return setup.codesReady() ? "run both tests under Drive presets." : "record the options under Drive presets.";
            case SWITCH:
                return setup.ready(Setup.Feature.PRESETS) ? "check the voice under Left open." : "finish Drive presets first.";
            case SENTRY:
                return setup.hasHome() ? "run the test under Sentry." : "save your home under Sentry.";
            case ALERT:
                return "finish the checks under Left open.";
            default:
                return "finish the checks under Rear climate.";
        }
    }

    private LinearLayout box() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.bg_card);
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        return box;
    }

    private TextView text(String s, int style, int color) {
        TextView t = new TextView(this);
        t.setTextAppearance(style);
        t.setTextColor(getColor(color));
        t.setText(s);
        return t;
    }

    private void add(View v, int below) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = dp(below);
        content.addView(v, p);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
