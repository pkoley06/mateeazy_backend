package com.matcher.matchmate_backend.service;

import com.matcher.matchmate_backend.repository.ListingCommentRepository;
import com.matcher.matchmate_backend.repository.ListingLikeRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Like and comment totals for a page of rooms in two queries, so a room card can show both
 * without the client asking per card.
 */
@Component
public class ListingEngagementCounts {

    private final ListingLikeRepository likeRepository;
    private final ListingCommentRepository commentRepository;

    public ListingEngagementCounts(ListingLikeRepository likeRepository, ListingCommentRepository commentRepository) {
        this.likeRepository = likeRepository;
        this.commentRepository = commentRepository;
    }

    /** Listing id to its number of likes; rooms nobody liked are absent (read with a default of 0). */
    public Map<UUID, Integer> likes(Collection<UUID> listingIds) {
        return toMap(listingIds.isEmpty() ? List.of() : likeRepository.countByListingIds(listingIds));
    }

    /** Listing id to its number of comments (replies included); absent when there are none. */
    public Map<UUID, Integer> comments(Collection<UUID> listingIds) {
        return toMap(listingIds.isEmpty() ? List.of() : commentRepository.countByListingIds(listingIds));
    }

    private static Map<UUID, Integer> toMap(List<Object[]> rows) {
        Map<UUID, Integer> counts = new HashMap<>();
        for (Object[] row : rows) {
            counts.put((UUID) row[0], ((Number) row[1]).intValue());
        }
        return counts;
    }
}
