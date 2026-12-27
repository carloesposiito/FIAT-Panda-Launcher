package it.panda.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BrightnessScheduleTest {

    private static final int DAY = 7 * 60, NIGHT = 20 * 60;

    @Test
    public void dayAndNightInsideSameDay() {
        assertTrue(BrightnessSchedule.isDay(12 * 60, DAY, NIGHT));
        assertTrue(BrightnessSchedule.isDay(DAY, DAY, NIGHT));
        assertFalse(BrightnessSchedule.isDay(NIGHT, DAY, NIGHT));
        assertFalse(BrightnessSchedule.isDay(2 * 60, DAY, NIGHT));
    }

    @Test
    public void dayCrossingMidnight() {
        // giorno 20:00 → 07:00 (turni "invertiti")
        assertTrue(BrightnessSchedule.isDay(23 * 60, NIGHT, DAY));
        assertTrue(BrightnessSchedule.isDay(3 * 60, NIGHT, DAY));
        assertFalse(BrightnessSchedule.isDay(12 * 60, NIGHT, DAY));
    }

    @Test
    public void equalStartsMeanAlwaysDay() {
        assertTrue(BrightnessSchedule.isDay(0, 600, 600));
        assertEquals(BrightnessSchedule.MINUTES_PER_DAY, BrightnessSchedule.minutesToNextChange(600, 600, 600));
    }

    @Test
    public void minutesToNextChange() {
        assertEquals(8 * 60, BrightnessSchedule.minutesToNextChange(12 * 60, DAY, NIGHT));
        assertEquals(7 * 60, BrightnessSchedule.minutesToNextChange(0, DAY, NIGHT));
        assertEquals(11 * 60, BrightnessSchedule.minutesToNextChange(20 * 60, DAY, NIGHT));
        assertEquals(1, BrightnessSchedule.minutesToNextChange(DAY - 1, DAY, NIGHT));
    }

    @Test
    public void percentIsClamped() {
        assertEquals(BrightnessSchedule.MIN_PERCENT, BrightnessSchedule.percentFor(0, DAY, NIGHT, 100, 0));
        assertEquals(100, BrightnessSchedule.percentFor(12 * 60, DAY, NIGHT, 250, 30));
        assertEquals(30, BrightnessSchedule.percentFor(22 * 60, DAY, NIGHT, 100, 30));
    }

    @Test
    public void systemValueRange() {
        assertEquals(255, BrightnessSchedule.toSystemValue(100));
        assertEquals(13, BrightnessSchedule.toSystemValue(5));
        assertEquals(13, BrightnessSchedule.toSystemValue(0)); // sotto il minimo
    }

    @Test
    public void formatTime() {
        assertEquals("07:30", BrightnessSchedule.format(450));
        assertEquals("00:00", BrightnessSchedule.format(0));
        assertEquals("23:30", BrightnessSchedule.format(1410));
    }
}
