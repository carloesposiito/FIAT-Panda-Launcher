package it.panda.launcher;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TileLabelTest {
    @Test
    public void matchesLabelIgnoringCaseSpacesAndState() {
        assertTrue(TileLabel.matches("Riavvia", "riavvia"));
        assertTrue(TileLabel.matches("  RIAVVIA ", "Riavvia"));
        assertTrue(TileLabel.matches("Riavvia, disattivato", "Riavvia"));
        assertTrue(TileLabel.matches("Riavvia\nsistema", "riavvia sistema"));
    }

    @Test
    public void rejectsOtherLabelsAndEmptyValues() {
        assertFalse(TileLabel.matches("Riavvia Bluetooth", "Riavvia"));
        assertFalse(TileLabel.matches(null, "Riavvia"));
        assertFalse(TileLabel.matches("Riavvia", "  "));
        assertFalse(TileLabel.matches("", ""));
    }
}
