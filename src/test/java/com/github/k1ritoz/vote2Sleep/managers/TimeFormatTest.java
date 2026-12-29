package com.github.k1ritoz.vote2Sleep.managers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TimeFormatTest {

    @Test
    void formats24HourMinecraftTicksAccurately() {
        assertEquals("06:00", Vote2SleepPlaceholders.formatTime24Hour(0L));
        assertEquals("12:00", Vote2SleepPlaceholders.formatTime24Hour(6000L));
        assertEquals("18:30", Vote2SleepPlaceholders.formatTime24Hour(12500L));
        assertEquals("00:00", Vote2SleepPlaceholders.formatTime24Hour(18000L));
        assertEquals("05:30", Vote2SleepPlaceholders.formatTime24Hour(23500L));
    }

    @Test
    void formats12HourMinecraftTicksAccurately() {
        assertEquals("6:00 AM", Vote2SleepPlaceholders.formatTime12Hour(0L));
        assertEquals("12:00 PM", Vote2SleepPlaceholders.formatTime12Hour(6000L));
        assertEquals("6:30 PM", Vote2SleepPlaceholders.formatTime12Hour(12500L));
        assertEquals("12:00 AM", Vote2SleepPlaceholders.formatTime12Hour(18000L));
        assertEquals("5:30 AM", Vote2SleepPlaceholders.formatTime12Hour(23500L));
    }
}
