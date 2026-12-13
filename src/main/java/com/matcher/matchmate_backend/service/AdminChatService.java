package com.matcher.matchmate_backend.service;

import com.matcher.matchmate_backend.dto.request.AdminTeamMessageRequest;
import com.matcher.matchmate_backend.dto.response.AdminChatResponse;
import com.matcher.matchmate_backend.dto.response.PageResponse;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.Conversation;
import com.matcher.matchmate_backend.model.entity.Message;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.ConversationRepository;
import com.matcher.matchmate_backend.repository.MessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Admin side of chat: the security log of every conversation, and the MateEazy Team inbox and
 * broadcasts. MateEazy stores and reviews all conversations for security (see the privacy policy).
 */
@Service
public class AdminChatService {

    private static final Logger log = LoggerFactory.getLogger(AdminChatService.class);

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final AppUserRepository userRepository;
    private final ChatService chatService;
    private final MessageRevisionStore revisionStore;
    /** One worker: a broadcast to everyone is slow (a push each) and must not hold the request. */
    private final ExecutorService broadcastWorker = Executors.newSingleThreadExecutor();

    public AdminChatService(
            ConversationRepository conversationRepository,
            MessageRepository messageRepository,
            AppUserRepository userRepository,
            ChatService chatService,
            MessageRevisionStore revisionStore
    ) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.userRepository = userRepository;
        this.chatService = chatService;
        this.revisionStore = revisionStore;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminChatResponse> list(String search, boolean team, int page, int size) {
        String q = search == null || search.isBlank() ? "%" : "%" + search.trim().toLowerCase() + "%";
        Page<Conversation> result = conversationRepository.adminSearch(
                q, team, PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 100)));
        return PageResponse.of(result, this::toRow);
    }

    /** The whole thread, oldest first, with deleted messages' text and edit history. */
    @Transactional
    public PageResponse<AdminChatResponse.Message> messages(UUID conversationId, int page, int size) {
        Conversation c = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Conversation not found"));
        if (Boolean.TRUE.equals(c.getUserOne().getIsTeam()) || Boolean.TRUE.equals(c.getUserTwo().getIsTeam())) {
            chatService.markTeamConversationRead(conversationId);
        }
        Page<Message> result = messageRepository.findByConversationIdOrderBySentAtDesc(
                conversationId, PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 200)));
        return PageResponse.of(result, this::toMessage);
    }

    /** Sends [request.content] as the Team. Returns how many people it is going to. */
    public int sendAsTeam(AdminTeamMessageRequest request) {
        String content = request.getContent().trim();
        String route = cleanRoute(request.getActionRoute());
        String label = route == null ? null
                : request.getActionLabel() == null || request.getActionLabel().isBlank()
                        ? "Open" : request.getActionLabel().trim();
        if (Boolean.TRUE.equals(request.getAll())) {
            List<UUID> ids = userRepository.findByIsActiveTrueAndIsSuspendedFalse().stream()
                    .filter(u -> !Boolean.TRUE.equals(u.getIsTeam()))
                    .map(AppUser::getId).toList();
            broadcastWorker.submit(() -> deliver(ids, content, route, label));
            return ids.size();
        }
        List<UUID> ids = request.getUserIds() == null ? List.of() : request.getUserIds().stream().distinct().toList();
        if (ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pick who to message, or send to everyone");
        }
        if (ids.size() <= 20) {
            deliver(ids, content, route, label);
        } else {
            broadcastWorker.submit(() -> deliver(ids, content, route, label));
        }
        return ids.size();
    }

    /** Null when there is no button; rejects anything that is not an app path or an https link. */
    private static String cleanRoute(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String route = raw.trim();
        boolean appPath = route.startsWith("/") && !route.startsWith("//");
        if (!appPath && !route.startsWith("https://")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The destination must be an app path like /listings/new, or an https link");
        }
        return route;
    }

    private void deliver(List<UUID> userIds, String content, String route, String label) {
        int sent = 0;
        for (UUID id : userIds) {
            try {
                chatService.sendAsTeam(id, content, route, label);
                sent++;
            } catch (RuntimeException e) {
                log.warn("[Team] message to {} failed: {}", id, e.getMessage());
            }
        }
        log.info("[Team] message delivered to {} of {} users", sent, userIds.size());
    }

    // ------------------------------------------------------------------ mapping

    private AdminChatResponse toRow(Conversation c) {
        Page<Message> last = messageRepository.findByConversationIdOrderBySentAtDesc(c.getId(), PageRequest.of(0, 1));
        Message m = last.isEmpty() ? null : last.getContent().get(0);
        boolean teamChat = Boolean.TRUE.equals(c.getUserOne().getIsTeam()) || Boolean.TRUE.equals(c.getUserTwo().getIsTeam());
        UUID teamId = Boolean.TRUE.equals(c.getUserOne().getIsTeam()) ? c.getUserOne().getId() : c.getUserTwo().getId();
        boolean teamIsOne = c.getUserOne().getId().equals(teamId);
        return AdminChatResponse.builder()
                .id(c.getId())
                .userOne(person(c.getUserOne()))
                .userTwo(person(c.getUserTwo()))
                .lastMessageAt(c.getLastMessageAt())
                .lastMessage(m == null ? null : preview(m))
                .lastSenderId(m == null ? null : m.getSender().getId())
                .needsReply(teamChat && m != null && !m.getSender().getId().equals(teamId))
                .unreadForTeam(teamChat
                        ? (teamIsOne ? c.getUnreadCountUserOne() : c.getUnreadCountUserTwo()) : null)
                .build();
    }

    private static String preview(Message m) {
        if (!m.getContent().isBlank()) return m.getContent();
        return switch (m.getMessageType()) {
            case IMAGE -> "Photo";
            case GIF -> "GIF";
            case AUDIO -> "Voice message";
            default -> "";
        };
    }

    private static AdminChatResponse.Person person(AppUser u) {
        return AdminChatResponse.Person.builder()
                .id(u.getId())
                .fullName(u.getFullName())
                .avatarUrl(u.getAvatarUrl())
                .isTeam(Boolean.TRUE.equals(u.getIsTeam()))
                .build();
    }

    private AdminChatResponse.Message toMessage(Message m) {
        return AdminChatResponse.Message.builder()
                .id(m.getId())
                .senderId(m.getSender().getId())
                .senderName(m.getSender().getFullName())
                .content(m.getContent())
                .messageType(m.getMessageType().name())
                .attachmentUrls(m.getAttachmentUrls())
                .sentAt(m.getSentAt())
                .isEdited(m.getIsEdited())
                .isDeleted(m.getIsDeleted())
                .actionRoute(m.getActionRoute())
                .actionLabel(m.getActionLabel())
                .revisions(revisionStore.forMessage(m.getId()).stream()
                        .map(r -> new AdminChatResponse.Revision(r.kind(), r.content(), r.changedAt()))
                        .toList())
                .build();
    }
}
