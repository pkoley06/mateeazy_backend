package com.matcher.matchmate_backend.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Admin chat log: one conversation row and, for the open thread, its messages. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminChatResponse {
    private UUID id;
    private Person userOne;
    private Person userTwo;
    private OffsetDateTime lastMessageAt;
    private String lastMessage;
    private UUID lastSenderId;
    /** Team inbox only: the user wrote last, so the conversation is waiting for a reply. */
    private Boolean needsReply;
    private Integer unreadForTeam;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Person {
        private UUID id;
        private String fullName;
        private String avatarUrl;
        private Boolean isTeam;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Message {
        private UUID id;
        private UUID senderId;
        private String senderName;
        private String content;
        private String messageType;
        private List<String> attachmentUrls;
        private OffsetDateTime sentAt;
        private Boolean isEdited;
        private Boolean isDeleted;
        private String actionRoute;
        private String actionLabel;
        /** What the message said before it was edited or deleted, oldest first. */
        private List<Revision> revisions;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Revision {
        private String kind;
        private String content;
        private OffsetDateTime changedAt;
    }
}
