package com.matcher.matchmate_backend;

import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.Listing;
import com.matcher.matchmate_backend.model.enums.auth.Gender;
import com.matcher.matchmate_backend.model.enums.auth.PrimaryAuthProvider;
import com.matcher.matchmate_backend.model.enums.lifestyle.CleanlinessLevel;
import com.matcher.matchmate_backend.model.enums.lifestyle.DietaryPreference;
import com.matcher.matchmate_backend.model.enums.lifestyle.GuestTolerance;
import com.matcher.matchmate_backend.model.enums.lifestyle.SleepSchedule;
import com.matcher.matchmate_backend.model.enums.lifestyle.SmokingHabit;
import com.matcher.matchmate_backend.model.enums.listing.FurnishingStatus;
import com.matcher.matchmate_backend.model.enums.listing.ListingType;
import com.matcher.matchmate_backend.model.enums.listing.RoomType;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.ListingRepository;
import com.matcher.matchmate_backend.security.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Milestone 4 end-to-end test: real PostGIS in a Testcontainers-managed Postgres, hitting
 * GET /api/v1/discovery exactly as the Flutter app would (JWT bearer auth included).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class DiscoveryFeedIntegrationTest {

    // Same image docker-compose.yml uses for local dev, so the spatial SQL behaves identically.
    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>(DockerImageName.parse("postgis/postgis:16-3.4-alpine")
                    .asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void overrideDatasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AppUserRepository userRepository;
    @Autowired
    private ListingRepository listingRepository;
    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory(new PrecisionModel(), 4326);

    // Central Kolkata, same default the app falls back to.
    private static final double SEEKER_LAT = 22.5726;
    private static final double SEEKER_LNG = 88.3639;

    private String seekerToken;

    @BeforeEach
    void seedData() {
        listingRepository.deleteAll();
        userRepository.deleteAll();

        AppUser seeker = userRepository.save(completeUser("seeker-uid", "Seeker", nearbyPoint(0, 0), true));
        seekerToken = jwtTokenProvider.generateToken(seeker.getId(), seeker.getFirebaseUid());

        // Within the default 10km radius, onboarded, lifestyle fully answered -> should appear with a score.
        AppUser nearHost = userRepository.save(completeUser("near-uid", "Near Host", nearbyPoint(0.02, 0.02), true));
        listingRepository.save(listingFor(nearHost, nearbyPoint(0.02, 0.02)));

        // Far outside the radius (~110km away at this latitude) -> must be excluded by ST_DWithin.
        AppUser farHost = userRepository.save(completeUser("far-uid", "Far Host", nearbyPoint(1.0, 1.0), true));
        listingRepository.save(listingFor(farHost, nearbyPoint(1.0, 1.0)));

        // Nearby but never finished onboarding -> must be excluded (BACKEND_PROGRESS.md: placeholder users).
        AppUser incompleteHost = userRepository.save(completeUser("incomplete-uid", "Incomplete Host", nearbyPoint(0.01, 0.01), false));
        listingRepository.save(listingFor(incompleteHost, nearbyPoint(0.01, 0.01)));

        // Room Finder Mode on, searching ~5km away, no listing of their own -> appears as a NEED_ROOM
        // person card under "All" and "Flatmates", never under "Rooms".
        AppUser flatmate = completeUser("flatmate-uid", "Nearby Flatmate", nearbyPoint(0.3, 0.3), true);
        flatmate.setIsLookingForRoom(true);
        flatmate.setTargetSearchLocation(nearbyPoint(0.04, 0.04));
        flatmate.setTargetSearchLocality("Park Street");
        userRepository.save(flatmate);

        // Room Finder Mode off -> a plain user with no listing never shows up.
        userRepository.save(completeUser("lurker-uid", "Lurker", nearbyPoint(0.01, 0.01), true));
    }

    @Test
    void discoveryFeedAppliesRadiusAndOnboardingFilters() throws Exception {
        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                // Listing at ~3km sorts before the seeker searching ~6km away.
                .andExpect(jsonPath("$.content[0].hostName").value("Near Host"))
                .andExpect(jsonPath("$.content[0].listingType").value("HAVE_ROOM"))
                .andExpect(jsonPath("$.content[0].listingId").isNotEmpty())
                .andExpect(jsonPath("$.content[0].matchPercentage").value(100))
                .andExpect(jsonPath("$.content[0].distanceKm").isNumber())
                .andExpect(jsonPath("$.content[1].hostName").value("Nearby Flatmate"))
                .andExpect(jsonPath("$.content[1].listingType").value("NEED_ROOM"))
                .andExpect(jsonPath("$.content[1].listingId").isEmpty())
                .andExpect(jsonPath("$.content[1].localityName").value("Park Street"))
                .andExpect(jsonPath("$.content[1].rentAmount").isEmpty())
                .andExpect(jsonPath("$.content[1].matchPercentage").value(100));
    }

    @Test
    void roomsSegmentExcludesRoomFinderUsers() throws Exception {
        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10")
                        .param("listingType", "HAVE_ROOM"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].hostName").value("Near Host"));
    }

    @Test
    void flatmatesSegmentReturnsOnlyRoomFinderUsers() throws Exception {
        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10")
                        .param("listingType", "NEED_ROOM"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].hostName").value("Nearby Flatmate"))
                .andExpect(jsonPath("$.content[0].listingType").value("NEED_ROOM"));
    }

    @Test
    void flatmatesSegmentIgnoresRoomOnlyFilters() throws Exception {
        // A room type / budget left over from the Rooms tab must not empty the people feed.
        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10")
                        .param("listingType", "NEED_ROOM")
                        .param("roomType", "SHARE")
                        .param("maxRent", "5000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].hostName").value("Nearby Flatmate"));
    }

    @Test
    void budgetOnAllShowsRoomsOnly() throws Exception {
        // Every card must meet every filter; a person has no rent, so a budget leaves rooms only.
        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10")
                        .param("maxRent", "10000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].hostName").value("Near Host"));
    }

    @Test
    void nonSmokingFilterHonoursTheRoomsHouseRules() throws Exception {
        AppUser ruleHost = completeUser("rule-uid", "Rule Host", nearbyPoint(0.03, 0.03), true);
        ruleHost.setSmokingHabit(SmokingHabit.REGULAR_SMOKER);
        ruleHost = userRepository.save(ruleHost);
        Listing ruled = listingFor(ruleHost, nearbyPoint(0.03, 0.03));
        ruled.setHouseRules(new java.util.ArrayList<>(java.util.List.of("No Smoking")));
        listingRepository.save(ruled);

        AppUser smokerHost = completeUser("smoker-uid", "Smoker Host", nearbyPoint(0.025, 0.025), true);
        smokerHost.setSmokingHabit(SmokingHabit.REGULAR_SMOKER);
        smokerHost = userRepository.save(smokerHost);
        listingRepository.save(listingFor(smokerHost, nearbyPoint(0.025, 0.025)));

        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10")
                        .param("listingType", "HAVE_ROOM")
                        .param("smoking", "NON_SMOKER_ONLY"))
                .andExpect(status().isOk())
                // Near Host (non-smoker) and Rule Host (smoker, but a no-smoking room); not Smoker Host.
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].hostName").value("Near Host"))
                .andExpect(jsonPath("$.content[1].hostName").value("Rule Host"));
    }

    @Test
    void ownerListedRoomHasNoMatchAndItsOwnersHabitsCountForNothing() throws Exception {
        // A non-smoking owner who does not live there, with no house rules.
        AppUser owner = userRepository.save(completeUser("owner-uid", "Owner", nearbyPoint(0.001, 0.001), true));
        Listing owned = listingFor(owner, nearbyPoint(0.001, 0.001));
        owned.setHostResidency(com.matcher.matchmate_backend.model.enums.listing.HostResidency.OWNER);
        listingRepository.save(owned);

        // Nearest first by distance, but behind the scored room under Best Match.
        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10")
                        .param("listingType", "HAVE_ROOM")
                        .param("sortBy", "BEST_MATCH"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].hostName").value("Near Host"))
                .andExpect(jsonPath("$.content[0].matchApplies").value(true))
                .andExpect(jsonPath("$.content[1].hostName").value("Owner"))
                .andExpect(jsonPath("$.content[1].matchApplies").value(false))
                .andExpect(jsonPath("$.content[1].matchPercentage").doesNotExist());

        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10")
                        .param("listingType", "HAVE_ROOM")
                        .param("smoking", "NON_SMOKER_ONLY")
                        .param("diet", "VEGETARIAN_ONLY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].hostName").value("Near Host"));
    }

    @Test
    void familyRoomIsOnlyForPeopleLookingAsAFamily() throws Exception {
        AppUser family = userRepository.save(completeUser("family-uid", "Family Host", nearbyPoint(0.025, 0.025), true));
        Listing forFamily = listingFor(family, nearbyPoint(0.025, 0.025));
        forFamily.setGenderPreference(com.matcher.matchmate_backend.model.enums.listing.GenderPreference.FAMILY);
        listingRepository.save(forFamily);

        // The seeker is a single man, so the family room is not shown to him.
        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10")
                        .param("listingType", "HAVE_ROOM"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].hostName").value("Near Host"));

        // The same person, looking as a family, sees the open room and the family room.
        AppUser asFamily = completeUser("as-family-uid", "Looking As Family", nearbyPoint(0, 0), true);
        asFamily.setRoomFinderGender(com.matcher.matchmate_backend.model.enums.listing.GenderPreference.FAMILY);
        asFamily = userRepository.save(asFamily);
        String familyToken = jwtTokenProvider.generateToken(asFamily.getId(), asFamily.getFirebaseUid());
        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + familyToken)
                        .param("lat", String.valueOf(SEEKER_LAT))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10")
                        .param("listingType", "HAVE_ROOM"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[1].hostName").value("Family Host"))
                .andExpect(jsonPath("$.content[1].genderPreference").value("FAMILY"));
    }

    @Test
    void emptyAreaShowsTheNearestOnlyWhenAsked() throws Exception {
        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT + 3))
                        .param("lng", String.valueOf(SEEKER_LNG + 3))
                        .param("radiusKm", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.expanded").value(false));

        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT + 3))
                        .param("lng", String.valueOf(SEEKER_LNG + 3))
                        .param("radiusKm", "10")
                        .param("expandIfEmpty", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expanded").value(true))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].hostName").value("Far Host"));
    }

    @Test
    void unpickedRadiusLooksFiftyKilometresOut() throws Exception {
        // About 22 km north of the rooms: outside 10 km, inside 50 km.
        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT + 0.2))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10"))
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/v1/discovery")
                        .header("Authorization", "Bearer " + seekerToken)
                        .param("lat", String.valueOf(SEEKER_LAT + 0.2))
                        .param("lng", String.valueOf(SEEKER_LNG))
                        .param("radiusKm", "10")
                        .param("expandIfEmpty", "true"))
                .andExpect(jsonPath("$.expanded").value(false))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        mockMvc.perform(get("/api/v1/discovery"))
                .andExpect(status().isUnauthorized());
    }

    private Point nearbyPoint(double latOffset, double lngOffset) {
        return GEOMETRY_FACTORY.createPoint(new Coordinate(SEEKER_LNG + lngOffset, SEEKER_LAT + latOffset));
    }

    private Listing listingFor(AppUser host, Point location) {
        return Listing.builder()
                .hostUser(host)
                .listingType(ListingType.HAVE_ROOM)
                .rentAmount(9000)
                .depositAmount(18000)
                .roomType(RoomType.PRIVATE)
                .furnishingStatus(FurnishingStatus.SEMI_FURNISHED)
                .location(location)
                .localityName("Test Locality")
                .city("Kolkata")
                .isAvailable(true)
                .build();
    }

    private AppUser completeUser(String firebaseUid, String name, Point location, boolean onboardingCompleted) {
        return AppUser.builder()
                .firebaseUid(firebaseUid)
                .primaryAuthProvider(PrimaryAuthProvider.GOOGLE)
                .fullName(name)
                .gender(Gender.MALE)
                .dateOfBirth(LocalDate.of(1998, 1, 1))
                .smokingHabit(SmokingHabit.NON_SMOKER)
                .dietaryPreference(DietaryPreference.VEGETARIAN)
                .sleepSchedule(SleepSchedule.NIGHT_OWL)
                .cleanlinessLevel(CleanlinessLevel.VERY_CLEAN)
                .guestTolerance(GuestTolerance.NEVER)
                .lastKnownLocation(location)
                .onboardingCompleted(onboardingCompleted)
                // Off unless a test opts in; real new accounts default to on.
                .isLookingForRoom(false)
                .build();
    }
}
