package com.matcher.matchmate_backend.service;

import com.matcher.matchmate_backend.dto.request.ListingCreateRequest;
import com.matcher.matchmate_backend.dto.request.ListingUpdateRequest;
import com.matcher.matchmate_backend.dto.response.ListingResponse;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.Listing;
import com.matcher.matchmate_backend.model.enums.listing.GenderPreference;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.ListingRepository;
import com.matcher.matchmate_backend.storage.StorageService;
import jakarta.transaction.Transactional;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Listings owned by app users: create / read / list-mine plus owner-only update and delete.
 */
@Service
public class ListingService {

    /** SRID 4326 = WGS 84, same standard used by every column/query in this codebase. */
    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory(new PrecisionModel(), 4326);

    private final ListingRepository listingRepository;
    private final AppUserRepository userRepository;
    private final NotificationService notificationService;
    private final StorageService storageService;
    private final MatchingHeuristicEngine matchingEngine;
    private final ListingEngagementCounts engagementCounts;

    public ListingService(
            ListingRepository listingRepository,
            AppUserRepository userRepository,
            NotificationService notificationService,
            StorageService storageService,
            MatchingHeuristicEngine matchingEngine,
            ListingEngagementCounts engagementCounts
    ) {
        this.listingRepository = listingRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.storageService = storageService;
        this.matchingEngine = matchingEngine;
        this.engagementCounts = engagementCounts;
    }

    /** Fills the like and comment totals of a page of rooms, in two queries. */
    public List<ListingResponse> withEngagement(List<ListingResponse> responses) {
        List<UUID> ids = responses.stream().map(ListingResponse::getId).toList();
        var likes = engagementCounts.likes(ids);
        var comments = engagementCounts.comments(ids);
        responses.forEach(r -> {
            r.setLikesCount(likes.getOrDefault(r.getId(), 0));
            r.setCommentsCount(comments.getOrDefault(r.getId(), 0));
        });
        return responses;
    }

