package com.github.k1ritoz.vote2Sleep.utils;

import java.util.Locale;

/**
 * Pure math utilities for smooth, monotonic dawn progression.
 * Advancing {@code fullTime} forward preserves Minecraft's day counter and never affects
 * random tick speed, crop growth, or entity simulation speed.
 */
public final class DawnAnimationMath {

    public enum EasingMode {
        LINEAR,
        EASE_IN,
        EASE_OUT,
        EASE_IN_OUT;

        public static EasingMode fromConfig(String value) {
            if (value == null || value.isBlank()) {
                return EASE_IN_OUT;
            }
            try {
                return EasingMode.valueOf(value.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
            } catch (IllegalArgumentException ignored) {
                return EASE_IN_OUT;
            }
        }
    }

    private DawnAnimationMath() {
    }

    /**
     * Computes the always-forward tick distance from the current world fullTime to targetTimeOfDay.
     */
    public static long computeForwardTimeDistance(long currentFullTime, long targetTimeOfDay) {
        long normalizedTarget = Math.floorMod(targetTimeOfDay, 24000L);
        long currentTimeOfDay = Math.floorMod(currentFullTime, 24000L);
        return Math.floorMod(normalizedTarget - currentTimeOfDay, 24000L);
    }

    /**
     * Computes the next future fullTime matching targetTimeOfDay (always strictly greater than currentFullTime).
     */
    public static long computeNextMorningFullTime(long currentFullTime, long targetTimeOfDay) {
        long distance = computeForwardTimeDistance(currentFullTime, targetTimeOfDay);
        if (distance == 0L) {
            distance = 24000L;
        }
        return currentFullTime + distance;
    }

    /**
     * Applies an easing curve to a normalized progress value in [0.0, 1.0].
     */
    public static double applyEasing(double progress, EasingMode mode) {
        double t = Math.max(0.0, Math.min(1.0, progress));
        EasingMode safeMode = mode == null ? EasingMode.EASE_IN_OUT : mode;

        return switch (safeMode) {
            case LINEAR -> t;
            case EASE_IN -> t * t * t;
            case EASE_OUT -> {
                double inv = 1.0 - t;
                yield 1.0 - (inv * inv * inv);
            }
            case EASE_IN_OUT -> t < 0.5
                    ? 4.0 * t * t * t
                    : 1.0 - (Math.pow(-2.0 * t + 2.0, 3.0) / 2.0);
        };
    }

    /**
     * Computes the world fullTime at a given animation tick without rewinding the day counter.
     */
    public static long interpolateFullTime(long startFullTime, long totalDistance, double linearProgress, EasingMode mode) {
        double eased = applyEasing(linearProgress, mode);
        return startFullTime + Math.round(totalDistance * eased);
    }
}
