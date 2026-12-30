package app.valet;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.valet.core.Preset;

/**
 * The switch button over other apps, drawn like Veil's moon: a small round button, orange while Highway is on and
 * grey for Daily. Like Veil's: a tap switches, and to move it you press and hold, then drag; on release it snaps to the
 * nearer side. After a change the name shows beside it for a moment. Main thread only.
 */
final class FloatingButton {
    private static final long BADGE_MS = 1_500;

    private final Context context;
    private final Runnable onTap;
    private final WindowManager windows;
    private final SharedPreferences place;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable hideBadge = this::hideBadge;
    /** The circle and its badge; package-private for the drawing test. */
    LinearLayout view;
    private ImageView icon;
    private TextView badge;
    private WindowManager.LayoutParams params;
    /** Left edge of the circle, wherever the badge is. */
    private int circleX;
    private Preset shown;
    private boolean wasBusy;

    FloatingButton(Context context, Runnable onTap) {
        this.context = context;
        this.onTap = onTap;
        this.windows = context.getSystemService(WindowManager.class);
        this.place = context.getSharedPreferences("button", Context.MODE_PRIVATE);
    }

    void update(boolean show, Preset preset, boolean busy) {
        if (!show || !Settings.canDrawOverlays(context)) {
            hide();
            return;
        }
        boolean fresh = view == null;
        if (fresh && !attach()) {
            return;
        }
        if (fresh || preset != shown || busy != wasBusy) {
            icon.setImageTintList(ColorStateList.valueOf(context.getColor(
                    preset == Preset.HIGHWAY ? R.color.energy : R.color.text_secondary)));
            // Faint while changing, and when the car is in neither preset.
            icon.setImageAlpha(busy || preset == null ? 110 : 255);
            view.setContentDescription(preset == Preset.HIGHWAY ? "Switch to Daily" : "Switch to Highway");
        }
        if (!busy && !fresh && preset != null && preset != shown) {
            showBadge(preset == Preset.HIGHWAY ? "Highway" : "Daily");
        }
        if (!busy || fresh) {
            shown = preset;
        }
        wasBusy = busy;
    }

    void hide() {
        main.removeCallbacks(hideBadge);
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
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        int margin = dp(Dock.MARGIN_DP);
        boolean right = place.getBoolean("right", true);
        circleX = right ? screen.widthPixels - size - margin : margin;
        params.x = circleX;
        params.y = Dock.clamp(place.getInt("y", dp(300)), 0, screen.heightPixels - size);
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

    /** The name opens towards the middle of the screen, and the circle itself stays where it is. */
    void showBadge(String text) {
        badge.setText(text);
        badge.setVisibility(View.VISIBLE);
        boolean right = circleX + size() / 2 < context.getResources().getDisplayMetrics().widthPixels / 2;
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
        long holdMs = 350;
        int slop = ViewConfiguration.get(context).getScaledTouchSlop();
        float[] down = new float[2];
        int[] from = new int[2];
        boolean[] armed = new boolean[1];
        boolean[] moved = new boolean[1];
        Runnable arm = () -> {
            armed[0] = true;
            v.animate().scaleX(1.15f).scaleY(1.15f).setDuration(120).start();
        };
        v.setOnClickListener(x -> onTap.run());
        v.setOnTouchListener((self, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    hideBadge();
                    from[0] = params.x;
                    from[1] = params.y;
                    armed[0] = false;
                    moved[0] = false;
                    main.postDelayed(arm, holdMs);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - down[0];
                    float dy = e.getRawY() - down[1];
                    if (!armed[0]) {
                        // A swipe before the hold is neither a tap nor a move: it is ignored, so the button stays put.
                        if (Math.hypot(dx, dy) > slop) {
                            main.removeCallbacks(arm);
                        }
                        return true;
                    }
                    moved[0] = true;
                    DisplayMetrics screen = context.getResources().getDisplayMetrics();
                    params.x = Dock.clamp(from[0] + (int) dx, 0, screen.widthPixels - size());
                    params.y = Dock.clamp(from[1] + (int) dy, 0, screen.heightPixels - size());
                    circleX = params.x;
                    windows.updateViewLayout(self, params);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    main.removeCallbacks(arm);
                    if (armed[0]) {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                        DisplayMetrics screen = context.getResources().getDisplayMetrics();
                        boolean right = Dock.onRight(params.x, size(), screen.widthPixels);
                        circleX = Dock.snapX(params.x + size() / 2, size(), screen.widthPixels, dp(Dock.MARGIN_DP));
                        params.x = circleX;
                        windows.updateViewLayout(self, params);
                        place.edit().putBoolean("right", right).putInt("y", params.y).apply();
                    } else if (!moved[0] && e.getActionMasked() == MotionEvent.ACTION_UP) {
                        self.performClick();
                    }
                    return true;
                default:
                    return true;
            }
        });
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
