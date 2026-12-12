package com.matcher.matchmate_backend.repository;

import com.matcher.matchmate_backend.model.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

    Optional<Conversation> findByUserOneIdAndUserTwoId(UUID userOneId, UUID userTwoId);

    /**
     * Admin chat log: conversations with at least one message whose participants match [q] (a
     * lower-cased "%name%" pattern, "%" for all). With [team] only the MateEazy Team inbox, otherwise
     * only person-to-person chats.
     */
    @Query("SELECT c FROM Conversation c WHERE c.lastMessageAt IS NOT NULL "
            + "AND (LOWER(c.userOne.fullName) LIKE :q OR LOWER(c.userTwo.fullName) LIKE :q) "
            + "AND ((:team = true AND (c.userOne.isTeam = true OR c.userTwo.isTeam = true)) "
            + "  OR (:team = false AND c.userOne.isTeam = false AND c.userTwo.isTeam = false)) "
            + "ORDER BY c.lastMessageAt DESC")
    org.springframework.data.domain.Page<Conversation> adminSearch(
            @Param("q") String q, @Param("team") boolean team,
            org.springframework.data.domain.Pageable pageable);

    /** Every conversation involving this user (either side of the pair), newest activity first. */
    @Query("SELECT c FROM Conversation c WHERE c.userOne.id = :userId OR c.userTwo.id = :userId " +
            "ORDER BY c.lastMessageAt DESC NULLS LAST")
    List<Conversation> findAllInvolvingUser(@Param("userId") UUID userId);
}
