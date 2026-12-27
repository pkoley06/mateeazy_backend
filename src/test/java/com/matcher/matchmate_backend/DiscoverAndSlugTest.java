package com.matcher.matchmate_backend;

import com.matcher.matchmate_backend.util.DiscoveryCursor;
import com.matcher.matchmate_backend.util.LocationSlugNormalizer;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DiscoverAndSlugTest {

    @Test
    void slugifyAndMetroAliasesWork() {
        assertEquals("pune", LocationSlugNormalizer.slugify("Pune"));
        assertEquals("pune", LocationSlugNormalizer.slugify("Pune District"));
        assertEquals("pune", LocationSlugNormalizer.normalizeSearchSlug("Pimpri-Chinchwad, Maharashtra"));
        assertEquals("pune", LocationSlugNormalizer.resolveMetroSlug("pimpri-chinchwad", null));
        assertEquals("bengaluru", LocationSlugNormalizer.normalizeSearchSlug("Bangalore"));
        assertEquals("delhi-ncr", LocationSlugNormalizer.normalizeSearchSlug("Gurugram"));
        assertEquals("delhi-ncr", LocationSlugNormalizer.resolveMetroSlug("noida", null));
        assertNull(LocationSlugNormalizer.slugify("   "));
    }

    @Test
    void cityCursorRoundTripsWithNullDistanceSentinel() {
        UUID id = UUID.randomUUID();
        String encoded = DiscoveryCursor.forCity(1, null, id).encode();
        DiscoveryCursor decoded = DiscoveryCursor.decode(encoded);
        assertEquals("CITY_FIRST", decoded.mode());
        assertEquals(1, decoded.tier());
        assertEquals(DiscoveryCursor.NULL_DISTANCE_SENTINEL, decoded.lastDistM());
        assertEquals(id, decoded.lastId());
    }

    @Test
    void indiaCursorRoundTripsExactTimestamp() {
        UUID id = UUID.randomUUID();
        OffsetDateTime ts = OffsetDateTime.of(2026, 12, 26, 14, 30, 15, 123456000, ZoneOffset.UTC);
        String encoded = DiscoveryCursor.forIndia(3L, ts, id).encode();
        DiscoveryCursor decoded = DiscoveryCursor.decode(encoded);
        assertEquals("INDIA", decoded.mode());
        assertEquals(3L, decoded.lastCityRn());
        assertEquals(ts, decoded.lastCreatedAt());
        assertEquals(id, decoded.lastId());
    }

    @Test
    void invalidCursorThrowsBadRequest() {
        assertThrows(ResponseStatusException.class, () -> DiscoveryCursor.decode("not-valid-base64!!!"));
    }
}
