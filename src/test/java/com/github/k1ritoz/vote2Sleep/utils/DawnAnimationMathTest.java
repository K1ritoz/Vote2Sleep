package com.github.k1ritoz.vote2Sleep.utils;

import com.github.k1ritoz.vote2Sleep.utils.DawnAnimationMath.EasingMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DawnAnimationMathTest {

    @Test
    void forwardDistanceAlwaysMovesForward() {
        // Early night (13000) to morning (1000) should advance 12000 ticks forward, NOT 12000 backward or shorter wrap
        assertEquals(12000L, DawnAnimationMath.computeForwardTimeDistance(13000L, 1000L));
        // Late night (23000) to morning (1000) should advance 2000 ticks across midnight
        assertEquals(2000L, DawnAnimationMath.computeForwardTimeDistance(23000L, 1000L));
        // Early dusk (12542) to sunrise (0) advances 11458 ticks
        assertEquals(11458L, DawnAnimationMath.computeForwardTimeDistance(12542L, 0L));
        // Exact match returns 0
        assertEquals(0L, DawnAnimationMath.computeForwardTimeDistance(25000L, 1000L));
    }

    @Test
    void nextMorningFullTimeNeverRewindsDayCounter() {
        long day5Night = 5L * 24000L + 13000L;
        long nextMorning = DawnAnimationMath.computeNextMorningFullTime(day5Night, 1000L);
        assertEquals(6L * 24000L + 1000L, nextMorning);
        assertTrue(nextMorning > day5Night);

        long day3ExactMorning = 3L * 24000L + 1000L;
        assertEquals(4L * 24000L + 1000L, DawnAnimationMath.computeNextMorningFullTime(day3ExactMorning, 1000L));
    }

    @Test
    void easingCurvesRespectBoundsAndMonotonicity() {
        for (EasingMode mode : EasingMode.values()) {
            assertEquals(0.0, DawnAnimationMath.applyEasing(-0.5, mode), 1e-9);
            assertEquals(0.0, DawnAnimationMath.applyEasing(0.0, mode), 1e-9);
            assertEquals(1.0, DawnAnimationMath.applyEasing(1.0, mode), 1e-9);
            assertEquals(1.0, DawnAnimationMath.applyEasing(1.5, mode), 1e-9);

            double prev = -1.0;
            for (int i = 0; i <= 20; i++) {
                double val = DawnAnimationMath.applyEasing(i / 20.0, mode);
                assertTrue(val >= prev, "Easing " + mode + " should be monotonic non-decreasing");
                prev = val;
            }
        }
    }

    @Test
    void easingModeParsesSafely() {
        assertEquals(EasingMode.LINEAR, EasingMode.fromConfig("linear"));
        assertEquals(EasingMode.EASE_IN_OUT, EasingMode.fromConfig("ease-in-out"));
        assertEquals(EasingMode.EASE_IN, EasingMode.fromConfig("EASE_IN"));
        assertEquals(EasingMode.EASE_OUT, EasingMode.fromConfig("EASE_OUT"));
        assertEquals(EasingMode.EASE_IN_OUT, EasingMode.fromConfig("invalid_mode"));
        assertEquals(EasingMode.EASE_IN_OUT, EasingMode.fromConfig(null));
    }

    @Test
    void interpolateFullTimeMatchesStartAndEnd() {
        long start = 48000L + 14000L;
        long distance = 11000L;
        assertEquals(start, DawnAnimationMath.interpolateFullTime(start, distance, 0.0, EasingMode.EASE_IN_OUT));
        assertEquals(start + distance, DawnAnimationMath.interpolateFullTime(start, distance, 1.0, EasingMode.EASE_IN_OUT));
        assertEquals(start + distance / 2, DawnAnimationMath.interpolateFullTime(start, distance, 0.5, EasingMode.LINEAR));
    }
}
