package com.matcher.matchmate_backend.dto.response;

import java.time.OffsetDateTime;

/** What an admin sees about how a user is using the app. */
public record AdminUserActivity(
        boolean online,
        OffsetDateTime lastSeenAt,
        /** A device token is registered, so a push can reach them. */
        boolean pushEnabled,
        boolean lookingForRoom,
        String roomFinderGoal,
        long rooms,
        long likes,
        long chats,
        long messagesSent,
        long reportsAgainst,
        long blockedByOthers
) {}