    @Transactional
    public ListingResponse create(UUID hostUserId, ListingCreateRequest request) {
        AppUser host = userRepository.findById(hostUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        requireMediaWithinLimit(request.getPhotoUrls(), request.getVideoUrls());
        Listing listing = Listing.builder()
                .hostUser(host)
                .listingType(request.getListingType())
                .title(request.getTitle())
                .rentAmount(request.getRentAmount())
                .depositAmount(request.getDepositAmount())
                .roomType(request.getRoomType())
                .furnishingStatus(request.getFurnishingStatus())
                .location(toPoint(request.getLatitude(), request.getLongitude()))
                .localityName(request.getLocalityName())
                .city(request.getCity())
                .district(trimToNull(request.getDistrict()))
                .stateName(trimToNull(request.getStateName()))
                .postalCode(trimToNull(request.getPostalCode()))
                .description(request.getDescription())
                .photoUrls(request.getPhotoUrls() != null ? new ArrayList<>(request.getPhotoUrls()) : new ArrayList<>())
                .videoUrls(request.getVideoUrls() != null ? new ArrayList<>(request.getVideoUrls()) : new ArrayList<>())
                .moveInDate(request.getMoveInDate())
                .amenities(request.getAmenities() != null ? new ArrayList<>(request.getAmenities()) : new ArrayList<>())
                .houseRules(request.getHouseRules() != null ? new ArrayList<>(request.getHouseRules()) : new ArrayList<>())
                .genderPreference(resolveGenderPreference(request.getGenderPreference(), request.getOpenToAllGenders(), host))
                .coupleFriendly(Boolean.TRUE.equals(request.getCoupleFriendly()))
                .kitchenType(request.getKitchenType())
                .washroomType(request.getWashroomType())
                .hostResidency(request.getHostResidency())
                .isAvailable(true)
                .build();

        listing.syncDerivedFields();
        Listing saved = listingRepository.save(listing);
        notificationService.notifyMatchingSeekersForNewListing(saved);
        return toResponse(saved);
    }

    /**
     * Owner-only partial update. Fields left {@code null} in the request keep their stored
     * value, so the client may send the whole pre-filled form or only the delta.
     */
    @Transactional
    public ListingResponse update(UUID requesterUserId, UUID listingId, ListingUpdateRequest request) {
        Listing listing = findOwnedListing(requesterUserId, listingId);

        // Content is editable for 24h after posting; hiding / showing the listing stays available.
        // A room listed before "who will they live with?" existed may answer it once at any age.
        boolean firstResidencyAnswer = listing.getHostResidency() == null && !changesContent(request);
        if (isEditWindowClosed(listing)
                && (changesContent(request) || (request.getHostResidency() != null && !firstResidencyAnswer))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "A listing can only be edited within 24 hours of posting. You can still hide it or delete it.");
        }

        if (request.getListingType() != null) listing.setListingType(request.getListingType());
        if (request.getTitle() != null && !request.getTitle().isBlank()) listing.setTitle(request.getTitle().trim());
        if (request.getRentAmount() != null) listing.setRentAmount(request.getRentAmount());
        if (request.getDepositAmount() != null) listing.setDepositAmount(request.getDepositAmount());
        if (request.getRoomType() != null) listing.setRoomType(request.getRoomType());
        if (request.getFurnishingStatus() != null) listing.setFurnishingStatus(request.getFurnishingStatus());
        if (request.getLatitude() != null && request.getLongitude() != null) {
            listing.setLocation(toPoint(request.getLatitude(), request.getLongitude()));
        }
        if (request.getLocalityName() != null && !request.getLocalityName().isBlank()) {
            listing.setLocalityName(request.getLocalityName().trim());
        }
        if (request.getCity() != null && !request.getCity().isBlank()) listing.setCity(request.getCity().trim());
        if (request.getDistrict() != null) listing.setDistrict(trimToNull(request.getDistrict()));
        if (request.getStateName() != null) listing.setStateName(trimToNull(request.getStateName()));
        if (request.getPostalCode() != null) listing.setPostalCode(trimToNull(request.getPostalCode()));
        if (request.getDescription() != null) listing.setDescription(request.getDescription());
        requireMediaWithinLimit(
                request.getPhotoUrls() != null ? request.getPhotoUrls() : listing.getPhotoUrls(),
                request.getVideoUrls() != null ? request.getVideoUrls() : listing.getVideoUrls());
        List<String> removedVideoUrls = List.of();
        if (request.getVideoUrls() != null) {
            removedVideoUrls = (listing.getVideoUrls() != null ? listing.getVideoUrls() : List.<String>of()).stream()
                    .filter(url -> !request.getVideoUrls().contains(url))
                    .toList();
            listing.setVideoUrls(new ArrayList<>(request.getVideoUrls()));
        }
        List<String> removedPhotoUrls = List.of();
        if (request.getPhotoUrls() != null) {
            List<String> previousPhotoUrls = listing.getPhotoUrls();
            removedPhotoUrls = previousPhotoUrls.stream()
                    .filter(url -> !request.getPhotoUrls().contains(url))
                    .toList();
            listing.setPhotoUrls(new ArrayList<>(request.getPhotoUrls()));
        }
        if (request.getMoveInDate() != null) {
            if (!request.getMoveInDate().equals(listing.getMoveInDate())) listing.setMoveInExpiredNotifiedAt(null);
            listing.setMoveInDate(request.getMoveInDate());
        }
        if (request.getAmenities() != null) listing.setAmenities(new ArrayList<>(request.getAmenities()));
        if (request.getHouseRules() != null) listing.setHouseRules(new ArrayList<>(request.getHouseRules()));
        if (request.getGenderPreference() != null) {
            listing.setGenderPreference(request.getGenderPreference());
        } else if (request.getOpenToAllGenders() != null) {
            listing.setGenderPreference(GenderPreference.fromLegacy(request.getOpenToAllGenders(), listing.getHostUser().getGender()));
        }
        if (request.getCoupleFriendly() != null) {
            listing.setCoupleFriendly(request.getCoupleFriendly());
        }
        listing.syncDerivedFields();
        if (request.getIsAvailable() != null) listing.setIsAvailable(request.getIsAvailable());
        if (request.getKitchenType() != null) listing.setKitchenType(request.getKitchenType());
        if (request.getWashroomType() != null) listing.setWashroomType(request.getWashroomType());
        if (request.getHostResidency() != null) listing.setHostResidency(request.getHostResidency());

        ListingResponse response = toResponse(listingRepository.save(listing));
        // Best-effort cleanup of photos the owner just removed. Never fails the request.
        removedPhotoUrls.stream().filter(storageService::isManagedUrl).forEach(storageService::delete);
        removedVideoUrls.stream().filter(storageService::isManagedUrl).forEach(storageService::delete);
        return response;
    }

