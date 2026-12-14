package com.brokenbeterraba.vtuberdroidopt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ChannelTuningTest {
    @Test public void defaultsAreIdentity() {
        ChannelTuning tuning = ChannelTuning.defaults();
        assertTrue(tuning.isDefault());
        assertEquals(1f, tuning.positiveGain(), 0f);
        assertEquals(1f, tuning.negativeGain(), 0f);
        assertEquals(0f, tuning.deadZone(), 0f);
        assertFalse(tuning.invert);
    }

    @Test public void valuesAreClampedToTheEngineLimits() {
        ChannelTuning tuning = new ChannelTuning(9999, -5, 99, true);
        assertEquals(ChannelTuning.GAIN_MAX_PERCENT, tuning.positivePercent);
        assertEquals(0, tuning.negativePercent);
        assertEquals(ChannelTuning.DEAD_ZONE_MAX_PERCENT, tuning.deadZonePercent);
        assertEquals(4f, tuning.positiveGain(), 0f);
        assertEquals(0.5f, tuning.deadZone(), 0f);
        assertFalse(tuning.isDefault());
    }

    @Test public void withersChangeOnlyOneField() {
        ChannelTuning tuning = ChannelTuning.defaults().withPositive(150).withDeadZone(10);
        assertEquals(150, tuning.positivePercent);
        assertEquals(100, tuning.negativePercent);
        assertEquals(10, tuning.deadZonePercent);
        assertTrue(tuning.withInvert(true).invert);
        assertEquals(60, tuning.withNegative(60).negativePercent);
    }
}
