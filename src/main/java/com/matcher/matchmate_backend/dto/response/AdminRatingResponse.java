package com.matcher.matchmate_backend.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Row in GET /api/v1/admin/ratings. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminRatingResponse {
    private UUID id;
    private UUID conversationId;

    private UUID raterId;
    private String raterName;
    private String raterAvatarUrl;

    private UUID rateeId;
    private String rateeName;
    private String rateeAvatarUrl;

    private UUID listingId;
    private String listingTitle;
    private String listingCity;

    private int score;
    private String comment;
    private boolean edited;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