    /** Owner-only hard delete. Likes, comments and reports cascade at the database level (V8). */
    @Transactional
    public void delete(UUID requesterUserId, UUID listingId) {
        Listing listing = findOwnedListing(requesterUserId, listingId);
        List<String> photoUrls = new ArrayList<>(listing.getPhotoUrls());
        if (listing.getVideoUrls() != null) photoUrls.addAll(listing.getVideoUrls());
        listingRepository.delete(listing);
        photoUrls.stream().filter(storageService::isManagedUrl).forEach(storageService::delete);
    }

    @Transactional
    public ListingResponse getById(UUID listingId, UUID viewerId) {
        Listing listing = listingRepository.findById(listingId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Listing not found"));
        AppUser host = listing.getHostUser();
        if (host != null && (!Boolean.TRUE.equals(host.getIsActive()) || Boolean.TRUE.equals(host.getIsSuspended()))) {
            // Disabled, deleted or suspended hosts are excluded from discovery; keep direct links consistent.
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Listing not found");
        }
        boolean isHost = host != null && viewerId != null && viewerId.equals(host.getId());
        if (!isHost) {
            listingRepository.incrementViewsCount(listingId);
            listing.setViewsCount((listing.getViewsCount() != null ? listing.getViewsCount() : 0) + 1);
        }
        ListingResponse response = toResponse(listing);
        withEngagement(List.of(response));
        if (listing.isMatchApplicable()) addCompatibility(response, viewerId, host);
        return response;
    }

    @Transactional
    public List<ListingResponse> getMine(UUID hostUserId) {
        return withEngagement(
                listingRepository.findByHostUserId(hostUserId).stream().map(this::toResponse).toList());
    }

    /** Same score and tags as the Discover card, so a room opened any other way shows them too. */
    private void addCompatibility(ListingResponse response, UUID viewerId, AppUser host) {
        if (viewerId == null || host == null || viewerId.equals(host.getId())) return;
        userRepository.findById(viewerId).ifPresent(viewer -> {
            MatchingHeuristicEngine.MatchResult match = matchingEngine.evaluate(viewer, host);
            response.setMatchPercentage(match.matchPercentage());
            response.setCompatibilityHighlights(match.compatibilityHighlights());
        });
    }

    /** How long after posting the owner may still change a listing's content. */
    static final java.time.Duration EDIT_WINDOW = java.time.Duration.ofHours(24);

    private static boolean isEditWindowClosed(Listing listing) {
        return listing.getCreatedAt() != null
                && listing.getCreatedAt().plus(EDIT_WINDOW).isBefore(java.time.OffsetDateTime.now());
    }

    /** True when the request touches anything other than availability and host residency. */
    private static boolean changesContent(ListingUpdateRequest r) {
        return r.getListingType() != null || r.getTitle() != null || r.getRentAmount() != null
                || r.getDepositAmount() != null || r.getRoomType() != null || r.getFurnishingStatus() != null
                || r.getLatitude() != null || r.getLongitude() != null || r.getLocalityName() != null
                || r.getCity() != null || r.getDistrict() != null || r.getStateName() != null || r.getPostalCode() != null
                || r.getDescription() != null || r.getPhotoUrls() != null || r.getVideoUrls() != null || r.getMoveInDate() != null
                || r.getAmenities() != null || r.getHouseRules() != null || r.getGenderPreference() != null
                || r.getCoupleFriendly() != null
                || r.getOpenToAllGenders() != null || r.getKitchenType() != null || r.getWashroomType() != null;
    }

    private Listing findOwnedListing(UUID requesterUserId, UUID listingId) {
        Listing listing = listingRepository.findById(listingId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Listing not found"));
        if (listing.getHostUser() == null || !listing.getHostUser().getId().equals(requesterUserId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only manage your own listings");
        }
        return listing;
    }

    private Point toPoint(double latitude, double longitude) {
        return GEOMETRY_FACTORY.createPoint(new Coordinate(longitude, latitude));
    }

    /** Explicit preference wins; otherwise bridge the legacy boolean; otherwise open to all. */
    /** Photos and videos share one allowance, so the app can show them in a single row. */
    public static final int MAX_MEDIA_ITEMS = 10;

    static void requireMediaWithinLimit(List<String> photoUrls, List<String> videoUrls) {
        int total = (photoUrls != null ? photoUrls.size() : 0) + (videoUrls != null ? videoUrls.size() : 0);
        if (total > MAX_MEDIA_ITEMS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "At most " + MAX_MEDIA_ITEMS + " photos and videos per listing");
        }
    }

    public static GenderPreference resolveGenderPreference(GenderPreference explicit, Boolean legacyOpenToAll, AppUser host) {
        if (explicit != null) return explicit;
        return GenderPreference.fromLegacy(legacyOpenToAll, host != null ? host.getGender() : null);
    }

    public static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * Maps an entity to its API shape. Must run inside a transaction (or with the host
     * already fetched) because {@code hostUser} is lazy and open-in-view is disabled.
     */
    public ListingResponse toResponse(Listing listing) {
        Point location = listing.getLocation();
        AppUser host = listing.getHostUser();

        String hostName = null;
        Integer hostAge = null;
        String hostAvatarUrl = null;
        String hostOccupationTitle = null;
        Boolean hostIsSeeker = null;
        if (host != null) {
            hostName = host.getFullName();
            hostAvatarUrl = host.getAvatarUrl();
            hostOccupationTitle = host.getOccupationTitle();
            hostIsSeeker = host.getIsLookingForRoom();
            if (host.getDateOfBirth() != null) {
                hostAge = Period.between(host.getDateOfBirth(), LocalDate.now()).getYears();
            }
        }

        return ListingResponse.builder()
                .id(listing.getId())
                .hostUserId(host != null ? host.getId() : null)
                .status(Boolean.TRUE.equals(listing.getIsAvailable()) ? "PUBLISHED" : "UNAVAILABLE")
                .listingType(listing.getListingType())
                .title(listing.getTitle())
                .rentAmount(listing.getRentAmount())
                .depositAmount(listing.getDepositAmount())
                .roomType(listing.getRoomType())
                .furnishingStatus(listing.getFurnishingStatus())
                .latitude(location != null ? location.getY() : null)
                .longitude(location != null ? location.getX() : null)
                .localityName(listing.getLocalityName())
                .city(listing.getCity())
                .district(listing.getDistrict())
                .stateName(listing.getStateName())
                .citySlug(listing.getCitySlug())
                .metroSlug(listing.getMetroSlug())
                .districtSlug(listing.getDistrictSlug())
                .stateSlug(listing.getStateSlug())
                .postalCode(listing.getPostalCode())
                .description(listing.getDescription())
                .photoUrls(listing.getPhotoUrls())
                .videoUrls(listing.getVideoUrls() != null ? listing.getVideoUrls() : List.of())
                .moveInDate(listing.getMoveInDate())
                .amenities(listing.getAmenities())
                .houseRules(listing.getHouseRules() != null ? listing.getHouseRules() : new ArrayList<>())
                .genderPreference(listing.getGenderPreference())
                .coupleFriendly(Boolean.TRUE.equals(listing.getCoupleFriendly())
                        || listing.getGenderPreference() == GenderPreference.COUPLE_ONLY)
                .openToAllGenders(listing.isOpenToAllGenders())
                .isAvailable(listing.getIsAvailable())
                .kitchenType(listing.getKitchenType())
                .washroomType(listing.getWashroomType())
                .hostResidency(listing.getHostResidency())
                .matchApplies(listing.isMatchApplicable())
                .createdAt(listing.getCreatedAt())
                .updatedAt(listing.getUpdatedAt())
                .viewsCount(listing.getViewsCount() != null ? listing.getViewsCount() : 0)
                .hostName(hostName)
                .hostAge(hostAge)
                .hostAvatarUrl(hostAvatarUrl)
                .hostOccupationTitle(hostOccupationTitle)
                .isRoomSeekerHost(hostIsSeeker)
                .build();
    }
}
