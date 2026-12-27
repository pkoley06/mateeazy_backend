package com.matcher.matchmate_backend.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Tracks when a user dismissed the automatic inline rating prompt for a conversation (V48). */
@Entity
@Table(name = "conversation_rating_prompts")
@IdClass(ConversationRatingPrompt.PromptKey.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConversationRatingPrompt {

    @Id
    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "dismissed_at")
    private OffsetDateTime dismissedAt;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PromptKey implements Serializable {
        private UUID conversationId;
        private UUID userId;
    }
}
