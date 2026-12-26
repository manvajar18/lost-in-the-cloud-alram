package com.manvajar.lostinthecloudalram.location;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LocationSnapshotTest {

    @Test
    public void formatsCoordinatesAndGeoUriWithAndWithoutAccuracy() {
        LocationSnapshot withAcc = new LocationSnapshot(22.3039, 70.8022, 12.4f, 1000L, "gps");
        assertTrue(withAcc.isValid());
        assertEquals("22.30390, 70.80220 (±12m)", withAcc.formatCoordinates());
        assertEquals(
                "geo:22.30390,70.80220?q=22.30390,70.80220(Last+seen)",
                withAcc.toGeoUri());

        LocationSnapshot noAcc = new LocationSnapshot(22.3039, 70.8022, 0f, 1000L, null);
        assertEquals("22.30390, 70.80220", noAcc.formatCoordinates());
        assertEquals("unknown", noAcc.provider);
    }

    @Test
    public void rejectsInvalidCoordinatesAndClampsNegativeAccuracy() {
        LocationSnapshot negAcc = new LocationSnapshot(22.3039, 70.8022, -5.0f, 1000L, "gps");
        assertTrue(negAcc.isValid());
        assertEquals(0f, negAcc.accuracyMeters, 0f);
        assertEquals("22.30390, 70.80220", negAcc.formatCoordinates());

        LocationSnapshot nanAcc = new LocationSnapshot(22.3039, 70.8022, Float.NaN, 1000L, "gps");
        assertEquals(0f, nanAcc.accuracyMeters, 0f);

        LocationSnapshot nanLat = new LocationSnapshot(Double.NaN, 70.8022, 5f, 1000L, "gps");
        assertFalse(nanLat.isValid());
        assertNull(nanLat.toGeoUri());
        assertEquals("Invalid location", nanLat.formatCoordinates());

        LocationSnapshot infLng = new LocationSnapshot(22.0, Double.POSITIVE_INFINITY, 5f, 1000L, "gps");
        assertFalse(infLng.isValid());
        assertNull(infLng.toGeoUri());

        LocationSnapshot outOfRange = new LocationSnapshot(91.0, -181.0, 5f, 1000L, "gps");
        assertFalse(outOfRange.isValid());
        assertNull(outOfRange.toGeoUri());
    }
}
