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
    private static volatile Boolean cachedReducedMotion = null;

    private UiUtils() {}

    public static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    public static void refreshReducedMotion(Context context) {
        if (context == null) return;
        try {
            float scale = Settings.Global.getFloat(
                    context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1.0f);
            cachedReducedMotion = (scale == 0f);
        } catch (Throwable ignored) {
            cachedReducedMotion = Boolean.FALSE;
        }
    }

    public static boolean isReducedMotion(Context context) {
        Boolean cached = cachedReducedMotion;
        if (cached != null) {
            return cached;
        }
        if (context == null) {
            return false;
        }
        refreshReducedMotion(context);
        return Boolean.TRUE.equals(cachedReducedMotion);
    }

    public static void applyFocusScale(View view, boolean hasFocus, float focusedScale) {
        applyFocusScale(view, hasFocus, focusedScale, 0f);
    }

    public static void applyFocusScale(View view, boolean hasFocus, float focusedScale, float focusedElevationDp) {
        float targetScale = hasFocus ? focusedScale : 1.0f;
        float targetZ = (hasFocus && focusedElevationDp > 0f && view.getContext() != null)
                ? focusedElevationDp * view.getContext().getResources().getDisplayMetrics().density
                : 0f;
        view.animate().cancel();
        if (isReducedMotion(view.getContext())) {
            view.setScaleX(targetScale);
            view.setScaleY(targetScale);
            if (focusedElevationDp > 0f) {
                view.setTranslationZ(targetZ);
            }
            return;
        }
        if (focusedElevationDp > 0f) {
            view.animate()
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .translationZ(targetZ)
                    .setDuration(140L)
                    .setInterpolator(DECEL)
                    .start();
        } else {
            view.animate()
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .setDuration(140L)
                    .setInterpolator(DECEL)
                    .start();
        }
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

    public static String formatRemainingMs(long positionMs, long durationMs) {
        if (durationMs <= 0L) {
            return "";
        }
        long remaining = Math.max(0L, durationMs - Math.max(0L, positionMs));
        return "Còn " + formatClockMs(remaining);
    }

    public static String formatCurrentWallClock() {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
    }

    /**
     * Deterministic 64-bit FNV-1a hash for RecyclerView stable IDs independent of item position.
     */
    public static long stableId(String key) {
        if (key == null || key.isEmpty()) {
            return -1L;
        }
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < key.length(); i++) {
            hash ^= key.charAt(i);
            hash *= 0x100000001b3L;
        }
        return hash == -1L ? 0L : hash;
    }
}
