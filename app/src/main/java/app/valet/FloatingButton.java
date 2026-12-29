package app.valet;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.TextView;

import app.valet.core.Preset;

/** One large button over other apps. Tap switches Daily and Highway, drag moves it. Main thread only. */
final class FloatingButton {
    private static final int WIDTH_DP = 150;
    private static final int HEIGHT_DP = 88;

    private final Context context;
    private final Runnable onTap;
    private final WindowManager windows;
    private final SharedPreferences place;
    private TextView view;
    private WindowManager.LayoutParams params;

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
        if (view == null && !attach()) {
            return;
        }
        String text = busy ? "…" : preset == Preset.DAILY ? "Daily" : preset == Preset.HIGHWAY ? "Highway" : "Custom";
        if (!text.contentEquals(view.getText())) {
            view.setText(text);
        }
        view.setAlpha(busy ? 0.6f : 1f);
    }

    void hide() {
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
        TextView v = new TextView(context);
        v.setGravity(Gravity.CENTER);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        v.setTextColor(context.getColor(R.color.text_primary));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(context.getColor(R.color.overlay_button));
        bg.setCornerRadius(dp(HEIGHT_DP) / 2f);
        bg.setStroke(dp(2), context.getColor(R.color.energy));
        v.setBackground(bg);
        params = new WindowManager.LayoutParams(dp(WIDTH_DP), dp(HEIGHT_DP),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = place.getInt("x", dp(40));
        params.y = place.getInt("y", dp(300));
        touch(v);
        try {
            windows.addView(v, params);
        } catch (RuntimeException e) {
            Log.w("Valet", "button: " + e);
            return false;
        }
        view = v;
        return true;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void touch(TextView v) {
        int slop = ViewConfiguration.get(context).getScaledTouchSlop() * 2;
        float[] down = new float[2];
        int[] from = new int[2];
        boolean[] dragging = new boolean[1];
        v.setOnClickListener(x -> onTap.run());
        v.setOnTouchListener((self, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    from[0] = params.x;
                    from[1] = params.y;
                    dragging[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - down[0];
                    float dy = e.getRawY() - down[1];
                    dragging[0] |= Math.hypot(dx, dy) > slop;
                    if (dragging[0]) {
                        android.util.DisplayMetrics screen = context.getResources().getDisplayMetrics();
                        params.x = clamp(from[0] + (int) dx, screen.widthPixels - params.width);
                        params.y = clamp(from[1] + (int) dy, screen.heightPixels - params.height);
                        windows.updateViewLayout(self, params);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (dragging[0]) {
                        place.edit().putInt("x", params.x).putInt("y", params.y).apply();
                    } else {
                        self.performClick();
                    }
                    return true;
                default:
                    return true;
            }
        });
    }

    private static int clamp(int v, int max) {
        return Math.max(0, Math.min(Math.max(0, max), v));
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
