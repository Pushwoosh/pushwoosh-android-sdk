package com.pushwoosh.location.network.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.location.Location;

import com.pushwoosh.location.data.GeoZone;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 30)
public class GetNearestZoneRequestTest {

    @Test
    public void zonesWithDistanceAreReturned() throws Exception {
        List<GeoZone> zones = parse("{\"geozones\":["
                + "{\"name\":\"A\",\"lat\":44.83,\"lng\":20.49,\"range\":200,\"distance\":2995},"
                + "{\"name\":\"B\",\"lat\":44.9,\"lng\":20.5,\"range\":150,\"distance\":4000}]}");
        assertEquals(new HashSet<>(Arrays.asList("A|44.83|20.49|200", "B|44.9|20.5|150")), keys(zones));
    }

    @Test
    public void zoneWithoutDistanceIsReturned() throws Exception {
        List<GeoZone> zones = parse("{\"geozones\":[" + zone("NO_DISTANCE", 44.83, 20.49, 200) + "]}");
        assertEquals(Collections.singleton("NO_DISTANCE|44.83|20.49|200"), keys(zones));
    }

    @Test
    public void zoneWithUnusableDistanceIsKept() throws Exception {
        List<GeoZone> zones = parse("{\"geozones\":["
                + "{\"name\":\"N\",\"lat\":1.0,\"lng\":2.0,\"range\":100,\"distance\":null},"
                + "{\"name\":\"F\",\"lat\":3.0,\"lng\":4.0,\"range\":100,\"distance\":\"far\"}]}");
        assertEquals(new HashSet<>(Arrays.asList("N|1.0|2.0|100", "F|3.0|4.0|100")), keys(zones));
    }

    @Test
    public void emptyListReturnsEmpty() throws Exception {
        assertTrue(parse("{\"geozones\":[]}").isEmpty());
    }

    @Test
    public void mixedZonesReturnOnlyReadableOnes() throws Exception {
        List<GeoZone> zones = parse("{\"geozones\":["
                + zone("OK1", 1.0, 2.0, 100) + ","
                + "{\"name\":\"NO_RANGE\",\"lat\":1.0,\"lng\":2.0},"
                + "{\"name\":\"BAD_LAT\",\"lat\":\"north\",\"lng\":2.0,\"range\":100},"
                + "\"not-an-object\","
                + "null,"
                + zone("OK2", 3.0, 4.0, 150) + "]}");
        assertEquals(new HashSet<>(Arrays.asList("OK1|1.0|2.0|100", "OK2|3.0|4.0|150")), keys(zones));
    }

    @Test
    public void allZonesUnreadableFails() {
        assertThrows(JSONException.class, () -> parse("{\"geozones\":[{\"name\":\"X\",\"lat\":1.0,\"lng\":2.0}]}"));
        assertThrows(
                JSONException.class,
                () -> parse("{\"geozones\":[{\"name\":\"X\",\"lat\":\"north\",\"lng\":2.0,\"range\":100}]}"));
        assertThrows(JSONException.class, () -> parse("{\"geozones\":[\"not-an-object\", 42]}"));
    }

    @Test
    public void missingGeozonesKeyFails() {
        assertThrows(JSONException.class, () -> parse("{}"));
    }

    @Test
    public void geozonesNotAnArrayFails() {
        assertThrows(JSONException.class, () -> parse("{\"geozones\":{}}"));
        assertThrows(JSONException.class, () -> parse("{\"geozones\":null}"));
    }

    @Test
    public void convertibleStringValuesAreRead() throws Exception {
        List<GeoZone> zones =
                parse("{\"geozones\":[{\"name\":\"S\",\"lat\":\"44.83\",\"lng\":\"20.49\",\"range\":\"200\"}]}");
        assertEquals(Collections.singleton("S|44.83|20.49|200"), keys(zones));
    }

    private static List<GeoZone> parse(String json) throws JSONException {
        return new GetNearestZoneRequest(new Location("")).parseResponse(new JSONObject(json));
    }

    private static Set<String> keys(List<GeoZone> zones) {
        Set<String> result = new HashSet<>();
        for (GeoZone zone : zones) {
            result.add(zone.getName() + "|" + zone.getLat() + "|" + zone.getLng() + "|" + zone.getRange());
        }
        return result;
    }

    private static String zone(String name, double lat, double lng, long range) {
        return "{\"name\":\"" + name + "\",\"lat\":" + lat + ",\"lng\":" + lng + ",\"range\":" + range + "}";
    }
}
