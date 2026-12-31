package com.matcher.matchmate_backend.service;

import com.matcher.matchmate_backend.dto.response.DiscoveryCardResponse;
import com.matcher.matchmate_backend.dto.response.DiscoveryFeedResponse;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.Listing;
import com.matcher.matchmate_backend.model.enums.auth.Gender;
import com.matcher.matchmate_backend.model.enums.listing.GenderPreference;
import com.matcher.matchmate_backend.model.enums.listing.ListingType;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.DiscoveryCandidateProjection;
import com.matcher.matchmate_backend.repository.ListingLikeRepository;
import com.matcher.matchmate_backend.repository.ListingRepository;
import com.matcher.matchmate_backend.repository.UserBlockRepository;
import com.matcher.matchmate_backend.util.DiscoveryCursor;
import com.matcher.matchmate_backend.util.LocationSlugNormalizer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Joins the spatial candidate queries ({@link ListingRepository}) with
 * {@link MatchingHeuristicEngine} to assemble the discovery feed.
 * <p>
 * Supports three modes:
 * <ul>
 *   <li>{@code INDIA}: location-unavailable fallback returning a nationwide city-diversified feed.</li>
 *   <li>{@code CITY_FIRST}: Tier 1 (same city/metro/district, no distance cap) → Tier 2 (outside, nearest-first, no cutoff).</li>
 *   <li>{@code RADIUS}: backward-compatible radius feed for legacy installed clients passing lat/lng only.</li>
 * </ul>
 */
@Service
public class DiscoveryService {

    private static final int MIN_RADIUS_KM = 2;
    private static final int MAX_RADIUS_KM = 50;
    /** Further than any two points on Earth: "no distance limit". */
    private static final double ANYWHERE_METERS = 21_000_000;

    private final ListingRepository listingRepository;
    private final AppUserRepository userRepository;
    private final MatchingHeuristicEngine matchingEngine;
    private final UserBlockRepository blockRepository;
    private final ListingLikeRepository likeRepository;
    private final ListingEngagementCounts engagementCounts;

    public DiscoveryService(
            ListingRepository listingRepository,
            AppUserRepository userRepository,
            MatchingHeuristicEngine matchingEngine,
            UserBlockRepository blockRepository,
            ListingLikeRepository likeRepository,
            ListingEngagementCounts engagementCounts
    ) {
        this.listingRepository = listingRepository;
        this.userRepository = userRepository;
        this.matchingEngine = matchingEngine;
        this.blockRepository = blockRepository;
        this.likeRepository = likeRepository;
        this.engagementCounts = engagementCounts;
    }

