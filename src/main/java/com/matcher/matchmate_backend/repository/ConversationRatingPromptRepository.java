package com.matcher.matchmate_backend.repository;

import com.matcher.matchmate_backend.model.entity.ConversationRatingPrompt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface ConversationRatingPromptRepository
        extends JpaRepository<ConversationRatingPrompt, ConversationRatingPrompt.PromptKey> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            INSERT INTO conversation_rating_prompts (conversation_id, user_id, dismissed_at)
            VALUES (:conversationId, :userId, now())
            ON CONFLICT (conversation_id, user_id)
            DO UPDATE SET dismissed_at = now()
            """, nativeQuery = true)
    void upsertDismissed(
            @Param("conversationId") UUID conversationId,
            @Param("userId") UUID userId);
}
