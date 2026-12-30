package app.valet;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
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
 * The profile button over other apps, drawn like Veil's moon. Press and the profiles fan out towards the screen; slide
 * onto one and let go to apply it; let go on the button to cancel. Grey on the default profile, orange otherwise. To
 * move it, the app calls {@link #armMove()}, then the next drag repositions it and it snaps to the nearer edge.
 */
final class FloatingButton {
    private static final long BADGE_MS = 1_500;

    private final Context context;
    private final Pick onPick;
    private final WindowManager windows;
    private final SharedPreferences place;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable hideBadge = this::hideBadge;

    /** The circle and its badge; package-private for the drawing test. */
    LinearLayout view;
    private ImageView icon;
    private TextView badge;
    private WindowManager.LayoutParams params;
    private FrameLayout fan;
    private final List<TextView> chips = new ArrayList<>();

    private List<String> names = new ArrayList<>();
    private int current = -1;
    private int defaultIndex;
    private int circleX;
    private boolean moveArmed;

    interface Pick {
        void onPick(int slot);
    }

    FloatingButton(Context context, Pick onPick) {
        this.context = context;
        this.onPick = onPick;
        this.windows = context.getSystemService(WindowManager.class);
        this.place = context.getSharedPreferences("button", Context.MODE_PRIVATE);
    }

    void update(boolean show, List<String> names, int current, int defaultIndex, boolean busy) {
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
        closeFan();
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
        // Same resting place as Veil's moon: bottom-right, clear of the edges.
        int defX = screen.widthPixels - size - dp(24);
        int defY = screen.heightPixels - size - dp(96);
        circleX = Dock.clamp(place.getInt("x", defX), 0, screen.widthPixels - size);
        params.x = circleX;
        params.y = Dock.clamp(place.getInt("y", defY), 0, screen.heightPixels - size);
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

    private int reach() {
        return Math.round(size() * 1.9f);
    }

    private boolean dockedRight() {
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        return circleX + size() / 2 >= screen.widthPixels / 2;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void touch(View v) {
        int slop = ViewConfiguration.get(context).getScaledTouchSlop();
        float[] down = new float[2];
        int[] from = new int[2];
        boolean[] moved = new boolean[1];
        int[] selected = {-1};
        v.setOnTouchListener((self, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    from[0] = params.x;
                    from[1] = params.y;
                    moved[0] = false;
                    selected[0] = -1;
                    hideBadge();
                    if (!moveArmed) {
                        openFan();
                    }
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - down[0];
                    float dy = e.getRawY() - down[1];
                    if (moveArmed) {
                        DisplayMetrics screen = context.getResources().getDisplayMetrics();
                        params.x = Dock.clamp(from[0] + (int) dx, 0, screen.widthPixels - size());
                        params.y = Dock.clamp(from[1] + (int) dy, 0, screen.heightPixels - size());
                        circleX = params.x;
                        windows.updateViewLayout(self, params);
                    } else if (Math.hypot(dx, dy) > slop) {
                        moved[0] = true;
                        selected[0] = Fan.pick(centreX(), centreY(), (int) e.getRawX(), (int) e.getRawY(),
                                names.size(), dockedRight(), reach(), size());
                        highlight(selected[0]);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (moveArmed) {
                        moveArmed = false;
                        self.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                        settle();
                    } else {
                        closeFan();
                        if (e.getActionMasked() == MotionEvent.ACTION_UP && selected[0] >= 0) {
                            onPick.onPick(selected[0]);
                        }
                    }
                    return true;
                default:
                    return true;
            }
        });
    }

    /** Drop it where it lies, only kept on screen — no edge snap, like Veil's moon. */
    private void settle() {
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        circleX = Dock.clamp(params.x, 0, screen.widthPixels - size());
        params.x = circleX;
        params.y = Dock.clamp(params.y, 0, screen.heightPixels - size());
        windows.updateViewLayout(view, params);
        place.edit().putInt("x", circleX).putInt("y", params.y).apply();
    }

    private int centreX() {
        return circleX + size() / 2;
    }

    private int centreY() {
        return params.y + size() / 2;
    }

    // ---------------------------------------------------------------- the fan

    private void openFan() {
        closeFan();
        if (names.isEmpty()) {
            return;
        }
        fan = new FrameLayout(context);
        chips.clear();
        int[][] off = Fan.offsets(names.size(), dockedRight(), reach());
        int chip = dp(120);
        for (int i = 0; i < names.size() && i < off.length; i++) {
            TextView t = new TextView(context);
            t.setText(names.get(i));
            t.setTextAppearance(R.style.TextAppearance_Valet_Row);
            t.setTextColor(context.getColor(R.color.text_primary));
            t.setGravity(Gravity.CENTER);
            t.setBackgroundResource(R.drawable.bg_button_badge);
            t.setPadding(dp(14), dp(12), dp(14), dp(12));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(chip, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = centreX() + off[i][0] - chip / 2;
            lp.topMargin = centreY() + off[i][1] - dp(22);
            fan.addView(t, lp);
            chips.add(t);
        }
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        try {
            windows.addView(fan, lp);
        } catch (RuntimeException e) {
            Log.w("Valet", "fan: " + e);
            fan = null;
        }
    }

    private void highlight(int sel) {
        for (int i = 0; i < chips.size(); i++) {
            TextView t = chips.get(i);
            boolean on = i == sel;
            t.setBackgroundResource(on ? R.drawable.bg_button : R.drawable.bg_button_badge);
            t.setTextColor(on ? Color.WHITE : context.getColor(R.color.text_primary));
            t.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void closeFan() {
        if (fan != null) {
            try {
                windows.removeView(fan);
            } catch (RuntimeException e) {
                Log.w("Valet", "fan: " + e);
            }
            fan = null;
            chips.clear();
        }
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
