package com.brokenbeterraba.vtuberdroidopt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class OverrideFileTest {
    @Test public void roundTripKeepsPartsAndParameters() {
        OverrideFile file = new OverrideFile();
        file.parts.put("PartHat", 0f);
        file.parts.put("PartCoat", 0.5f);
        file.parameters.put("ParamCustom", -2.25f);
        OverrideFile parsed = OverrideFile.parse(file.serialize());
        assertEquals(file.parts, parsed.parts);
        assertEquals(file.parameters, parsed.parameters);
    }

    @Test public void malformedLinesAreIgnoredAndPartsAreClamped() {
        String text = "P\tA\t7\nP\tB\tnope\nX\tC\t1\nR\tD\tNaN\nR\tE\t3\r\nbroken\n\n";
        OverrideFile parsed = OverrideFile.parse(text);
        assertEquals(1f, parsed.parts.get("A"), 0f);
        assertNull(parsed.parts.get("B"));
        assertTrue(parsed.parameters.containsKey("E"));
        assertEquals(3f, parsed.parameters.get("E"), 0f);
        assertFalse(parsed.parameters.containsKey("D"));
        assertEquals(1, parsed.parts.size());
        assertEquals(1, parsed.parameters.size());
    }

    @Test public void idsWithSeparatorsAreNeverWritten() {
        OverrideFile file = new OverrideFile();
        file.parts.put("bad\tid", 1f);
        file.parts.put("", 1f);
        file.parameters.put("line\nbreak", 1f);
        assertEquals("", file.serialize());
    }

    @Test public void nullTextGivesAnEmptyFile() {
        OverrideFile parsed = OverrideFile.parse(null);
        assertTrue(parsed.parts.isEmpty());
        assertTrue(parsed.parameters.isEmpty());
    }
}
