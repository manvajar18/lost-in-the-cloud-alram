package com.manvajar.lostinthecloudalram.ble;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SignalFilterTest {

    @Test
    public void seedsDirectlyFromFirstValidReading() {
        SignalFilter filter = new SignalFilter();
        assertFalse(filter.isInitialized());
        assertTrue(Double.isNaN(filter.getEstimate()));

        double first = filter.update(-64);
        assertTrue(filter.isInitialized());
        assertEquals(-64.0, first, 0.0001);
    }

    @Test
    public void smoothsAlternatingNoisyReadingsTowardMean() {
        SignalFilter filter = new SignalFilter();
        double estimate = 0.0;
        for (int i = 0; i < 40; i++) {
            estimate = filter.update(i % 2 == 0 ? -60 : -80);
        }
        assertTrue("Expected smoothed estimate near -70, got " + estimate,
                estimate > -73.0 && estimate < -67.0);
    }

    @Test
    public void ignoresInvalidSentinelsWithoutCorruptingEstimate() {
        SignalFilter filter = new SignalFilter();
        assertTrue(Double.isNaN(filter.update(127)));
        assertFalse(filter.isInitialized());

        filter.update(-62);
        assertEquals(-62.0, filter.update(127), 0.0001);
        assertEquals(-62.0, filter.update(-128), 0.0001);
        assertEquals(-62.0, filter.update(21), 0.0001);
    }

    @Test
    public void resetClearsEstimateForFreshReSeed() {
        SignalFilter filter = new SignalFilter();
        filter.update(-90);
        filter.reset();
        assertFalse(filter.isInitialized());
        assertEquals(-55.0, filter.update(-55), 0.0001);
    }
}
