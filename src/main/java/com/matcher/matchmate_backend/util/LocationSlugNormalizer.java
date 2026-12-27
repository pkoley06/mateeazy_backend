package com.matcher.matchmate_backend.util;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Normalizes city, metro, district, and state names into consistent lowercase slugs
 * for PostGIS city-first discovery and nationwide feed diversification.
 */
public final class LocationSlugNormalizer {

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern TRIM_HYPHENS = Pattern.compile("^-+|-+$");

    /** Common Indian metro/alias mappings so suburbs & alternate spellings share a metro_slug. */
    private static final Map<String, String> METRO_ALIASES = Map.ofEntries(
            Map.entry("pune", "pune"),
            Map.entry("pimpri-chinchwad", "pune"),
            Map.entry("pcmc", "pune"),
            Map.entry("hinjewadi", "pune"),
            Map.entry("wakad", "pune"),
            Map.entry("baner", "pune"),
            Map.entry("bangalore", "bengaluru"),
            Map.entry("bengaluru", "bengaluru"),
            Map.entry("mumbai", "mumbai"),
            Map.entry("navi-mumbai", "mumbai"),
            Map.entry("thane", "mumbai"),
            Map.entry("mira-bhayandar", "mumbai"),
            Map.entry("delhi", "delhi-ncr"),
            Map.entry("new-delhi", "delhi-ncr"),
            Map.entry("gurugram", "delhi-ncr"),
            Map.entry("gurgaon", "delhi-ncr"),
            Map.entry("noida", "delhi-ncr"),
            Map.entry("greater-noida", "delhi-ncr"),
            Map.entry("ghaziabad", "delhi-ncr"),
            Map.entry("faridabad", "delhi-ncr"),
            Map.entry("kolkata", "kolkata"),
            Map.entry("howrah", "kolkata"),
            Map.entry("salt-lake", "kolkata"),
            Map.entry("bidhannagar", "kolkata"),
            Map.entry("new-town", "kolkata"),
            Map.entry("hyderabad", "hyderabad"),
            Map.entry("secunderabad", "hyderabad"),
            Map.entry("chennai", "chennai")
    );

    private LocationSlugNormalizer() {}

    /** Lowercase, trim, collapse non-alphanumeric runs to single hyphens; null when blank. */
    public static String slugify(String raw) {
        if (raw == null) return null;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) return null;
        // Drop common suffixes like " district" or " division" from geocoder labels
        lower = lower.replaceAll("\\s+(district|division|urban|rural)$", "");
        String dashed = NON_ALNUM.matcher(lower).replaceAll("-");
        String cleaned = TRIM_HYPHENS.matcher(dashed).replaceAll("");
        return cleaned.isEmpty() ? null : cleaned;
    }

    /** Resolves a normalized metro slug from city or district slugs (defaults to citySlug). */
    public static String resolveMetroSlug(String citySlug, String districtSlug) {
        if (citySlug != null && METRO_ALIASES.containsKey(citySlug)) {
            return METRO_ALIASES.get(citySlug);
        }
        if (districtSlug != null && METRO_ALIASES.containsKey(districtSlug)) {
            return METRO_ALIASES.get(districtSlug);
        }
        return citySlug != null ? citySlug : districtSlug;
    }

    /**
     * Resolves a canonical query slug for city-first search. E.g. "Bangalore" -> "bengaluru",
     * "Pimpri Chinchwad" -> "pune", "Pune, Maharashtra" -> "pune".
     */
    public static String normalizeSearchSlug(String rawCityOrLabel) {
        if (rawCityOrLabel == null || rawCityOrLabel.isBlank()) return null;
        String firstSegment = rawCityOrLabel.split(",")[0];
        String slug = slugify(firstSegment);
        if (slug == null) return null;
        return METRO_ALIASES.getOrDefault(slug, slug);
    }
}
