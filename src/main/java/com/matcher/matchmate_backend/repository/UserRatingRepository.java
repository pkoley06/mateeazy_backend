package com.matcher.matchmate_backend.repository;

import com.matcher.matchmate_backend.model.entity.UserRating;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRatingRepository extends JpaRepository<UserRating, UUID>, JpaSpecificationExecutor<UserRating> {

    Optional<UserRating> findByConversationIdAndRaterIdAndRateeId(UUID conversationId, UUID raterId, UUID rateeId);

    Optional<UserRating> findByConversationIdAndRaterId(UUID conversationId, UUID raterId);

    /**
     * Race-safe atomic upsert so concurrent submits or repeated edits never create duplicate rows
     * and always keep updated_at distinct from created_at after an edit.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            INSERT INTO user_ratings (id, conversation_id, rater_id, ratee_id, listing_id, score, comment, created_at, updated_at)
            VALUES (
                gen_random_uuid(),
                CAST(:conversationId AS uuid),
                CAST(:raterId AS uuid),
                CAST(:rateeId AS uuid),
                CAST(:listingId AS uuid),
                CAST(:score AS smallint),
                CAST(:comment AS text),
                now(),
                now()
            )
            ON CONFLICT (conversation_id, rater_id, ratee_id)
            DO UPDATE SET
                score = EXCLUDED.score,
                comment = EXCLUDED.comment,
                listing_id = COALESCE(EXCLUDED.listing_id, user_ratings.listing_id),
                updated_at = now()
            """, nativeQuery = true)
    void upsertRating(
            @Param("conversationId") UUID conversationId,
            @Param("raterId") UUID raterId,
            @Param("rateeId") UUID rateeId,
            @Param("listingId") UUID listingId,
            @Param("score") short score,
            @Param("comment") String comment);
}
