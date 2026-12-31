package com.matcher.matchmate_backend.dto.response;

import com.matcher.matchmate_backend.model.enums.auth.Gender;
import com.matcher.matchmate_backend.model.enums.listing.FurnishingStatus;
import com.matcher.matchmate_backend.model.enums.listing.GenderPreference;
import com.matcher.matchmate_backend.model.enums.listing.ListingType;
import com.matcher.matchmate_backend.model.enums.listing.RoomType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

/**
 * One card in the discovery feed — see "MatchMate Technical Architecture.md" §6.4.
 * <p>
 * Either a room listing or a person in Room Finder Mode. For a person, {@code listingType} is
 * {@code NEED_ROOM} and {@code listingId}, {@code title}, {@code roomType}, {@code furnishingStatus},
 * {@code rentAmount}, {@code depositAmount}, {@code city} and {@code genderPreference} are null;
 * {@code hostUserId} is that person's user id.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class DiscoveryCardResponse {
    /** Null for a Room Finder Mode card (no listing row exists). */
    private UUID listingId;
    private String title;
    /** The host of the listing, or the person seeking a room. */
    private UUID hostUserId;
    private String hostName;
    private Integer hostAge;
    private Gender hostGender;
    private String occupationTitle;
    private String avatarUrl;
    private ListingType listingType;
    private RoomType roomType;
    private FurnishingStatus furnishingStatus;
    private Integer rentAmount;
    private Integer depositAmount;
    private String localityName;
    private String city;
    private String district;
    private GenderPreference genderPreference;
    /** Facility flag (V48); always true when genderPreference is COUPLE_ONLY. */
    private Boolean coupleFriendly;
    private Double distanceKm;
    /** City-first discovery tier: 1 = same city/metro/district, 2 = outside searched city. */
    private Integer tier;
    /** Room cards only. Null when the host never said. */
    private com.matcher.matchmate_backend.model.enums.listing.HostResidency hostResidency;
    /** Room cards only: false when the host's habits are irrelevant, so no match is sent. */
    private Boolean matchApplies;
    /** Room cards only, so the client can check them against the viewer's habits. */
    private List<String> houseRules;
    /** Null when either side hasn't finished the lifestyle questionnaire yet. */
    private Integer matchPercentage;
    private List<String> compatibilityHighlights;
    private List<String> photoUrls;
    /** Walkthrough clips, shown after the photos in the card's carousel. Empty for people cards. */
    private List<String> videoUrls;
    /**
     * Whether the viewer has liked this listing, so the feed's heart needs no request of its
     * own per card. Null for a Room Finder Mode card (nothing to like).
     */
    private Boolean likedByMe;
    /** Room cards only: how many people liked the room, commented, or opened room details. */
    private Integer likesCount;
    private Integer commentsCount;
    private Integer viewsCount;
    /** When the listing was posted, or when the person started Room Finder Mode. */
    private java.time.OffsetDateTime createdAt;
    /** Room Finder cards only: ROOM (finding a room) or MATE (finding a flatmate). */
    private com.matcher.matchmate_backend.model.enums.listing.RoomFinderGoal seekerGoal;
}
