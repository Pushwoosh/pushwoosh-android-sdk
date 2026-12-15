package com.pushwoosh.location.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;

import com.pushwoosh.internal.platform.prefs.PrefsProvider;
import com.pushwoosh.internal.utils.PWLog;
import com.pushwoosh.location.data.GeoZone;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 30)
public class GeoZoneStorageTest {
    private final List<String> logs = new ArrayList<>();
    private SharedPreferences storagePrefs;

    @Before
    public void setUp() {
        PWLog.setLogsUpdateListener((level, message) -> logs.add(message));
    }

    @After
    public void tearDown() {
        PWLog.setLogsUpdateListener(null);
    }

    private GeoZoneStorage newStorage() {
        return new GeoZoneStorage(new PrefsProvider() {
            @Override
            public SharedPreferences providePrefs(String tag) {
                storagePrefs = RuntimeEnvironment.getApplication().getSharedPreferences(tag, Context.MODE_PRIVATE);
                return storagePrefs;
            }

            @Override
            public SharedPreferences provideDefault() {
                return null;
            }
        });
    }

    private static Location location(double lat, double lng) {
        Location location = new Location("");
        location.setLatitude(lat);
        location.setLongitude(lng);
        return location;
    }

    @Test
    public void restoredGeoZonesEqualSavedAndMeasureDistanceLikeThem() {
        Location device = location(55.7600, 37.6200);
        GeoZone a = new GeoZone("ZONE_A", 55.7558, 37.6173, 200, 0);
        GeoZone b = new GeoZone("ZONE_B", 59.9343, 30.3351, 150, 10);
        GeoZone radius = GeoZone.createRadiusZone(Arrays.asList(a, b), device, 100);
        List<GeoZone> saved = Arrays.asList(a, b, radius);
        Location probe = location(55.8000, 37.7000);

        newStorage().saveGeoZones(saved);
        Collection<GeoZone> restored = newStorage().getGeoZones();

        assertEquals(new HashSet<>(saved), new HashSet<>(restored));
        assertEquals(3, restored.size());
        for (GeoZone r : restored) {
            GeoZone original = saved.get(saved.indexOf(r));
            assertTrue(original.distanceTo(probe) > 0);
            assertEquals(original.distanceTo(probe), r.distanceTo(probe));
        }
    }

    @Test
    public void geoZonesWithoutNameOrRadiusAreSkippedNeighboursKept() {
        GeoZone ok1 = new GeoZone("ZONE_OK_1", 55.7558, 37.6173, 200, 0);
        GeoZone nameless = new GeoZone(null, 10.5, 20.5, 200, 0);
        GeoZone zeroRange = new GeoZone("ZONE_ZERO", 11.5, 21.5, 0, 0);
        GeoZone negativeRange = new GeoZone("ZONE_NEG", 12.5, 22.5, -1, 0);
        GeoZone ok2 = new GeoZone("ZONE_OK_2", 59.9343, 30.3351, 150, 10);

        newStorage().saveGeoZones(Arrays.asList(ok1, nameless, null, zeroRange, negativeRange, ok2));
        Collection<GeoZone> restored = newStorage().getGeoZones();

        assertEquals(new HashSet<>(Arrays.asList(ok1, ok2)), new HashSet<>(restored));
        assertTrue(logs.stream().anyMatch(m -> m.contains("GeoZoneStorage") && m.contains("ZONE_ZERO")));
        for (String m : logs) {
            assertFalse(m, m.contains("10.5") || m.contains("11.5") || m.contains("12.5"));
        }
    }

    @Test
    public void undeserializableCacheReadsBackEmpty() {
        GeoZone zone = new GeoZone("ZONE_A", 55.7558, 37.6173, 200, 0);
        newStorage().saveGeoZones(Arrays.asList(zone));
        // Corrupt the file the storage itself reads, proven by reading the zone back first.
        assertEquals(Arrays.asList(zone), new ArrayList<>(newStorage().getGeoZones()));

        storagePrefs
                .edit()
                .putString(GeoZoneStorage.KEY_NEAREST_GEO_ZONES, "zzzz")
                .commit();
        assertTrue(newStorage().getGeoZones().isEmpty());
    }
}
