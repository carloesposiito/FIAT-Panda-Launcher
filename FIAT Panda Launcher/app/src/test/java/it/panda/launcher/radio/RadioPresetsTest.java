package it.panda.launcher.radio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

public class RadioPresetsTest {

    @Test
    public void roundTrip() {
        Map<Integer, String> m = new LinkedHashMap<>();
        m.put(1, "98.5 MHz");
        m.put(3, "101,3 MHz");
        assertEquals(m, RadioPresets.parse(RadioPresets.serialize(m)));
    }

    @Test
    public void parseIgnoresGarbageAndNull() {
        assertTrue(RadioPresets.parse(null).isEmpty());
        assertTrue(RadioPresets.parse("").isEmpty());
        Map<Integer, String> m = RadioPresets.parse("x=1;2=;=3;0=88;4=99.1 MHz;5");
        assertEquals(1, m.size());
        assertEquals("99.1 MHz", m.get(4));
    }

    @Test
    public void hiddenRoundTrip() {
        assertEquals("2,5", RadioPresets.serializeHidden(new TreeSet<>(Arrays.asList(5, 2))));
        assertEquals(new TreeSet<>(Arrays.asList(2, 5)), RadioPresets.parseHidden("5, 2,,x"));
        assertTrue(RadioPresets.parseHidden(null).isEmpty());
    }

    @Test
    public void visibleKeepsOnlyTheFixedSlotsNotHidden() {
        Map<Integer, String> m = new LinkedHashMap<>();
        for (int i = 6; i >= 1; i--) {
            m.put(i, "9" + i + ".0 MHz");
        }
        assertEquals(Arrays.asList(1, 3), RadioPresets.visible(m, new TreeSet<>(Arrays.asList(2))));
        assertTrue(RadioPresets.visible(new LinkedHashMap<>(), Collections.emptySet()).isEmpty());
    }

    @Test
    public void allHiddenOnlyWhenEverySlotIs() {
        assertTrue(RadioPresets.allHidden(new TreeSet<>(Arrays.asList(1, 2, 3))));
        assertFalse(RadioPresets.allHidden(new TreeSet<>(Arrays.asList(1, 3, 4))));
        assertFalse(RadioPresets.allHidden(Collections.emptySet()));
    }

    @Test
    public void labelStripsUnit() {
        assertEquals("98.5", RadioPresets.label("98.5 MHz"));
        assertEquals("88.5", RadioPresets.label("88.5Mhz"));
        assertEquals("999 kHz", RadioPresets.label("999 kHz"));
    }

    @Test
    public void numberOfMatchesIgnoringUnitSpelling() {
        Map<Integer, String> m = new LinkedHashMap<>();
        m.put(2, "88.5 MHz");
        assertEquals(2, RadioPresets.numberOf(m, "88.5Mhz"));
        assertEquals(0, RadioPresets.numberOf(m, "90.0 MHz"));
        assertEquals(0, RadioPresets.numberOf(m, null));
    }

    @Test
    public void numberKeys() {
        assertEquals(android.view.KeyEvent.KEYCODE_1, RadioPresets.numberKeyCode(1));
        assertEquals(android.view.KeyEvent.KEYCODE_9, RadioPresets.numberKeyCode(9));
        assertEquals(android.view.KeyEvent.KEYCODE_0, RadioPresets.numberKeyCode(10));
        assertEquals(-1, RadioPresets.numberKeyCode(0));
        assertEquals(-1, RadioPresets.numberKeyCode(11));
    }

    @Test
    public void pickActionByNumberThenByPosition() {
        assertEquals(2, RadioPresets.pickAction(Arrays.asList("p1 Preset 1", "p2 Preset 2", "p3 Preset 3"), 3));
        // "13" non è il preset 1
        assertEquals(1, RadioPresets.pickAction(Arrays.asList("Preset 13", "Preset 1"), 1));
        // nessun numero nei nomi: vale la posizione
        assertEquals(1, RadioPresets.pickAction(Arrays.asList("Alpha", "Beta"), 2));
        assertEquals(-1, RadioPresets.pickAction(Arrays.asList("Alpha"), 2));
        assertEquals(-1, RadioPresets.pickAction(Collections.emptyList(), 1));
    }

    @Test
    public void demoStationsFillEverySlot() {
        assertEquals(RadioPresets.MAX, RadioPresets.parse(RadioPresets.DEMO).size());
    }
}
