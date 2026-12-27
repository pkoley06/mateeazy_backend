package com.matcher.matchmate_backend.controller;

import com.matcher.matchmate_backend.dto.response.DiscoveryFeedResponse;
import com.matcher.matchmate_backend.security.AuthenticatedUserPrincipal;
import com.matcher.matchmate_backend.service.DiscoveryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Milestone 4 Step 4.3 + V48 City-First / India Fallback / Couple Filters. */
@RestController
@RequestMapping("/api/v1/discovery")
public class DiscoveryController {

    private final DiscoveryService discoveryService;

    public DiscoveryController(DiscoveryService discoveryService) {
        this.discoveryService = discoveryService;
    }

    @GetMapping
    public ResponseEntity<DiscoveryFeedResponse> getFeed(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(defaultValue = "10") int radiusKm,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String mode,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) String gender,
            @RequestParam(required = false) String genderPreference,
            @RequestParam(required = false) Boolean coupleFriendly,
            @RequestParam(required = false) Integer minAge,
            @RequestParam(required = false) Integer maxAge,
            @RequestParam(required = false) String smoking,
            @RequestParam(required = false) String diet,
            @RequestParam(required = false) Integer minRent,
            @RequestParam(required = false) Integer maxRent,
            @RequestParam(required = false) String listingType,
            @RequestParam(required = false) String roomType,
            @RequestParam(required = false) String furnishingStatus,
            @RequestParam(defaultValue = "DISTANCE") String sortBy,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean expandIfEmpty
    ) {
        DiscoveryFeedResponse response = discoveryService.getFeed(
                principal.getUserId(), lat, lng, radiusKm, city, mode, cursor,
                gender, genderPreference, coupleFriendly,
                minAge, maxAge, smoking, diet,
                minRent, maxRent, listingType, roomType, furnishingStatus, sortBy, page, size, expandIfEmpty);
        return ResponseEntity.ok(response);
    }
}
