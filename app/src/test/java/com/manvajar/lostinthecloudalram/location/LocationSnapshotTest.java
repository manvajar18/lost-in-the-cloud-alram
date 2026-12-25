package com.manvajar.lostinthecloudalram.location;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LocationSnapshotTest {

    @Test
    public void formatsCoordinatesAndGeoUriWithAndWithoutAccuracy() {
        LocationSnapshot withAcc = new LocationSnapshot(22.3039, 70.8022, 12.4f, 1000L, "gps");
        assertEquals("22.30390, 70.80220 (±12m)", withAcc.formatCoordinates());
        assertEquals(
                "geo:22.30390,70.80220?q=22.30390,70.80220(Last+seen)",
                withAcc.toGeoUri());

        LocationSnapshot noAcc = new LocationSnapshot(22.3039, 70.8022, 0f, 1000L, null);
        assertEquals("22.30390, 70.80220", noAcc.formatCoordinates());
        assertEquals("unknown", noAcc.provider);
    }
}