    public DiscoveryFeedResponse getFeed(
            UUID currentUserId,
            Double lat,
            Double lng,
            int radiusKm,
            String cityParam,
            String modeParam,
            String cursorParam,
            String genderParam,
            String genderPreferenceParam,
            Boolean coupleFriendlyParam,
            Integer minAge,
            Integer maxAge,
            String smokingParam,
            String dietParam,
            Integer minRent,
            Integer maxRent,
            String listingTypeParam,
            String roomTypeParam,
            String furnishingStatusParam,
            String sortByParam,
            int page,
            int size,
            boolean expandIfEmpty
    ) {
        AppUser seeker = userRepository.findById(currentUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        int safePage = Math.max(0, page);
        int safeSize = Math.clamp(size, 1, 50);
        String gender = normalizeGender(genderParam);
        String genderPreferenceFilter = normalizeGenderPreference(genderPreferenceParam);
        boolean coupleFriendly = Boolean.TRUE.equals(coupleFriendlyParam);
        boolean smokingOnly = "NON_SMOKER_ONLY".equalsIgnoreCase(smokingParam);
        boolean dietOnly = "VEGETARIAN_ONLY".equalsIgnoreCase(dietParam);
        String listingType = normalizeListingType(listingTypeParam);
        String roomType = normalizeRoomType(roomTypeParam);
        String furnishingStatus = normalizeFurnishingStatus(furnishingStatusParam);
        String sortBy = normalizeSortBy(sortByParam);

        boolean peopleSegment = ListingType.NEED_ROOM.name().equals(listingType);
        if (peopleSegment) {
            roomType = null;
            furnishingStatus = null;
            minRent = null;
            maxRent = null;
        }
        boolean hasRoomDetails = roomType != null || furnishingStatus != null || minRent != null || maxRent != null
                || coupleFriendly || genderPreferenceFilter != null;
        boolean includeSeekers = (listingType == null || peopleSegment) && !hasRoomDetails;

        String viewerGender = GenderPreference.sqlFilterValue(
                GenderPreference.effectiveRoomFinderGender(seeker.getRoomFinderGender(), seeker.getGender()));
        String viewerOwnGender = GenderPreference.sqlFilterValue(GenderPreference.fromGender(seeker.getGender()));

        String citySlug = LocationSlugNormalizer.normalizeSearchSlug(cityParam);
        boolean hasPoint = lat != null && lng != null;
        boolean explicitIndia = "INDIA".equalsIgnoreCase(modeParam);
        boolean explicitCityFirst = "CITY_FIRST".equalsIgnoreCase(modeParam);

        if (explicitIndia || (!hasPoint && citySlug == null)) {
            return getIndiaFeed(seeker, cursorParam, safeSize, gender, genderPreferenceFilter, coupleFriendly,
                    minAge, maxAge, smokingOnly, dietOnly, minRent, maxRent, listingType, roomType,
                    furnishingStatus, includeSeekers, viewerGender, viewerOwnGender);
        }

        if (citySlug != null || explicitCityFirst) {
            String effectiveSlug = citySlug != null ? citySlug : "unknown";
            String matchToken = effectiveSlug.replace('-', ' ');
            return getCityFirstFeed(seeker, effectiveSlug, matchToken, hasPoint,
                    hasPoint ? lat : 0.0, hasPoint ? lng : 0.0,
                    cursorParam, safeSize, gender, genderPreferenceFilter, coupleFriendly,
                    minAge, maxAge, smokingOnly, dietOnly, minRent, maxRent, listingType, roomType,
                    furnishingStatus, includeSeekers, viewerGender, viewerOwnGender);
        }

        // Legacy backward-compatible RADIUS mode when only lat/lng are provided
        int clampedRadiusKm = expandIfEmpty
                ? MAX_RADIUS_KM
                : Math.clamp(radiusKm, MIN_RADIUS_KM, MAX_RADIUS_KM);
        double radiusMeters = clampedRadiusKm * 1000.0;

        boolean viewerHasLifestyle = matchingEngine.hasCompletedLifestyle(seeker);
        String viewerSmoking = viewerHasLifestyle && seeker.getSmokingHabit() != null ? seeker.getSmokingHabit().name() : null;
        double viewerCleanliness = viewerHasLifestyle ? matchingEngine.cleanlinessScore(seeker.getCleanlinessLevel()) : 0.5;
        double viewerSleep = viewerHasLifestyle ? matchingEngine.sleepScore(seeker.getSleepSchedule()) : 0.5;
        double viewerGuest = viewerHasLifestyle ? matchingEngine.guestScore(seeker.getGuestTolerance()) : 0.5;
        double viewerDiet = viewerHasLifestyle ? matchingEngine.dietScore(seeker.getDietaryPreference()) : 0.4;

        long totalElements = listingRepository.countCandidates(
                lat, lng, radiusMeters, currentUserId, gender, minAge, maxAge,
                smokingOnly, dietOnly, minRent, maxRent, listingType, roomType, furnishingStatus,
                includeSeekers, coupleFriendly, genderPreferenceFilter, viewerGender, viewerOwnGender);
        boolean expanded = false;
        if (expandIfEmpty && totalElements == 0) {
            radiusMeters = ANYWHERE_METERS;
            sortBy = "DISTANCE";
            totalElements = listingRepository.countCandidates(
                    lat, lng, radiusMeters, currentUserId, gender, minAge, maxAge,
                    smokingOnly, dietOnly, minRent, maxRent, listingType, roomType, furnishingStatus,
                    includeSeekers, coupleFriendly, genderPreferenceFilter, viewerGender, viewerOwnGender);
            expanded = totalElements > 0;
        }
        List<DiscoveryCandidateProjection> candidates = listingRepository.findCandidateIdsWithDistance(
                lat, lng, radiusMeters, currentUserId, gender, minAge, maxAge,
                smokingOnly, dietOnly, minRent, maxRent, listingType, roomType, furnishingStatus,
                includeSeekers, coupleFriendly, genderPreferenceFilter, viewerGender, viewerOwnGender, sortBy,
                viewerHasLifestyle, viewerSmoking, viewerCleanliness, viewerSleep, viewerGuest, viewerDiet,
                safeSize, safePage * safeSize);

        List<DiscoveryCardResponse> content = buildCards(seeker, candidates);

        int totalPages = safeSize > 0 ? (int) Math.ceil((double) totalElements / safeSize) : 0;
        boolean isLast = totalPages == 0 || safePage + 1 >= totalPages;

        return DiscoveryFeedResponse.builder()
                .content(content)
                .page(safePage)
                .size(safeSize)
                .totalElements(totalElements)
                .totalPages(totalPages)
                .isLast(isLast)
                .expanded(expanded)
                .feedMode("RADIUS")
                .hasMore(!isLast)
                .build();
    }

    private DiscoveryFeedResponse getCityFirstFeed(
            AppUser seeker,
            String citySlug,
            String cityMatchToken,
            boolean hasPoint,
            double lat,
            double lng,
            String cursorParam,
            int safeSize,
            String gender,
            String genderPreferenceFilter,
            boolean coupleFriendly,
            Integer minAge,
            Integer maxAge,
            boolean smokingOnly,
            boolean dietOnly,
            Integer minRent,
            Integer maxRent,
            String listingType,
            String roomType,
            String furnishingStatus,
            boolean includeSeekers,
            String viewerGender,
            String viewerOwnGender
    ) {
        DiscoveryCursor decoded = DiscoveryCursor.decode(cursorParam);
        int startTier = (decoded != null && "CITY_FIRST".equals(decoded.mode())) ? decoded.tier() : 1;
        Long t1LastDistM = (decoded != null && startTier == 1) ? decoded.lastDistM() : null;
        UUID t1LastId = (decoded != null && startTier == 1) ? decoded.lastId() : null;
        Long t2LastDistM = (decoded != null && startTier == 2) ? decoded.lastDistM() : null;
        UUID t2LastId = (decoded != null && startTier == 2) ? decoded.lastId() : null;

        List<DiscoveryCandidateProjection> collected = new ArrayList<>(safeSize + 1);
        int remaining = safeSize + 1;

        if (startTier == 1) {
            List<DiscoveryCandidateProjection> tier1 = listingRepository.findCityTierCandidates(
                    true, citySlug, cityMatchToken, hasPoint, lat, lng, seeker.getId(),
                    gender, minAge, maxAge, smokingOnly, dietOnly, minRent, maxRent,
                    listingType, roomType, furnishingStatus, includeSeekers,
                    coupleFriendly, genderPreferenceFilter, viewerGender, viewerOwnGender,
                    t1LastDistM, t1LastId, remaining);
            collected.addAll(tier1);
            remaining -= tier1.size();
        }

        if (remaining > 0) {
            List<DiscoveryCandidateProjection> tier2 = listingRepository.findCityTierCandidates(
                    false, citySlug, cityMatchToken, hasPoint, lat, lng, seeker.getId(),
                    gender, minAge, maxAge, smokingOnly, dietOnly, minRent, maxRent,
                    listingType, roomType, furnishingStatus, includeSeekers,
                    coupleFriendly, genderPreferenceFilter, viewerGender, viewerOwnGender,
                    t2LastDistM, t2LastId, remaining);
            collected.addAll(tier2);
        }

        boolean hasMore = collected.size() > safeSize;
        List<DiscoveryCandidateProjection> pageRows = hasMore
                ? collected.subList(0, safeSize)
                : collected;

        String nextCursor = null;
        if (hasMore && !pageRows.isEmpty()) {
            DiscoveryCandidateProjection last = pageRows.get(pageRows.size() - 1);
            int lastTier = last.getTier() != null ? last.getTier() : 2;
            nextCursor = DiscoveryCursor.forCity(lastTier, last.getDistanceM(), last.getCandidateId()).encode();
        }

        List<DiscoveryCardResponse> content = buildCards(seeker, pageRows);

        return DiscoveryFeedResponse.builder()
                .content(content)
                .page(0)
                .size(safeSize)
                .totalElements(content.size())
                .totalPages(hasMore ? 2 : 1)
                .isLast(!hasMore)
                .expanded(pageRows.stream().anyMatch(r -> Integer.valueOf(2).equals(r.getTier())))
                .feedMode("CITY_FIRST")
                .nextCursor(nextCursor)
                .hasMore(hasMore)
                .build();
    }

    private DiscoveryFeedResponse getIndiaFeed(
            AppUser seeker,
            String cursorParam,
            int safeSize,
            String gender,
            String genderPreferenceFilter,
            boolean coupleFriendly,
            Integer minAge,
            Integer maxAge,
            boolean smokingOnly,
            boolean dietOnly,
            Integer minRent,
            Integer maxRent,
            String listingType,
            String roomType,
            String furnishingStatus,
            boolean includeSeekers,
            String viewerGender,
            String viewerOwnGender
    ) {
        DiscoveryCursor decoded = DiscoveryCursor.decode(cursorParam);
        Long lastCityRn = (decoded != null && "INDIA".equals(decoded.mode())) ? decoded.lastCityRn() : null;
        java.time.OffsetDateTime lastCreatedAt = (decoded != null && "INDIA".equals(decoded.mode())) ? decoded.lastCreatedAt() : null;
        UUID lastId = (decoded != null && "INDIA".equals(decoded.mode())) ? decoded.lastId() : null;

        List<DiscoveryCandidateProjection> fetched = listingRepository.findIndiaDiversifiedCandidates(
                seeker.getId(), gender, minAge, maxAge, smokingOnly, dietOnly, minRent, maxRent,
                listingType, roomType, furnishingStatus, includeSeekers,
                coupleFriendly, genderPreferenceFilter, viewerGender, viewerOwnGender,
                lastCityRn, lastCreatedAt, lastId, safeSize + 1);

        boolean hasMore = fetched.size() > safeSize;
        List<DiscoveryCandidateProjection> pageRows = hasMore
                ? fetched.subList(0, safeSize)
                : fetched;

        String nextCursor = null;
        if (hasMore && !pageRows.isEmpty()) {
            DiscoveryCandidateProjection last = pageRows.get(pageRows.size() - 1);
            nextCursor = DiscoveryCursor.forIndia(
                    last.getCityRn() != null ? last.getCityRn() : 1L,
                    last.getSortCreatedAt(),
                    last.getCandidateId()).encode();
        }

        List<DiscoveryCardResponse> content = buildCards(seeker, pageRows);

        return DiscoveryFeedResponse.builder()
                .content(content)
                .page(0)
                .size(safeSize)
                .totalElements(content.size())
                .totalPages(hasMore ? 2 : 1)
                .isLast(!hasMore)
                .expanded(false)
                .feedMode("INDIA")
                .nextCursor(nextCursor)
                .hasMore(hasMore)
                .build();
    }

    private List<DiscoveryCardResponse> buildCards(AppUser viewer, List<DiscoveryCandidateProjection> candidates) {
        if (candidates.isEmpty()) return List.of();

        List<UUID> listingIds = new ArrayList<>();
        List<UUID> seekerIds = new ArrayList<>();
        for (DiscoveryCandidateProjection row : candidates) {
            if (DiscoveryCandidateProjection.KIND_SEEKER.equals(row.getKind())) {
                seekerIds.add(row.getCandidateId());
            } else {
                listingIds.add(row.getCandidateId());
            }
        }

        Map<UUID, Listing> listingById = new HashMap<>();
        if (!listingIds.isEmpty()) {
            for (Listing listing : listingRepository.findAllWithHostByIdIn(listingIds)) {
                listingById.put(listing.getId(), listing);
            }
        }
        Set<UUID> likedListingIds = listingIds.isEmpty()
                ? Set.of()
                : new HashSet<>(likeRepository.findLikedListingIds(viewer.getId(), listingIds));
        Map<UUID, Integer> likeCounts = engagementCounts.likes(listingIds);
        Map<UUID, Integer> commentCounts = engagementCounts.comments(listingIds);
        Map<UUID, AppUser> seekerById = new HashMap<>();
        if (!seekerIds.isEmpty()) {
            for (AppUser user : userRepository.findAllById(seekerIds)) {
                seekerById.put(user.getId(), user);
            }
        }

        Set<UUID> blockedUserIds = new HashSet<>(blockRepository.findBlockedUserIdsByBlockerId(viewer.getId()));
        blockedUserIds.addAll(blockRepository.findBlockerIdsByBlockedId(viewer.getId()));

        List<DiscoveryCardResponse> cards = new ArrayList<>();
        for (DiscoveryCandidateProjection row : candidates) {
            Double rawKm = row.getDistanceKm();
            double distanceKm = rawKm == null ? 0.0 : roundToOneDecimal(rawKm);
            Integer tier = row.getTier();
            if (DiscoveryCandidateProjection.KIND_SEEKER.equals(row.getKind())) {
                AppUser user = seekerById.get(row.getCandidateId());
                if (user == null || !isVisible(user, blockedUserIds)) continue;
                cards.add(seekerCard(viewer, user, distanceKm, tier));
            } else {
                Listing listing = listingById.get(row.getCandidateId());
                if (listing == null) continue;
                if (!isVisible(listing.getHostUser(), blockedUserIds)) continue;
                cards.add(listingCard(viewer, listing, distanceKm, tier, likedListingIds.contains(listing.getId()))
                        .toBuilder()
                        .likesCount(likeCounts.getOrDefault(listing.getId(), 0))
                        .commentsCount(commentCounts.getOrDefault(listing.getId(), 0))
                        .build());
            }
        }
        return cards;
    }

    private boolean isVisible(AppUser user, Set<UUID> blockedUserIds) {
        return !blockedUserIds.contains(user.getId())
                && !Boolean.TRUE.equals(user.getIsSuspended())
                && Boolean.TRUE.equals(user.getIsActive());
    }

    private DiscoveryCardResponse listingCard(AppUser viewer, Listing listing, double distanceKm, Integer tier, boolean likedByMe) {
        AppUser host = listing.getHostUser();
        MatchingHeuristicEngine.MatchResult match = listing.isMatchApplicable()
                ? matchingEngine.evaluate(viewer, host)
                : MatchingHeuristicEngine.MatchResult.incomplete();
        boolean coupleFriendly = Boolean.TRUE.equals(listing.getCoupleFriendly())
                || listing.getGenderPreference() == GenderPreference.COUPLE_ONLY;
        return personCard(host, match)
                .hostResidency(listing.getHostResidency())
                .matchApplies(listing.isMatchApplicable())
                .houseRules(listing.getHouseRules())
                .listingId(listing.getId())
                .title(listing.getTitle())
                .listingType(listing.getListingType())
                .roomType(listing.getRoomType())
                .furnishingStatus(listing.getFurnishingStatus())
                .rentAmount(listing.getRentAmount())
                .depositAmount(listing.getDepositAmount())
                .localityName(listing.getLocalityName())
                .city(listing.getCity())
                .district(listing.getDistrict())
                .genderPreference(listing.getGenderPreference())
                .coupleFriendly(coupleFriendly)
                .tier(tier)
                .distanceKm(distanceKm)
                .photoUrls(listing.getPhotoUrls())
                .videoUrls(listing.getVideoUrls())
                .likedByMe(likedByMe)
                .viewsCount(listing.getViewsCount() != null ? listing.getViewsCount() : 0)
                .createdAt(listing.getCreatedAt())
                .build();
    }

    private DiscoveryCardResponse seekerCard(AppUser viewer, AppUser seeker, double distanceKm, Integer tier) {
        MatchingHeuristicEngine.MatchResult match = matchingEngine.evaluate(viewer, seeker);
        String locality = seeker.getTargetSearchLocality() != null && !seeker.getTargetSearchLocality().isBlank()
                ? seeker.getTargetSearchLocality()
                : seeker.getLastKnownLocality();
        return personCard(seeker, match)
                .listingId(null)
                .title(null)
                .listingType(ListingType.NEED_ROOM)
                .localityName(locality != null && !locality.isBlank() ? locality : "Nearby")
                .tier(tier)
                .distanceKm(distanceKm)
                .photoUrls(List.of())
                .createdAt(seeker.getRoomFinderSince())
                .seekerGoal(seeker.getRoomFinderGoal())
                .build();
    }

    private DiscoveryCardResponse.DiscoveryCardResponseBuilder personCard(
            AppUser person, MatchingHeuristicEngine.MatchResult match) {
        int age = Period.between(person.getDateOfBirth(), LocalDate.now()).getYears();
        return DiscoveryCardResponse.builder()
                .hostUserId(person.getId())
                .hostName(person.getFullName())
                .hostAge(age)
                .hostGender(person.getGender())
                .occupationTitle(person.getOccupationTitle())
                .avatarUrl(person.getAvatarUrl())
                .matchPercentage(match.matchPercentage())
                .compatibilityHighlights(match.compatibilityHighlights());
    }

    private double roundToOneDecimal(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private String normalizeGender(String genderParam) {
        if (genderParam == null || genderParam.isBlank() || "ANY".equalsIgnoreCase(genderParam)) {
            return null;
        }
        try {
            return Gender.valueOf(genderParam.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid gender filter: " + genderParam);
        }
    }

    private String normalizeGenderPreference(String prefParam) {
        if (prefParam == null || prefParam.isBlank() || "ANY".equalsIgnoreCase(prefParam) || "ALL".equalsIgnoreCase(prefParam)) {
            return null;
        }
        try {
            return GenderPreference.valueOf(prefParam.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid genderPreference filter: " + prefParam);
        }
    }

    private String normalizeListingType(String listingTypeParam) {
        if (listingTypeParam == null || listingTypeParam.isBlank() || "ANY".equalsIgnoreCase(listingTypeParam)) {
            return null;
        }
        try {
            return ListingType.valueOf(listingTypeParam.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid listingType filter: " + listingTypeParam);
        }
    }

    private String normalizeRoomType(String roomTypeParam) {
        if (roomTypeParam == null || roomTypeParam.isBlank() || "ANY".equalsIgnoreCase(roomTypeParam)) {
            return null;
        }
        try {
            return com.matcher.matchmate_backend.model.enums.listing.RoomType.valueOf(roomTypeParam.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid roomType filter: " + roomTypeParam);
        }
    }

    private String normalizeFurnishingStatus(String furnishingParam) {
        if (furnishingParam == null || furnishingParam.isBlank() || "ANY".equalsIgnoreCase(furnishingParam)) {
            return null;
        }
        try {
            return com.matcher.matchmate_backend.model.enums.listing.FurnishingStatus.valueOf(furnishingParam.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid furnishingStatus filter: " + furnishingParam);
        }
    }

    private String normalizeSortBy(String sortByParam) {
        if (sortByParam == null || sortByParam.isBlank()) {
            return "DISTANCE";
        }
        String upper = sortByParam.trim().toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "BEST_MATCH", "MATCH" -> "BEST_MATCH";
            case "PRICE_LOW_HIGH", "PRICE_ASC", "RENT_ASC" -> "PRICE_LOW_HIGH";
            case "PRICE_HIGH_LOW", "PRICE_DESC", "RENT_DESC" -> "PRICE_HIGH_LOW";
            case "NEWEST", "RECENT" -> "NEWEST";
            default -> "DISTANCE";
        };
    }
}
