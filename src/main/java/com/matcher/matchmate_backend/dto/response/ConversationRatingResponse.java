package com.matcher.matchmate_backend.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

/** GET/PUT /api/v1/chat/conversations/{conversationId}/rating and POST .../dismiss */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConversationRatingResponse {

    /** True once both participants have sent at least 1 non-deleted message each. */
    private boolean canRate;

    /** True when both sent >= 2 messages, chat idle >= configured hours, not yet rated, not dismissed. */
    private boolean shouldPrompt;

    private MyRating myRating;

    private OffsetDateTime dismissedAt;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MyRating {
        private int score;
        private String comment;
        private OffsetDateTime createdAt;
        private OffsetDateTime updatedAt;
    }
}
