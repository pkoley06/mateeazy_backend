package com.matcher.matchmate_backend.controller.admin;

import com.matcher.matchmate_backend.dto.response.AdminRatingResponse;
import com.matcher.matchmate_backend.dto.response.PageResponse;
import com.matcher.matchmate_backend.service.RatingService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Admin Console user-rating moderation & tracking endpoint (/api/v1/admin/ratings). */
@RestController
@RequestMapping("/api/v1/admin/ratings")
public class AdminRatingController {

    private final RatingService ratingService;

    public AdminRatingController(RatingService ratingService) {
        this.ratingService = ratingService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<AdminRatingResponse>> list(
            @RequestParam(required = false) Integer score,
            @RequestParam(required = false) Integer maxScore,
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) UUID raterId,
            @RequestParam(required = false) UUID rateeId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime dateTo,
            @RequestParam(required = false) Boolean editedOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(ratingService.listAdminRatings(
                score, maxScore, userId, raterId, rateeId, search, dateFrom, dateTo, editedOnly, page, size));
    }
}
