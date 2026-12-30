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
import android.widget.EditText;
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
import java.util.List;

import app.valet.core.OpenItem;
import app.valet.core.Profile;
import app.valet.core.Profiles;
import app.valet.core.Setup;
import app.valet.core.Sig;

/** The whole interface: a list of sections on the left, one page on the right. */
public class MainActivity extends AppCompatActivity {
    enum Page {
        TODAY("Today"), PROFILES("Profiles"), SENTRY("Sentry"), ALERT("Left open"), REPORT("Report"), ABOUT("About");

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
            case PROFILES:
                profiles(s);
                break;
            case SENTRY:
                sentry(s);
                break;
            default:
                alert(s);
        }
    }

    // ---------------------------------------------------------------- pages

    private void today(ValetService s) {
        Setup setup = s.setup();
        Profiles profiles = s.profiles();
        ValetService.View v = s.view();
        if (!setup.codesTrusted()) {
            card("The car's software has changed", "It is now " + setup.carVersion() + ". The drive settings are paused in case "
                    + "their codes changed. Check a profile applies correctly in Park, then confirm.",
                    action("I've checked, trust this version", true, () -> {
                        setup.trustThisVersion();
                        render(true);
                    }));
        }
        List<String> names = profiles.names();
        String nowName = v.profileIndex >= 0 && v.profileIndex < names.size() ? names.get(v.profileIndex) : "neither";
        boolean can = !v.busy && setup.codesTrusted() && (v.state.parked() || setup.active(Setup.Feature.BUTTON));
        Action[] picks = new Action[names.size()];
        for (int i = 0; i < names.size(); i++) {
            int slot = i;
            picks[i] = action(names.get(i), can, () -> s.command(e -> e.apply(slot, false)));
        }
        card("Now: " + (v.busy ? "changing…" : nowName), "Tap a profile to set it now.", picks);
        toggle(setup, Setup.Feature.DRIVE_ENTRY, "Set my default profile when I get in",
                "Applied in P each time you sit down. Any profile you pick lasts for that drive.");
        toggle(setup, Setup.Feature.ADAPTIVE, "Adaptive drive mode",
                "Picks Daily at town speeds and Highway on the open road, by how fast you are going. "
                        + "Pick a profile by hand and it pauses until your next drive.");
        if (setup.active(Setup.Feature.ADAPTIVE)) {
            adaptiveTuning(setup);
        }
        toggle(setup, Setup.Feature.BUTTON, "Floating profile button",
                "Tap it and your profiles show in a bar above it; tap one. It waits until you are not braking or turning.");
        if (setup.active(Setup.Feature.BUTTON) && !Settings.canDrawOverlays(this)) {
            card("The button needs permission", "Allow Valet to show over other apps.", action("Allow", true, () ->
                    open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))));
        }
        toggle(setup, Setup.Feature.SENTRY, "Sentry away from home", "Turns on when you shift to P, unless you are home. If the position is unclear, it turns on.");
        toggle(setup, Setup.Feature.ALERT, "Left open alert", "Chimes slowly outside when you walk away from an open door or trunk, until it is closed.");
        toggle(setup, Setup.Feature.CLIMATE, "Rear climate follows the back seats", "On when someone or something is on a back seat, off a minute after all are empty.");
    }

    private void adaptiveTuning(Setup setup) {
        int up = setup.adaptiveUp();
        int down = setup.adaptiveDown();
        card("Highway above " + up + " km/h", "Engages once you hold above this speed.",
                action("− 5", up - 5 >= Setup.ADAPT_UP_MIN, () -> {
                    setup.setAdaptiveUp(up - 5);
                    render(true);
                }),
                action("+ 5", up + 5 <= Setup.ADAPT_UP_MAX, () -> {
                    setup.setAdaptiveUp(up + 5);
                    render(true);
                }));
        card("Daily below " + down + " km/h", "Comes back once you hold below this speed. Set it low to stay in Highway through traffic.",
                action("− 5", down - 5 >= Setup.ADAPT_DOWN_MIN, () -> {
                    setup.setAdaptiveDown(down - 5);
                    render(true);
                }),
                action("+ 5", down + 5 <= up - Setup.ADAPT_GAP, () -> {
                    setup.setAdaptiveDown(down + 5);
                    render(true);
                }));
    }

    private void profiles(ValetService s) {
        Setup setup = s.setup();
        Profiles profiles = s.profiles();
        boolean trusted = setup.codesTrusted();
        note("Daily and Highway are permanent anchors for Adaptive drive mode — you can change their recipes but not "
                + "rename or remove them. Add up to two of your own. Each sets drive mode, regen and steering; the "
                + "values are the ones confirmed on your car.");
        int def = profiles.defaultIndex();
        int count = profiles.count();
        for (int i = 0; i < count; i++) {
            int slot = i;
            Profile p = profiles.get(i);
            boolean anchor = Profiles.isPermanent(i);
            card(p.name + (i == def ? "   ✓ default" : "") + (anchor ? "   · anchor" : ""), p.summary(),
                    action("Drive: " + p.drive.label, trusted, () -> {
                        profiles.set(slot, p.withDrive(Profile.next(p.drive, Profile.Drive.values())));
                        render(true);
                    }),
                    action("Regen: " + p.regen.label, trusted, () -> {
                        profiles.set(slot, p.withRegen(Profile.next(p.regen, Profile.Regen.values())));
                        render(true);
                    }),
                    action("Steer: " + p.steer.label, trusted, () -> {
                        profiles.set(slot, p.withSteer(Profile.next(p.steer, Profile.Steer.values())));
                        render(true);
                    }));
            card("", "", action("Rename", !anchor, () -> rename(profiles, slot)),
                    action("Make default", i != def, () -> {
                        profiles.setDefault(slot);
                        render(true);
                    }),
                    action("Remove", !anchor, () -> {
                        profiles.remove(slot);
                        render(true);
                    }));
        }
        if (count < Profiles.MAX) {
            card("Add a profile", "Up to two of your own, on top of Daily and Highway.", action("Add", true, () -> {
                profiles.add();
                render(true);
            }));
        }
        card("Move the button", "Tap, then drag the floating button where you want it. It stays where you drop it.",
                action("Reposition", setup.active(Setup.Feature.BUTTON) && Settings.canDrawOverlays(this), s::repositionButton));
    }

    private void rename(Profiles profiles, int slot) {
        EditText field = new EditText(this);
        field.setText(profiles.get(slot).name);
        field.setSingleLine(true);
        new android.app.AlertDialog.Builder(this, R.style.Theme_Valet)
                .setTitle("Profile name")
                .setView(field)
                .setPositiveButton("Save", (d, w) -> {
                    String name = field.getText().toString().trim();
                    if (!name.isEmpty()) {
                        profiles.set(slot, profiles.get(slot).withName(name));
                    }
                    render(true);
                })
                .setNegativeButton("Cancel", null)
                .show();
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
                action("Delete", setup.hasHome(), () -> {
                    setup.forgetHome();
                    render(true);
                }));
        card("Home is within " + setup.radius() + " m", "Make it wider if sentry turns on at home.",
                action("− 50", setup.radius() > Setup.MIN_RADIUS, () -> setup.setRadius(setup.radius() - 50)),
                action("+ 50", setup.radius() < Setup.MAX_RADIUS, () -> setup.setRadius(setup.radius() + 50)));
    }

    private void alert(ValetService s) {
        Setup setup = s.setup();
        note("Doors and trunk only. Turn it on under Today. A voice names what is open as you leave; the chime is outside.");
        StringBuilder items = new StringBuilder();
        for (OpenItem item : OpenItem.values()) {
            Boolean open = item.open(s.view().state);
            items.append(items.length() == 0 ? "" : "\n").append(label(item)).append(": ")
                    .append(open == null ? "no reading" : open ? "open" : "closed");
        }
        card("What it reads now", items.toString());
        card("Voice inside", "A test of the cabin voice.", action("Play", true, s::testVoice));
        card("Chime outside", "A test of the outside speaker.", action("Play", true, s::chimeOutside));
        String[] levels = {"soft", "medium", "loud"};
        card("Chime volume: " + levels[setup.chimeLevel() - 1], "Applies outside only.",
                action("−", setup.chimeLevel() > 1, () -> setup.setChimeLevel(setup.chimeLevel() - 1)),
                action("+", setup.chimeLevel() < 3, () -> setup.setChimeLevel(setup.chimeLevel() + 1)));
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
                + "The idea for this app, and the regen, door and back seat readings.");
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
        String under = ready ? body : body + "\nNot ready: " + missing(f);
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

    private static String missing(Setup.Feature f) {
        switch (f) {
            case DRIVE_ENTRY:
            case BUTTON:
            case ADAPTIVE:
                return "the car software changed; confirm it on Today.";
            case SENTRY:
                return "save your home under Sentry.";
            default:
                return "";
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
