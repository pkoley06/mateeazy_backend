package com.matcher.matchmate_backend.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

/** An account waiting out its deletion grace period (or held / suspended past it). */
public record AdminPendingDeletionResponse(
        UUID userId,
        String fullName,
        String avatarUrl,
        String email,
        String phoneNumber,
        OffsetDateTime deletionRequestedAt,
        OffsetDateTime scheduledPurgeAt,
        boolean held,
        String holdReason,
        OffsetDateTime heldAt,
        boolean suspended
) {}
