package com.matcher.matchmate_backend.service;

import com.matcher.matchmate_backend.dto.request.SubmitRatingRequest;
import com.matcher.matchmate_backend.dto.response.AdminRatingResponse;
import com.matcher.matchmate_backend.dto.response.ConversationRatingResponse;
import com.matcher.matchmate_backend.dto.response.PageResponse;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.Conversation;
import com.matcher.matchmate_backend.model.entity.ConversationRatingPrompt;
import com.matcher.matchmate_backend.model.entity.Listing;
import com.matcher.matchmate_backend.model.entity.Message;
import com.matcher.matchmate_backend.model.entity.UserRating;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.ConversationRatingPromptRepository;
import com.matcher.matchmate_backend.repository.ConversationRepository;
import com.matcher.matchmate_backend.repository.MessageRepository;
import com.matcher.matchmate_backend.repository.UserRatingRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Mutual post-conversation rating eligibility, upsert/recompute, prompt dismissal, and admin tracking (V48). */
@Service
public class RatingService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final UserRatingRepository ratingRepository;
    private final ConversationRatingPromptRepository promptRepository;
    private final AppUserRepository userRepository;
    private final long promptInactivityHours;

    public RatingService(
            ConversationRepository conversationRepository,
            MessageRepository messageRepository,
            UserRatingRepository ratingRepository,
            ConversationRatingPromptRepository promptRepository,
            AppUserRepository userRepository,
            @Value("${app.ratings.prompt-inactivity-hours:24}") long promptInactivityHours
    ) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.ratingRepository = ratingRepository;
        this.promptRepository = promptRepository;
        this.userRepository = userRepository;
        this.promptInactivityHours = Math.max(0, promptInactivityHours);
    }

    @Transactional(readOnly = true)
    public ConversationRatingResponse getConversationRating(UUID conversationId, UUID viewerUserId) {
        Conversation conversation = requireParticipantConversation(conversationId, viewerUserId);
        AppUser other = otherParticipant(conversation, viewerUserId);
        return buildState(conversationId, conversation.getLastMessageAt(), viewerUserId, other.getId(),
                Boolean.TRUE.equals(other.getIsTeam()));
    }

    @Transactional
    public ConversationRatingResponse submitRating(UUID conversationId, UUID viewerUserId, SubmitRatingRequest request) {
        Conversation conversation = requireParticipantConversation(conversationId, viewerUserId);
        AppUser other = otherParticipant(conversation, viewerUserId);
        UUID otherId = other.getId();
        boolean otherIsTeam = Boolean.TRUE.equals(other.getIsTeam());
        OffsetDateTime fallbackLastMessageAt = conversation.getLastMessageAt();
        if (otherIsTeam) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Team conversations cannot be rated");
        }
        if (viewerUserId.equals(otherId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot rate yourself");
        }

        long myCount = messageRepository.countByConversationIdAndSenderIdAndIsDeletedFalse(conversationId, viewerUserId);
        long otherCount = messageRepository.countByConversationIdAndSenderIdAndIsDeletedFalse(conversationId, otherId);
        if (myCount < 1 || otherCount < 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Both participants must send at least one message before rating");
        }

        int score = request.getScore();
        if (score < 1 || score > 5) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Score must be between 1 and 5");
        }

        String comment = StringUtils.hasText(request.getComment()) ? request.getComment().trim() : null;
        UUID listingId = conversation.getListing() != null ? conversation.getListing().getId() : null;

        ratingRepository.upsertRating(conversationId, viewerUserId, otherId, listingId, (short) score, comment);
        promptRepository.upsertDismissed(conversationId, viewerUserId);
        userRepository.recomputeRatingStats(otherId);

        return buildState(conversationId, fallbackLastMessageAt, viewerUserId, otherId, false);
    }

    @Transactional
    public ConversationRatingResponse dismissPrompt(UUID conversationId, UUID viewerUserId) {
        Conversation conversation = requireParticipantConversation(conversationId, viewerUserId);
        AppUser other = otherParticipant(conversation, viewerUserId);
        UUID otherId = other.getId();
        boolean otherIsTeam = Boolean.TRUE.equals(other.getIsTeam());
        OffsetDateTime fallbackLastMessageAt = conversation.getLastMessageAt();
        promptRepository.upsertDismissed(conversationId, viewerUserId);
        return buildState(conversationId, fallbackLastMessageAt, viewerUserId, otherId, otherIsTeam);
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminRatingResponse> listAdminRatings(
            Integer score,
            Integer maxScore,
            UUID userId,
            UUID raterId,
            UUID rateeId,
            String search,
            OffsetDateTime dateFrom,
            OffsetDateTime dateTo,
            Boolean editedOnly,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.clamp(size, 1, 100);
        PageRequest pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "updatedAt"));

        Specification<UserRating> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (score != null) {
                predicates.add(cb.equal(root.get("score"), score.shortValue()));
            }
            if (maxScore != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("score"), maxScore.shortValue()));
            }
            if (userId != null) {
                predicates.add(cb.or(
                        cb.equal(root.get("rater").get("id"), userId),
                        cb.equal(root.get("ratee").get("id"), userId)));
            }
            if (raterId != null) {
                predicates.add(cb.equal(root.get("rater").get("id"), raterId));
            }
            if (rateeId != null) {
                predicates.add(cb.equal(root.get("ratee").get("id"), rateeId));
            }
            if (StringUtils.hasText(search)) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("rater").get("fullName")), pattern),
                        cb.like(cb.lower(root.get("ratee").get("fullName")), pattern)));
            }
            if (dateFrom != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), dateFrom));
            }
            if (dateTo != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), dateTo));
            }
            if (Boolean.TRUE.equals(editedOnly)) {
                predicates.add(cb.greaterThan(root.get("updatedAt"), root.get("createdAt")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<UserRating> result = ratingRepository.findAll(spec, pageable);
        return PageResponse.of(result, this::toAdminResponse);
    }

    private ConversationRatingResponse buildState(
            UUID conversationId,
            OffsetDateTime fallbackLastMessageAt,
            UUID viewerUserId,
            UUID otherId,
            boolean otherIsTeam
    ) {
        if (otherIsTeam) {
            return ConversationRatingResponse.builder()
                    .canRate(false)
                    .shouldPrompt(false)
                    .build();
        }
        long myCount = messageRepository.countByConversationIdAndSenderIdAndIsDeletedFalse(conversationId, viewerUserId);
        long otherCount = messageRepository.countByConversationIdAndSenderIdAndIsDeletedFalse(conversationId, otherId);
        boolean canRate = myCount >= 1 && otherCount >= 1;

        UserRating existing = ratingRepository
                .findByConversationIdAndRaterIdAndRateeId(conversationId, viewerUserId, otherId)
                .orElse(null);

        ConversationRatingPrompt prompt = promptRepository
                .findById(new ConversationRatingPrompt.PromptKey(conversationId, viewerUserId))
                .orElse(null);

        OffsetDateTime lastSentAt = messageRepository
                .findTopByConversationIdAndIsDeletedFalseOrderBySentAtDesc(conversationId)
                .map(Message::getSentAt)
                .orElse(fallbackLastMessageAt);

        boolean inactiveEnough = lastSentAt != null
                && !lastSentAt.plusHours(promptInactivityHours).isAfter(OffsetDateTime.now());

        boolean shouldPrompt = myCount >= 2
                && otherCount >= 2
                && inactiveEnough
                && existing == null
                && (prompt == null || prompt.getDismissedAt() == null);

        ConversationRatingResponse.MyRating myRating = existing == null ? null
                : ConversationRatingResponse.MyRating.builder()
                        .score(existing.getScore())
                        .comment(existing.getComment())
                        .createdAt(existing.getCreatedAt())
                        .updatedAt(existing.getUpdatedAt())
                        .build();

        return ConversationRatingResponse.builder()
                .canRate(canRate)
                .shouldPrompt(shouldPrompt)
                .myRating(myRating)
                .dismissedAt(prompt != null ? prompt.getDismissedAt() : null)
                .build();
    }

    private Conversation requireParticipantConversation(UUID conversationId, UUID userId) {
        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Conversation not found"));
        boolean isOne = conversation.getUserOne().getId().equals(userId);
        boolean isTwo = conversation.getUserTwo().getId().equals(userId);
        if (!isOne && !isTwo) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not a participant in this conversation");
        }
        return conversation;
    }

    private AppUser otherParticipant(Conversation conversation, UUID viewerUserId) {
        return conversation.getUserOne().getId().equals(viewerUserId)
                ? conversation.getUserTwo()
                : conversation.getUserOne();
    }

    private AdminRatingResponse toAdminResponse(UserRating r) {
        Listing listing = r.getListing();
        boolean edited = r.getUpdatedAt() != null
                && r.getCreatedAt() != null
                && r.getUpdatedAt().isAfter(r.getCreatedAt());
        return AdminRatingResponse.builder()
                .id(r.getId())
                .conversationId(r.getConversation().getId())
                .raterId(r.getRater().getId())
                .raterName(r.getRater().getFullName())
                .raterAvatarUrl(r.getRater().getAvatarUrl())
                .rateeId(r.getRatee().getId())
                .rateeName(r.getRatee().getFullName())
                .rateeAvatarUrl(r.getRatee().getAvatarUrl())
                .listingId(listing != null ? listing.getId() : null)
                .listingTitle(listing != null ? listing.getTitle() : null)
                .listingCity(listing != null ? listing.getCity() : null)
                .score(r.getScore())
                .comment(r.getComment())
                .edited(edited)
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .build();
    }
}
