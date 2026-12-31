package com.matcher.matchmate_backend.dto.response;

import com.matcher.matchmate_backend.model.enums.listing.FacilitySharing;
import com.matcher.matchmate_backend.model.enums.listing.FurnishingStatus;
import com.matcher.matchmate_backend.model.enums.listing.GenderPreference;
import com.matcher.matchmate_backend.model.enums.listing.ListingType;
import com.matcher.matchmate_backend.model.enums.listing.RoomType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Shared response shape for create/get/list-mine. Superset of the §6.6 create-response
 * fields (id, hostUserId, status, createdAt) plus the full listing detail.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ListingResponse {
    private UUID id;
    private UUID hostUserId;
    private String status; // "PUBLISHED" or "UNAVAILABLE", derived from isAvailable
    private ListingType listingType;
    private String title;
    private Integer rentAmount;
    private Integer depositAmount;
    private RoomType roomType;
    private FurnishingStatus furnishingStatus;
    private Double latitude;
    private Double longitude;
    private String localityName;
    private String city;
    private String district;
    private String stateName;
    private String citySlug;
    private String metroSlug;
    private String districtSlug;
    private String stateSlug;
    private String postalCode;
    private String description;
    private List<String> photoUrls;
    private List<String> videoUrls;
    private LocalDate moveInDate;
    private List<String> amenities;
    private List<String> houseRules;
    private GenderPreference genderPreference;
    private Boolean coupleFriendly;
    /** Derived from {@link #genderPreference}; kept so older clients keep working. */
    private Boolean openToAllGenders;
    private Boolean isAvailable;
    /** SHARED / PRIVATE; null when the host never said. */
    private FacilitySharing kitchenType;
    private FacilitySharing washroomType;
    /** Null when the host never said. */
    private com.matcher.matchmate_backend.model.enums.listing.HostResidency hostResidency;
    /** False when the host's habits are irrelevant to the seeker; no match is sent then. */
    private Boolean matchApplies;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** Totals shown on the room card. Filled by the list and detail endpoints, 0 otherwise. */
    private Integer likesCount;
    private Integer commentsCount;
    private Integer viewsCount;

    // Host metadata, so Room Details can render the host card without
    // depending on a Discover card being passed through navigation.
    private String hostName;
    private Integer hostAge;
    private String hostAvatarUrl;
    private String hostOccupationTitle;
    private Boolean isRoomSeekerHost;

    // Viewer-relative; only filled by GET /listings/{id} for someone else's room.
    private Integer matchPercentage;
    private List<String> compatibilityHighlights;
}
