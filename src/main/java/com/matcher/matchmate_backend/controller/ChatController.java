package com.matcher.matchmate_backend.controller;

import com.matcher.matchmate_backend.dto.request.MarkReadRequest;
import com.matcher.matchmate_backend.dto.request.SendMessageRequest;
import com.matcher.matchmate_backend.dto.request.StartConversationRequest;
import com.matcher.matchmate_backend.dto.request.SubmitRatingRequest;
import com.matcher.matchmate_backend.dto.response.ChatMediaQuotaResponse;
import com.matcher.matchmate_backend.dto.response.ConversationRatingResponse;
import com.matcher.matchmate_backend.dto.response.ConversationSummaryResponse;
import com.matcher.matchmate_backend.dto.response.MessageResponse;
import com.matcher.matchmate_backend.dto.response.PageResponse;
import com.matcher.matchmate_backend.security.AuthenticatedUserPrincipal;
import com.matcher.matchmate_backend.service.ChatMediaQuotaService;
import com.matcher.matchmate_backend.service.ChatService;
import com.matcher.matchmate_backend.service.RatingService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {

    private final ChatService chatService;
    private final ChatMediaQuotaService mediaQuotaService;
    private final RatingService ratingService;

    public ChatController(ChatService chatService, ChatMediaQuotaService mediaQuotaService, RatingService ratingService) {
        this.chatService = chatService;
        this.mediaQuotaService = mediaQuotaService;
        this.ratingService = ratingService;
    }

    /**
     * {@code hideEmpty=true} (current app) leaves out chats nobody has written in yet. Older
     * app versions omit it: their thread screen finds a just-created chat in this list.
     */
    @GetMapping("/conversations")
    public ResponseEntity<List<ConversationSummaryResponse>> listConversations(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam(defaultValue = "false") boolean hideEmpty
    ) {
        return ResponseEntity.ok(chatService.listConversations(principal.getUserId(), hideEmpty));
    }

    @GetMapping("/conversations/{conversationId}")
    public ResponseEntity<ConversationSummaryResponse> getConversation(
            @PathVariable UUID conversationId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        return ResponseEntity.ok(chatService.getConversation(conversationId, principal.getUserId()));
    }

    /** Deletes the chat for the caller only; the other participant keeps it. */
    @DeleteMapping("/conversations/{conversationId}")
    public ResponseEntity<Void> deleteConversation(
            @PathVariable UUID conversationId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        chatService.deleteConversationForUser(conversationId, principal.getUserId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/conversations")
    public ResponseEntity<ConversationSummaryResponse> startConversation(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody StartConversationRequest request
    ) {
        return ResponseEntity.ok(chatService.getOrCreateConversation(
                principal.getUserId(), request.getOtherUserId(), request.getListingId()));
    }

    @PostMapping("/conversations/{conversationId}/accept")
    public ResponseEntity<ConversationSummaryResponse> acceptConversation(
            @PathVariable UUID conversationId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        return ResponseEntity.ok(chatService.acceptConversationRequest(conversationId, principal.getUserId()));
    }

    @PostMapping("/conversations/{conversationId}/reject")
    public ResponseEntity<ConversationSummaryResponse> rejectConversation(
            @PathVariable UUID conversationId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        return ResponseEntity.ok(chatService.rejectConversationRequest(conversationId, principal.getUserId()));
    }

    @GetMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<PageResponse<MessageResponse>> getMessages(
            @PathVariable UUID conversationId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100));
        return ResponseEntity.ok(chatService.getMessages(conversationId, principal.getUserId(), pageable));
    }

    /** REST fallback for sending; the STOMP path ({@code /app/chat.send}) is equivalent. */
    @PostMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<MessageResponse> sendMessage(
            @PathVariable UUID conversationId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody SendMessageRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(chatService.sendMessage(conversationId, principal.getUserId(), request.getContent(),
                        request.getMessageType(), request.getAttachmentUrls(), request.getReplyToMessageId(),
                        request.getDurationMs(), request.getWaveform()));
    }

    @PatchMapping("/messages/{messageId}")
    public ResponseEntity<MessageResponse> editMessage(
            @PathVariable UUID messageId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody com.matcher.matchmate_backend.dto.request.EditMessageRequest request
    ) {
        return ResponseEntity.ok(chatService.editMessage(messageId, principal.getUserId(), request.getContent()));
    }

    @DeleteMapping("/messages/{messageId}")
    public ResponseEntity<MessageResponse> deleteMessage(
            @PathVariable UUID messageId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        return ResponseEntity.ok(chatService.deleteMessage(messageId, principal.getUserId()));
    }

    @PostMapping("/messages/{messageId}/reactions")
    public ResponseEntity<MessageResponse> toggleReaction(
            @PathVariable UUID messageId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody com.matcher.matchmate_backend.dto.request.ReactionRequest request
    ) {
        return ResponseEntity.ok(chatService.toggleReaction(messageId, principal.getUserId(), request.getEmoji()));
    }

    /** How many photos the user may still send today (the composer greys out the picker at 0). */
    @GetMapping("/media-quota")
    public ResponseEntity<ChatMediaQuotaResponse> mediaQuota(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        return ResponseEntity.ok(mediaQuotaService.quotaFor(principal.getUserId()));
    }

    @PatchMapping("/conversations/{conversationId}/read")
    public ResponseEntity<Void> markRead(
            @PathVariable UUID conversationId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestBody(required = false) MarkReadRequest request
    ) {
        UUID lastReadMessageId = request != null ? request.getLastReadMessageId() : null;
        chatService.markRead(conversationId, principal.getUserId(), lastReadMessageId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/conversations/{conversationId}/rating")
    public ResponseEntity<ConversationRatingResponse> getRating(
            @PathVariable UUID conversationId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        return ResponseEntity.ok(ratingService.getConversationRating(conversationId, principal.getUserId()));
    }

    @PutMapping("/conversations/{conversationId}/rating")
    public ResponseEntity<ConversationRatingResponse> submitRating(
            @PathVariable UUID conversationId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody SubmitRatingRequest request
    ) {
        return ResponseEntity.ok(ratingService.submitRating(conversationId, principal.getUserId(), request));
    }

    @PostMapping("/conversations/{conversationId}/rating/dismiss")
    public ResponseEntity<ConversationRatingResponse> dismissRatingPrompt(
            @PathVariable UUID conversationId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        return ResponseEntity.ok(ratingService.dismissPrompt(conversationId, principal.getUserId()));
    }
}
