package com.pushwoosh.location.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.ObjectStreamClass;
import java.io.ObjectStreamField;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class GeoZoneSerialFormatTest {
    // Pins the source-level format only. The SDK's R8 strips serialVersionUID, so the shipped
    // class gets a computed UID and a cache written by 6.17.6 still reads back empty once after
    // the update; see llm/backlog/geozone-restored-after-restart-r8.md.
    @Test
    public void serialFormatUnchanged() {
        ObjectStreamClass desc = ObjectStreamClass.lookup(GeoZone.class);
        assertEquals(-1621161233854684600L, desc.getSerialVersionUID());
        Set<String> names = new HashSet<>();
        for (ObjectStreamField f : desc.getFields()) names.add(f.getName());
        assertEquals(new HashSet<>(Arrays.asList("id", "mName", "lat", "lng", "mRange", "mDistance")), names);
    }
}
