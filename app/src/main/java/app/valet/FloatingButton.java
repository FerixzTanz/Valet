package app.valet;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The profile button over other apps, drawn like Veil's moon. Tap it and a horizontal bar of profiles opens just above
 * it; tap a profile to apply it, or tap anywhere else to close. When Adaptive drive mode is on, an "Auto" chip leads the
 * bar: it is lit while Adaptive is in charge, and tapping it hands speed control back after a manual pick. Grey on the
 * default profile, orange otherwise. To move it, the app calls {@link #armMove()}, then the next drag repositions it and
 * it stays where you drop it.
 */
final class FloatingButton {
    private static final long BADGE_MS = 1_500;

    private final Context base;
    private Context context;
    private final Pick onPick;
    private final Runnable onAuto;
    private final WindowManager windows;
    private final SharedPreferences place;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable hideBadge = this::hideBadge;

    /** The circle and its badge; package-private for the drawing test. */
    LinearLayout view;
    private ImageView icon;
    private TextView badge;
    private WindowManager.LayoutParams params;
    private FrameLayout bar;
    private final List<TextView> pills = new ArrayList<>();

    private List<String> names = new ArrayList<>();
    private int current = -1;
    private int defaultIndex;
    private int circleX;
    private boolean moveArmed;
    private boolean adaptiveOn;
    private boolean adaptivePaused;

    interface Pick {
        void onPick(int slot);
    }

    FloatingButton(Context context, Pick onPick, Runnable onAuto) {
        this.base = context;
        this.onPick = onPick;
        this.onAuto = onAuto;
        this.windows = context.getSystemService(WindowManager.class);
        this.place = context.getSharedPreferences("button", Context.MODE_PRIVATE);
        // Draw from a context built for the current configuration, so day/night colours resolve correctly even
        // though a service's base context does not always pick up a night-mode change.
        this.context = context.createConfigurationContext(context.getResources().getConfiguration());
    }

    /** The system handed the service a new configuration (e.g. day/night): rebuild from it so colours follow. */
    void applyConfig(Configuration config) {
        context = base.createConfigurationContext(config);
        hide();
    }

    void update(boolean show, List<String> names, int current, int defaultIndex, boolean busy,
            boolean adaptiveOn, boolean adaptivePaused) {
        this.adaptiveOn = adaptiveOn;
        this.adaptivePaused = adaptivePaused;
        if (!show || !Settings.canDrawOverlays(context)) {
            hide();
            return;
        }
        boolean fresh = view == null;
        if (fresh && !attach()) {
            return;
        }
        boolean changed = current != this.current;
        this.names = names;
        this.defaultIndex = defaultIndex;
        icon.setImageTintList(ColorStateList.valueOf(context.getColor(
                current >= 0 && current != defaultIndex ? R.color.energy : R.color.text_secondary)));
        icon.setImageAlpha(busy ? 150 : 255);
        if (!busy && !fresh && changed && current >= 0 && current < names.size()) {
            showBadge(names.get(current));
        }
        if (!busy || fresh) {
            this.current = current;
        }
    }

    /** The next drag on the button moves it instead of picking a profile. */
    void armMove() {
        moveArmed = true;
        if (icon != null) {
            view.animate().scaleX(1.15f).scaleY(1.15f).setDuration(120).start();
        }
    }

    void hide() {
        main.removeCallbacks(hideBadge);
        closeBar();
        if (view != null) {
            try {
                windows.removeView(view);
            } catch (RuntimeException e) {
                Log.w("Valet", "button: " + e);
            }
            view = null;
        }
    }

    private boolean attach() {
        int size = size();
        LinearLayout box = new LinearLayout(context);
        box.setGravity(Gravity.CENTER_VERTICAL);
        icon = new ImageView(context);
        icon.setBackgroundResource(R.drawable.bg_button);
        icon.setImageResource(R.drawable.ic_road);
        icon.setPadding(dp(14), dp(14), dp(14), dp(14));
        box.addView(icon, new LinearLayout.LayoutParams(size, size));
        badge = new TextView(context);
        badge.setTextAppearance(R.style.TextAppearance_Valet_Row);
        badge.setTextColor(context.getColor(R.color.text_primary));
        badge.setBackgroundResource(R.drawable.bg_button_badge);
        badge.setPadding(dp(12), dp(6), dp(12), dp(6));
        badge.setVisibility(View.GONE);
        box.addView(badge, badgeParams(true));
        params = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        Point screen = realScreen();
        // Same resting place as Veil's moon: bottom-right, clear of the edges.
        int defX = screen.x - size - dp(24);
        int defY = screen.y - size - dp(96);
        circleX = Dock.clamp(place.getInt("x", defX), 0, screen.x - size);
        params.x = circleX;
        params.y = Dock.clamp(place.getInt("y", defY), 0, screen.y - size);
        touch(box);
        try {
            windows.addView(box, params);
        } catch (RuntimeException e) {
            Log.w("Valet", "button: " + e);
            return false;
        }
        view = box;
        return true;
    }

    private LinearLayout.LayoutParams badgeParams(boolean right) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(right ? dp(8) : 0, 0, right ? 0 : dp(8), 0);
        return p;
    }

    void showBadge(String text) {
        badge.setText(text);
        badge.setVisibility(View.VISIBLE);
        boolean right = circleX + size() / 2 < realScreen().x / 2;
        view.removeView(badge);
        view.addView(badge, right ? 1 : 0, badgeParams(right));
        badge.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        params.x = right ? circleX : circleX - badge.getMeasuredWidth() - dp(8);
        windows.updateViewLayout(view, params);
        main.removeCallbacks(hideBadge);
        main.postDelayed(hideBadge, BADGE_MS);
    }

    private void hideBadge() {
        if (view != null && badge.getVisibility() != View.GONE) {
            badge.setVisibility(View.GONE);
            params.x = circleX;
            windows.updateViewLayout(view, params);
        }
    }

    private int size() {
        return context.getResources().getDimensionPixelSize(R.dimen.button_size);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void touch(View v) {
        int slop = ViewConfiguration.get(context).getScaledTouchSlop();
        float[] down = new float[2];
        int[] from = new int[2];
        boolean[] moved = new boolean[1];
        v.setOnTouchListener((self, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    from[0] = params.x;
                    from[1] = params.y;
                    moved[0] = false;
                    hideBadge();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - down[0];
                    float dy = e.getRawY() - down[1];
                    if (moveArmed) {
                        Point screen = realScreen();
                        params.x = Dock.clamp(from[0] + (int) dx, 0, screen.x - size());
                        params.y = Dock.clamp(from[1] + (int) dy, 0, screen.y - size());
                        circleX = params.x;
                        windows.updateViewLayout(self, params);
                    } else if (Math.hypot(dx, dy) > slop) {
                        moved[0] = true;
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (moveArmed) {
                        moveArmed = false;
                        self.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                        settle();
                    } else if (e.getActionMasked() == MotionEvent.ACTION_UP && !moved[0]) {
                        toggleBar();
                    }
                    return true;
                default:
                    return true;
            }
        });
    }

    /** Drop it where it lies, only kept on screen — no edge snap, like Veil's moon. */
    private void settle() {
        Point screen = realScreen();
        circleX = Dock.clamp(params.x, 0, screen.x - size());
        params.x = circleX;
        params.y = Dock.clamp(params.y, 0, screen.y - size());
        windows.updateViewLayout(view, params);
        place.edit().putInt("x", circleX).putInt("y", params.y).apply();
    }

    /** The whole panel, not the app's content area, so the button can sit flush to the real edges like Veil's moon. */
    private Point realScreen() {
        Point p = new Point();
        try {
            windows.getDefaultDisplay().getRealSize(p);
        } catch (RuntimeException e) {
            p.x = 0;
            p.y = 0;
        }
        if (p.x <= 0 || p.y <= 0) {
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            p.x = dm.widthPixels;
            p.y = dm.heightPixels;
        }
        return p;
    }

    private int centreX() {
        return circleX + size() / 2;
    }

    // ------------------------------------------------------------- the profile bar

    private void toggleBar() {
        if (bar != null) {
            closeBar();
        } else {
            openBar();
        }
    }

    /** A horizontal row of profiles just above the button: tap one to set it, tap anywhere else to close. */
    private void openBar() {
        closeBar();
        if (names.isEmpty()) {
            return;
        }
        int energy = context.getColor(R.color.energy);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClickable(true); // a tap on the bar itself must not fall through and close it
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        row.setElevation(dp(10));
        GradientDrawable panel = new GradientDrawable();
        panel.setCornerRadius(dp(22));
        panel.setColor(context.getColor(R.color.overlay_button)); // same material as the button; shades day/night
        panel.setStroke(dp(1), context.getColor(R.color.line));
        row.setBackground(panel);

        pills.clear();
        // When Adaptive is on, "Auto" leads the bar: lit while it is driving, bare once a manual pick has paused it.
        boolean autoDriving = adaptiveOn && !adaptivePaused;
        if (adaptiveOn) {
            addPill(row, pill("Auto", autoDriving, energy, onAuto));
        }
        for (int i = 0; i < names.size(); i++) {
            // The current profile is filled, unless Adaptive is driving — then only Auto is lit.
            boolean cur = i == current && !autoDriving;
            final int slot = i;
            addPill(row, pill(names.get(i), cur, energy, () -> onPick.onPick(slot)));
        }

        // Centred over the button and above it, but lifted clear of the strip the car draws its own controls in
        // (climate, nav) along the bottom, so the bar is never left hidden behind them when the button is parked
        // low. It flips below the button only when there is no room above at all (button near the very top).
        Point screen = realScreen();
        row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int rowW = row.getMeasuredWidth();
        int rowH = row.getMeasuredHeight();
        int left = Dock.clamp(centreX() - rowW / 2, dp(8), Math.max(dp(8), screen.x - rowW - dp(8)));
        int gap = dp(12);
        int top = params.y - rowH - gap;
        if (top < dp(8)) {
            top = params.y + size() + gap;
        } else {
            int bottomStrip = Math.max(dp(120), screen.y / 6);
            int highest = screen.y - bottomStrip - rowH;
            if (top > highest) {
                top = Math.max(dp(8), highest);
            }
        }

        bar = new FrameLayout(context);
        bar.setOnClickListener(v -> closeBar()); // a tap anywhere off the row closes the bar
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = left;
        rlp.topMargin = top;
        bar.addView(row, rlp);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        try {
            windows.addView(bar, lp);
        } catch (RuntimeException e) {
            Log.w("Valet", "bar: " + e);
            bar = null;
        }
    }

    /** One chip in the bar: filled and bold when highlighted, bare otherwise; closes the bar then runs its action. */
    private TextView pill(String text, boolean highlighted, int energy, Runnable onClick) {
        TextView pill = new TextView(context);
        pill.setText(text);
        pill.setTextAppearance(R.style.TextAppearance_Valet_Row);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(22), dp(12), dp(22), dp(12));
        GradientDrawable chip = new GradientDrawable();
        chip.setCornerRadius(dp(15));
        chip.setColor(highlighted ? energy : 0x00000000);
        pill.setBackground(chip);
        // Full-strength text in both states: the chosen one on orange, the rest plain, never faded.
        pill.setTextColor(context.getColor(highlighted ? R.color.on_energy : R.color.text_primary));
        pill.setTypeface(Typeface.DEFAULT, highlighted ? Typeface.BOLD : Typeface.NORMAL);
        pill.setOnClickListener(v -> {
            closeBar();
            onClick.run();
        });
        return pill;
    }

    private void addPill(LinearLayout row, TextView pill) {
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!pills.isEmpty()) {
            plp.leftMargin = dp(4);
        }
        row.addView(pill, plp);
        pills.add(pill);
    }

    private void closeBar() {
        if (bar != null) {
            try {
                windows.removeView(bar);
            } catch (RuntimeException e) {
                Log.w("Valet", "bar: " + e);
            }
            bar = null;
            pills.clear();
        }
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
