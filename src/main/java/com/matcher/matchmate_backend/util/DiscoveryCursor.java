package com.matcher.matchmate_backend.util;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;

/**
 * Stateless opaque cursor for endless PostGIS city-first and India diversified discovery feeds.
 * Uses integer meters (BIGINT) rather than floating-point km to eliminate drift across pages.
 */
public record DiscoveryCursor(
        String mode,             // "CITY_FIRST" or "INDIA"
        int tier,                // 1 or 2 for CITY_FIRST; 0 for INDIA
        long lastDistM,          // rounded integer meters; Long.MAX_VALUE sentinel when NULL
        long lastCityRn,         // row_number within city partition (INDIA mode)
        OffsetDateTime lastCreatedAt, // exact timestamptz (INDIA mode)
        UUID lastId
) {
    public static final long NULL_DISTANCE_SENTINEL = Long.MAX_VALUE;

    public static DiscoveryCursor forCity(int tier, Long distM, UUID id) {
        return new DiscoveryCursor(
                "CITY_FIRST",
                tier,
                distM == null ? NULL_DISTANCE_SENTINEL : distM,
                0L,
                null,
                id);
    }

    public static DiscoveryCursor forIndia(long cityRn, OffsetDateTime createdAt, UUID id) {
        return new DiscoveryCursor("INDIA", 0, 0L, cityRn, createdAt, id);
    }

    public String encode() {
        String createdPart = lastCreatedAt == null ? "" : lastCreatedAt.toString();
        String raw = mode + "|" + tier + "|" + lastDistM + "|" + lastCityRn + "|" + createdPart + "|" + lastId;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static DiscoveryCursor decode(String encoded) {
        if (encoded == null || encoded.isBlank()) return null;
        try {
            String raw = new String(Base64.getUrlDecoder().decode(encoded.trim()), StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|", -1);
            if (parts.length != 6) {
                throw new IllegalArgumentException("Expected 6 parts");
            }
            OffsetDateTime created = parts[4].isEmpty() ? null : OffsetDateTime.parse(parts[4]);
            return new DiscoveryCursor(
                    parts[0],
                    Integer.parseInt(parts[1]),
                    Long.parseLong(parts[2]),
                    Long.parseLong(parts[3]),
                    created,
                    UUID.fromString(parts[5])
            );
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid discovery cursor");
        }
    }
}
