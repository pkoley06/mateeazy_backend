package com.matcher.matchmate_backend.service;

import com.matcher.matchmate_backend.dto.request.CommunityCommentCreateRequest;
import com.matcher.matchmate_backend.dto.request.CommunityPostCreateRequest;
import com.matcher.matchmate_backend.dto.request.CommunityPostUpdateRequest;
import com.matcher.matchmate_backend.dto.response.CommunityCommentResponse;
import com.matcher.matchmate_backend.dto.response.CommunityCommentLikeResponse;
import com.matcher.matchmate_backend.dto.response.CommunityLikeToggleResponse;
import com.matcher.matchmate_backend.dto.response.CommunityPostResponse;
import com.matcher.matchmate_backend.dto.response.UserSummaryResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.CommunityComment;
import com.matcher.matchmate_backend.model.entity.CommunityCommentLike;
import com.matcher.matchmate_backend.model.entity.CommunityPost;
import com.matcher.matchmate_backend.model.entity.CommunityPostLike;
import com.matcher.matchmate_backend.model.entity.Listing;
import com.matcher.matchmate_backend.model.entity.UserHiddenPost;
import com.matcher.matchmate_backend.model.enums.community.CommunityPostCategory;
import com.matcher.matchmate_backend.model.enums.community.CommunityPostStatus;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.CommunityCommentLikeRepository;
import com.matcher.matchmate_backend.repository.CommunityCommentRepository;
import com.matcher.matchmate_backend.repository.CommunityPostLikeRepository;
import com.matcher.matchmate_backend.repository.CommunityPostRepository;
import com.matcher.matchmate_backend.repository.ListingRepository;
import com.matcher.matchmate_backend.repository.UserHiddenPostRepository;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class CommunityPostService {

    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory(new PrecisionModel(), 4326);
    private static final double EARTH_RADIUS_KM = 6371.0;
    /** Deepest reply level: 0 = comment, 1 = reply, 2 = reply to a reply. */
    private static final int MAX_COMMENT_DEPTH = 2;

    private final CommunityPostRepository communityPostRepository;
    private final CommunityPostLikeRepository communityPostLikeRepository;
    private final CommunityCommentRepository communityCommentRepository;
    private final CommunityCommentLikeRepository communityCommentLikeRepository;
    private final AppUserRepository appUserRepository;
    private final ListingRepository listingRepository;
    private final UserHiddenPostRepository userHiddenPostRepository;
    private final UserFollowService userFollowService;
    private final NotificationService notificationService;

    public CommunityPostService(
            CommunityPostRepository communityPostRepository,
            CommunityPostLikeRepository communityPostLikeRepository,
            CommunityCommentRepository communityCommentRepository,
            CommunityCommentLikeRepository communityCommentLikeRepository,
            AppUserRepository appUserRepository,
            ListingRepository listingRepository,
            UserHiddenPostRepository userHiddenPostRepository,
            UserFollowService userFollowService,
            NotificationService notificationService
    ) {
        this.notificationService = notificationService;
        this.communityPostRepository = communityPostRepository;
        this.communityPostLikeRepository = communityPostLikeRepository;
        this.communityCommentRepository = communityCommentRepository;
        this.communityCommentLikeRepository = communityCommentLikeRepository;
        this.appUserRepository = appUserRepository;
        this.listingRepository = listingRepository;
        this.userHiddenPostRepository = userHiddenPostRepository;
        this.userFollowService = userFollowService;
    }

    @Transactional(readOnly = true)
    public Page<CommunityPostResponse> getFeed(
            UUID currentUserId,
            Double latitude,
            Double longitude,
            Double radiusKm,
            CommunityPostCategory category,
            Pageable pageable
    ) {
        Point userLocation = null;
        double radiusMeters = 50000; // default 50km
        if (latitude != null && longitude != null) {
            userLocation = GEOMETRY_FACTORY.createPoint(new Coordinate(longitude, latitude));
            if (radiusKm != null && radiusKm > 0) {
                radiusMeters = radiusKm * 1000;
            }
        }

        String categoryFilter = (category != null && category != CommunityPostCategory.ALL) ? category.name() : null;

        Page<CommunityPost> postsPage = communityPostRepository.findPostsWithinRadius(
                userLocation,
                radiusMeters,
                categoryFilter,
                pageable
        );

        Set<UUID> hiddenPostIds = (currentUserId != null)
                ? userHiddenPostRepository.findByUserId(currentUserId).stream()
                    .map(h -> h.getPost().getId()).collect(Collectors.toSet())
                : Collections.emptySet();

        List<CommunityPost> filteredList = postsPage.getContent().stream()
                .filter(p -> !hiddenPostIds.contains(p.getId()))
                .toList();

        List<UUID> postIds = filteredList.stream().map(CommunityPost::getId).toList();
        Set<UUID> likedPostIds = (currentUserId != null && !postIds.isEmpty())
                ? communityPostLikeRepository.findByUserIdAndPostIdIn(currentUserId, postIds).stream()
                    .map(CommunityPostLike::getPostId).collect(Collectors.toSet())
                : Collections.emptySet();

        final Point finalUserLocation = userLocation;
        List<CommunityPostResponse> responses = filteredList.stream()
                .map(post -> toPostResponse(post, likedPostIds.contains(post.getId()), finalUserLocation))
                .toList();

        return new PageImpl<>(responses, pageable, postsPage.getTotalElements());
    }

    @Transactional(readOnly = true)
    public CommunityPostResponse getPostById(UUID postId, UUID currentUserId) {
        CommunityPost post = communityPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Community post not found: " + postId));
        // A post an admin archived is gone for everyone but its author (shared links included).
        boolean isAuthor = currentUserId != null && currentUserId.equals(post.getAuthor().getId());
        if (post.getStatus() != CommunityPostStatus.ACTIVE && !isAuthor) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Community post not found: " + postId);
        }

        boolean isLiked = currentUserId != null && communityPostLikeRepository.existsByPostIdAndUserId(postId, currentUserId);
        return toPostResponse(post, isLiked, null);
    }

    @Transactional
    public CommunityPostResponse createPost(UUID authorId, CommunityPostCreateRequest request) {
        AppUser author = appUserRepository.findById(authorId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found: " + authorId));

        if (Boolean.TRUE.equals(author.getIsSuspended())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Suspended users cannot create community posts");
        }

        Point location = GEOMETRY_FACTORY.createPoint(new Coordinate(request.getLongitude(), request.getLatitude()));

        Listing taggedListing = null;
        if (request.getTaggedListingId() != null) {
            taggedListing = listingRepository.findById(request.getTaggedListingId()).orElse(null);
        }

        CommunityPost post = CommunityPost.builder()
                .author(author)
                .taggedListing(taggedListing)
                .category(request.getCategory())
                .title(request.getTitle().trim())
                .content(request.getContent().trim())
                .priceAmount(request.getCategory() == CommunityPostCategory.MARKETPLACE ? request.getPriceAmount() : null)
                .location(location)
                .localityName(request.getLocalityName().trim())
                .city(request.getCity().trim())
                .imageUrls(request.getImageUrls() != null ? request.getImageUrls() : new ArrayList<>())
                .videoUrls(request.getVideoUrls() != null ? request.getVideoUrls() : new ArrayList<>())
                .likesCount(0)
                .commentsCount(0)
                .isPinned(false)
                .status(CommunityPostStatus.ACTIVE)
                .build();

        CommunityPost saved = communityPostRepository.save(post);
        return toPostResponse(saved, false, location);
    }

    @Transactional
    public CommunityPostResponse updatePost(UUID postId, UUID currentUserId, CommunityPostUpdateRequest request) {
        CommunityPost post = communityPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Community post not found: " + postId));

        if (!post.getAuthor().getId().equals(currentUserId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only edit your own posts");
        }

        // 24-hour edit limit rule
        if (post.getCreatedAt() != null && Duration.between(post.getCreatedAt(), OffsetDateTime.now()).toHours() >= 24) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Posts can only be edited within 24 hours of publishing");
        }

        post.setTitle(request.getTitle().trim());
        post.setContent(request.getContent().trim());
        if (request.getImageUrls() != null) {
            post.setImageUrls(request.getImageUrls());
        }
        if (request.getVideoUrls() != null) {
            post.setVideoUrls(request.getVideoUrls());
        }

        if (request.getTaggedListingId() != null) {
            Listing tagged = listingRepository.findById(request.getTaggedListingId()).orElse(null);
            post.setTaggedListing(tagged);
        } else {
            post.setTaggedListing(null);
        }

        CommunityPost saved = communityPostRepository.save(post);
        boolean isLiked = communityPostLikeRepository.existsByPostIdAndUserId(postId, currentUserId);
        return toPostResponse(saved, isLiked, null);
    }

    @Transactional
    public void hidePost(UUID postId, UUID currentUserId) {
        CommunityPost post = communityPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Community post not found: " + postId));
        AppUser user = appUserRepository.findById(currentUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        if (!userHiddenPostRepository.existsByUserIdAndPostId(currentUserId, postId)) {
            userHiddenPostRepository.save(UserHiddenPost.builder()
                    .user(user)
                    .post(post)
                    .build());
        }
    }

    @Transactional(readOnly = true)
    public List<UserSummaryResponse> getLikers(UUID postId, UUID currentUserId) {
        if (!communityPostRepository.existsById(postId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Community post not found: " + postId);
        }
        List<AppUser> likers = communityPostLikeRepository.findLikersByPostId(postId);
        return likers.stream()
                .map(u -> userFollowService.toUserSummary(u, currentUserId))
                .collect(Collectors.toList());
    }

    @Transactional
    public void deletePost(UUID postId, UUID currentUserId) {
        CommunityPost post = communityPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Community post not found: " + postId));

        if (!post.getAuthor().getId().equals(currentUserId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only delete your own posts");
        }

        communityPostRepository.delete(post);
    }

    @Transactional
    public CommunityLikeToggleResponse toggleLike(UUID postId, UUID currentUserId) {
        CommunityPost post = communityPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Community post not found: " + postId));

        boolean alreadyLiked = communityPostLikeRepository.existsByPostIdAndUserId(postId, currentUserId);
        if (alreadyLiked) {
            communityPostLikeRepository.deleteByPostIdAndUserId(postId, currentUserId);
            communityPostRepository.updateLikesCount(postId, -1);
            int newCount = Math.max(0, post.getLikesCount() - 1);
            return CommunityLikeToggleResponse.builder()
                    .postId(postId)
                    .liked(false)
                    .likesCount(newCount)
                    .build();
        } else {
            CommunityPostLike like = CommunityPostLike.builder()
                    .postId(postId)
                    .userId(currentUserId)
                    .build();
            communityPostLikeRepository.save(like);
            communityPostRepository.updateLikesCount(postId, 1);
            int newCount = post.getLikesCount() + 1;
            AppUser author = post.getAuthor();
            if (author != null && !author.getId().equals(currentUserId)) {
                appUserRepository.findById(currentUserId).ifPresent(liker ->
                        notificationService.notifyAuthorOfPostLike(
                                author, postId, post.getTitle(), currentUserId, liker.getFullName()));
            }
            return CommunityLikeToggleResponse.builder()
                    .postId(postId)
                    .liked(true)
                    .likesCount(newCount)
                    .build();
        }
    }

    @Transactional(readOnly = true)
    public Page<CommunityCommentResponse> getComments(UUID postId, UUID currentUserId, Pageable pageable) {
        if (!communityPostRepository.existsById(postId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Community post not found: " + postId);
        }

        Page<CommunityComment> page = communityCommentRepository.findByPostIdOrderByCreatedAtAsc(postId, pageable);
        List<UUID> ids = page.getContent().stream().map(CommunityComment::getId).toList();
        Map<UUID, Long> counts = new HashMap<>();
        Set<UUID> liked = Set.of();
        if (!ids.isEmpty()) {
            for (Object[] row : communityCommentLikeRepository.countByCommentIds(ids)) {
                counts.put((UUID) row[0], (Long) row[1]);
            }
            if (currentUserId != null) {
                liked = communityCommentLikeRepository.findLikedCommentIds(currentUserId, ids);
            }
        }
        Set<UUID> likedIds = liked;
        return page.map(c -> toCommentResponse(c, counts.getOrDefault(c.getId(), 0L), likedIds.contains(c.getId())));
    }

    @Transactional
    public CommunityCommentResponse addComment(UUID postId, UUID currentUserId, CommunityCommentCreateRequest request) {
        CommunityPost post = communityPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Community post not found: " + postId));

        AppUser user = appUserRepository.findById(currentUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found: " + currentUserId));

        if (Boolean.TRUE.equals(user.getIsSuspended())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Suspended users cannot comment");
        }

        // Replies nest three levels deep (0, 1, 2). Replying at the deepest
        // level attaches to the same parent, so the thread never goes deeper.
        CommunityComment parent = null;
        if (request.getParentId() != null) {
            parent = communityCommentRepository.findById(request.getParentId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Comment not found: " + request.getParentId()));
            if (!parent.getPost().getId().equals(postId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That comment belongs to a different post");
            }
            if (parent.getDepth() >= MAX_COMMENT_DEPTH && parent.getParent() != null) {
                parent = parent.getParent();
            }
        }

        CommunityComment comment = CommunityComment.builder()
                .post(post)
                .user(user)
                .content(request.getContent().trim())
                .parent(parent)
                .depth((short) (parent == null ? 0 : parent.getDepth() + 1))
                .build();

        CommunityComment saved = communityCommentRepository.save(comment);
        communityPostRepository.updateCommentsCount(postId, 1);

        return toCommentResponse(saved, 0L, false);
    }

    @Transactional
    public void deleteComment(UUID commentId, UUID currentUserId) {
        CommunityComment comment = communityCommentRepository.findById(commentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Comment not found: " + commentId));

        if (!comment.getUser().getId().equals(currentUserId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only delete your own comments");
        }

        UUID postId = comment.getPost().getId();
        long removed = 1 + communityCommentRepository.countDescendants(commentId);
        communityCommentRepository.delete(comment);
        communityPostRepository.updateCommentsCount(postId, (int) -removed);
    }

    @Transactional
    public CommunityCommentLikeResponse toggleCommentLike(UUID commentId, UUID currentUserId) {
        if (!communityCommentRepository.existsById(commentId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Comment not found: " + commentId);
        }
        Optional<CommunityCommentLike> existing =
                communityCommentLikeRepository.findByCommentIdAndUserId(commentId, currentUserId);
        boolean liked;
        if (existing.isPresent()) {
            communityCommentLikeRepository.delete(existing.get());
            liked = false;
        } else {
            communityCommentLikeRepository.save(
                    CommunityCommentLike.builder().commentId(commentId).userId(currentUserId).build());
            liked = true;
        }
        communityCommentLikeRepository.flush();
        return CommunityCommentLikeResponse.builder()
                .commentId(commentId)
                .likedByMe(liked)
                .likesCount(communityCommentLikeRepository.countByCommentId(commentId))
                .build();
    }

    public CommunityPostResponse toPostResponse(CommunityPost post, boolean isLikedByMe, Point fromLocation) {
        Point loc = post.getLocation();
        Double lat = loc != null ? loc.getY() : null;
        Double lng = loc != null ? loc.getX() : null;

        Double distanceKm = null;
        if (fromLocation != null && loc != null) {
            distanceKm = calculateDistanceKm(fromLocation.getY(), fromLocation.getX(), loc.getY(), loc.getX());
        }

        AppUser author = post.getAuthor();

        CommunityPostResponse.CommunityPostResponseBuilder builder = CommunityPostResponse.builder()
                .id(post.getId())
                .category(post.getCategory())
                .title(post.getTitle())
                .content(post.getContent())
                .priceAmount(post.getPriceAmount())
                .latitude(lat)
                .longitude(lng)
                .localityName(post.getLocalityName())
                .city(post.getCity())
                .distanceKm(distanceKm)
                .imageUrls(post.getImageUrls())
                .videoUrls(post.getVideoUrls() != null ? post.getVideoUrls() : new ArrayList<>())
                .likesCount(post.getLikesCount())
                .commentsCount(post.getCommentsCount())
                .isLikedByMe(isLikedByMe)
                .isPinned(post.getIsPinned())
                .status(post.getStatus())
                .createdAt(post.getCreatedAt())
                .updatedAt(post.getUpdatedAt())
                .authorId(author.getId())
                .authorName(author.getFullName())
                .authorAvatarUrl(author.getAvatarUrl())
                .authorIsVerified(Boolean.TRUE.equals(author.getIsIdentityVerified()))
                .authorOccupation(author.getOccupationTitle());

        if (post.getTaggedListing() != null) {
            Listing l = post.getTaggedListing();
            builder.taggedListingId(l.getId())
                   .taggedListingTitle(l.getTitle())
                   .taggedListingRent(l.getRentAmount())
                   .taggedListingCoverUrl(l.getPhotoUrls() != null && !l.getPhotoUrls().isEmpty() ? l.getPhotoUrls().get(0) : null);
        }

        return builder.build();
    }

    private CommunityCommentResponse toCommentResponse(CommunityComment comment, long likesCount, boolean likedByMe) {
        AppUser author = comment.getUser();
        CommunityComment parent = comment.getParent();
        return CommunityCommentResponse.builder()
                .id(comment.getId())
                .postId(comment.getPost().getId())
                .authorId(author.getId())
                .authorName(author.getFullName())
                .authorAvatarUrl(author.getAvatarUrl())
                .authorIsVerified(Boolean.TRUE.equals(author.getIsIdentityVerified()))
                .content(comment.getContent())
                .parentId(parent != null ? parent.getId() : null)
                .depth(comment.getDepth())
                .replyToName(parent != null ? parent.getUser().getFullName() : null)
                .likesCount(likesCount)
                .likedByMe(likedByMe)
                .createdAt(comment.getCreatedAt())
                .build();
    }

    private static Double calculateDistanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        double dist = EARTH_RADIUS_KM * c;
        return Math.round(dist * 10.0) / 10.0;
    }
}
