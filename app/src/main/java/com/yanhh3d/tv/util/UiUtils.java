package com.yanhh3d.tv.util;

import android.content.Context;
import android.provider.Settings;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class UiUtils {

    private static final DecelerateInterpolator DECEL = new DecelerateInterpolator();

    private UiUtils() {}

    public static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    public static boolean isReducedMotion(Context context) {
        if (context == null) return false;
        try {
            float scale = Settings.Global.getFloat(
                    context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1.0f);
            return scale == 0f;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void applyFocusScale(View view, boolean hasFocus, float focusedScale) {
        float target = hasFocus ? focusedScale : 1.0f;
        view.animate().cancel();
        if (isReducedMotion(view.getContext())) {
            view.setScaleX(target);
            view.setScaleY(target);
            return;
        }
        view.animate()
                .scaleX(target)
                .scaleY(target)
                .setDuration(140L)
                .setInterpolator(DECEL)
                .start();
    }

    public static String formatClockMs(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    public static String formatCurrentWallClock() {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
    }
}
