package com.matcher.matchmate_backend.service;

import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.AndroidNotification;
import com.google.firebase.messaging.ApnsConfig;
import com.google.firebase.messaging.Aps;
import com.google.firebase.messaging.ApsAlert;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.Notification;
import com.google.firebase.messaging.WebpushConfig;
import com.google.firebase.messaging.WebpushFcmOptions;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.Listing;
import com.matcher.matchmate_backend.model.entity.UserNotificationPreferences;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.ListingCommentRepository;
import com.matcher.matchmate_backend.repository.ListingRepository;
import com.matcher.matchmate_backend.repository.UserBlockRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Notification dispatch. Every send is gated by the recipient's {@link UserNotificationPreferences}:
 * the "nearby" fan-outs filter in SQL ({@code findMatchingSeekersForListing},
 * {@code findActiveListingsWithinRadius}); the one-to-one host alerts check in Java.
 * <p>
 * Comments, likes and matches are first <em>stored</em> in the user's inbox
 * ({@link UserNotificationService}) and then pushed if they have a device token; the push
 * carries the stored row's id as {@code notificationId} so the app can de-duplicate. Chat
 * messages are push-only (the app derives those entries from unread counts).
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final AppUserRepository userRepository;
    private final ListingRepository listingRepository;
    private final MatchingHeuristicEngine matchingEngine;
    private final NotificationPreferencesService preferencesService;
    private final UserNotificationService inboxService;
    private final SimpMessagingTemplate messagingTemplate;
    private final ListingCommentRepository commentRepository;
    private final UserBlockRepository blockRepository;
    private final SeekerMatchAlertLedger seekerMatchAlertLedger;

    public NotificationService(
            AppUserRepository userRepository,
            ListingRepository listingRepository,
            MatchingHeuristicEngine matchingEngine,
            NotificationPreferencesService preferencesService,
            UserNotificationService inboxService,
            SimpMessagingTemplate messagingTemplate,
            ListingCommentRepository commentRepository,
            UserBlockRepository blockRepository,
            SeekerMatchAlertLedger seekerMatchAlertLedger
    ) {
        this.userRepository = userRepository;
        this.listingRepository = listingRepository;
        this.matchingEngine = matchingEngine;
        this.preferencesService = preferencesService;
        this.inboxService = inboxService;
        this.messagingTemplate = messagingTemplate;
        this.commentRepository = commentRepository;
        this.blockRepository = blockRepository;
        this.seekerMatchAlertLedger = seekerMatchAlertLedger;
    }

    /** Stores the notification, then pushes it (if the user has a token) with its id attached. */
    private void storeAndPush(AppUser recipient, String title, String body, Map<String, String> data) {
        UUID stored = inboxService.record(recipient.getId(), data.get("type"), title, body, data);
        if (stored != null) {
            data.put("notificationId", stored.toString());
        }
        try {
            Map<String, Object> wsPayload = new HashMap<>(data);
            wsPayload.put("title", title);
            wsPayload.put("body", body);
            messagingTemplate.convertAndSendToUser(recipient.getId().toString(), "/queue/notifications", wsPayload);
        } catch (Exception e) {
            log.debug("[WebSocket] Could not push notification to user #{}: {}", recipient.getId(), e.getMessage());
        }
        sendWebPush(recipient.getWebFcmToken(), title, body, data);
        if (recipient.getFcmToken() == null || recipient.getFcmToken().isBlank()) return;
        sendPush(recipient.getFcmToken(), title, body, data);
    }

    /**
     * Tray tag of a conversation's card on Android: {@code chat_<conversationId>}. Chat pushes
     * are data-only there, so the app assigns this tag itself when it draws the card and its
     * native side matches on it to clear the conversation once read. Kept here so the two
     * sides share one definition.
     */
    public static String chatNotificationTag(UUID conversationId) {
        return "chat_" + conversationId;
    }

    /**
     * Sends an individual FCM push notification asynchronously.
     */
    @Async
    public void sendPush(String fcmToken, String title, String body, Map<String, String> data) {
        sendPush(fcmToken, title, body, data, null, null);
    }

    /**
     * As {@link #sendPush(String, String, String, Map)}, additionally stamping the tray entry
     * with {@code tag} (Android notification tag) and {@code threadId} (APNs
     * {@code thread-id}) so the app can find and dismiss it later.
     */
    @Async
    public void sendPush(
            String fcmToken, String title, String body, Map<String, String> data, String tag, String threadId
    ) {
        if (fcmToken == null || fcmToken.isBlank()) return;

        if (FirebaseApp.getApps().isEmpty()) {
            log.info("[FCM] (Mock) To: {} | Title: {} | Body: {} | Data: {}", fcmToken, title, body, data);
            return;
        }

        try {
            String imageUrl = (data != null && data.containsKey("imageUrl")) ? data.get("imageUrl") : null;

            AndroidNotification.Builder androidNotification = AndroidNotification.builder()
                    .setClickAction("FLUTTER_NOTIFICATION_CLICK")
                    .setChannelId("mateeazy_matches")
                    .setDefaultSound(true);
            if (tag != null && !tag.isBlank()) {
                androidNotification.setTag(tag);
            }
            if (imageUrl != null && !imageUrl.isBlank()) {
                androidNotification.setImage(imageUrl);
            }
            AndroidConfig androidConfig = AndroidConfig.builder()
                    .setPriority(AndroidConfig.Priority.HIGH)
                    .setNotification(androidNotification.build())
                    .build();

            Notification.Builder notificationBuilder = Notification.builder()
                    .setTitle(title)
                    .setBody(body);
            if (imageUrl != null && !imageUrl.isBlank()) {
                notificationBuilder.setImage(imageUrl);
            }

            Message.Builder builder = Message.builder()
                    .setToken(fcmToken)
                    .setAndroidConfig(androidConfig)
                    .setNotification(notificationBuilder.build());

            if (threadId != null && !threadId.isBlank()) {
                builder.setApnsConfig(ApnsConfig.builder()
                        .setAps(Aps.builder()
                                .setThreadId(threadId)
                                .setSound("default")
                                .build())
                        .build());
            }

            if (data != null && !data.isEmpty()) {
                builder.putAllData(data);
            }

            FirebaseMessaging.getInstance().sendAsync(builder.build());
            log.info("[FCM] Successfully queued push to token {} with title: '{}'", fcmToken, title);
        } catch (Exception e) {
            log.warn("[FCM] Failed to dispatch push notification: {}", e.getMessage());
        }
    }

    /**
     * Whether a seeker should hear about a room, and with what score. Null = no alert (a
     * dealbreaker or a poor fit with a future flatmate). A result without a percentage means
     * alert without quoting one: the score does not apply, or a profile is incomplete.
     */
    private MatchingHeuristicEngine.MatchResult alertMatch(AppUser seeker, Listing listing) {
        if (!listing.isMatchApplicable()) return MatchingHeuristicEngine.MatchResult.incomplete();
        MatchingHeuristicEngine.MatchResult match = matchingEngine.evaluate(seeker, listing.getHostUser());
        if (match == null) return MatchingHeuristicEngine.MatchResult.incomplete();
        if (match.matchPercentage() != null && match.matchPercentage() < 50) return null;
        return match;
    }

    /**
     * How far the "room listed" and "someone needs a room" alerts reach. For now everyone gets
     * the same wide radius, whatever they saved as their alert radius, so people hear about
     * more while listings are still few.
     */
    static final double ALERT_RADIUS_KM = 50.0;

    /**
     * Triggered when a new room is listed (either by a user or admin).
     * Finds all room seekers within {@link #ALERT_RADIUS_KM} of the new listing who have
     * "Rooms listed nearby" switched on, calculates the compatibility match percentage, and
     * notifies them.
     */
    @Async
    public void notifyMatchingSeekersForNewListing(Listing listing) {
        if (listing == null || listing.getLocation() == null || listing.getHostUser() == null) return;

        try {
            String genderPreference = listing.getGenderPreference() != null
                    ? listing.getGenderPreference().name()
                    : "ALL";
            List<AppUser> matchingSeekers = userRepository.findMatchingSeekersForListing(
                    listing.getLocation(),
                    listing.getHostUser().getId(),
                    genderPreference,
                    ALERT_RADIUS_KM * 1000.0
            );

            log.info("[FCM] Found {} matching seekers within radius for listing #{}", matchingSeekers.size(), listing.getId());

            for (AppUser seeker : matchingSeekers) {
                MatchingHeuristicEngine.MatchResult match = alertMatch(seeker, listing);
                if (match == null) {
                    log.info("[Match] Skipping seeker #{} for listing #{}: poor lifestyle fit", seeker.getId(), listing.getId());
                    continue;
                }
                Integer matchPercent = match.matchPercentage();

                String roomTypeStr = listing.getRoomType() != null
                        ? listing.getRoomType().name().replace('_', ' ')
                        : "place";

                String title = matchPercent != null
                        ? "🏠 New Room Match! (" + matchPercent + "% Match)"
                        : "🏠 New room near you";
                String body = listing.getHostUser().getFullName() + " listed a " + roomTypeStr
                        + " in " + listing.getLocalityName() + ", near your search area.";

                Map<String, String> data = new HashMap<>();
                data.put("type", "ROOM_LISTING_MATCH");
                data.put("listingId", String.valueOf(listing.getId()));
                if (matchPercent != null) data.put("matchPercentage", String.valueOf(matchPercent));
                data.put("hostUserId", String.valueOf(listing.getHostUser().getId()));
                data.put("locality", listing.getLocalityName() != null ? listing.getLocalityName() : "");
                data.put("route", "/discover/room/" + listing.getId());
                data.put("click_action", "FLUTTER_NOTIFICATION_CLICK");
                data.put("title", title);
                data.put("body", body);

                storeAndPush(seeker, title, body, data);
            }
        } catch (Exception e) {
            log.error("[FCM] Error notifying seekers for listing #{}: {}", listing.getId(), e.getMessage());
        }
    }

    /**
     * Another user commented on the host's room. Called after the comment transaction
     * committed with scalar listing data, so nothing lazy is touched here. Skipped when
     * the host turned off "Likes & Comments".
     */
    @Async
    public void notifyHostOfNewComment(
            UUID listingId, String listingTitle, String listingLocality,
            AppUser host, UUID authorUserId, String authorName, String content
    ) {
        if (listingId == null || host == null) return;
        if (!preferencesService.allows(host.getId(), UserNotificationPreferences::getNotifyLikesComments)) {
            log.debug("[FCM] Host #{} muted likes & comments; skipping comment alert", host.getId());
            return;
        }

        try {
            String preview = content == null ? "" : content.trim();
            if (preview.length() > 90) preview = preview.substring(0, 87) + "…";

            String title = "💬 " + authorName + " asked about " + roomLabel(listingTitle, listingLocality);
            String body = preview.isEmpty() ? "Open the listing to reply." : "\"" + preview + "\"";

            Map<String, String> data = new HashMap<>();
            data.put("type", "LISTING_COMMENT");
            data.put("listingId", String.valueOf(listingId));
            data.put("commentAuthorId", String.valueOf(authorUserId));
            data.put("route", "/discover/room/" + listingId);
            data.put("click_action", "FLUTTER_NOTIFICATION_CLICK");

            storeAndPush(host, title, body, data);
        } catch (Exception e) {
            log.error("[FCM] Error notifying host #{} about a comment on listing #{}: {}",
                    host.getId(), listingId, e.getMessage());
        }
    }

    /**
     * Someone commented on a room: tells everyone else who has commented on that room (the
     * author and the host excluded - the host gets {@link #notifyHostOfNewComment} instead).
     * Skips people on either side of a block with the author, and anyone who turned off
     * "Replies on rooms you commented on".
     */
    @Async
    public void notifyParticipantsOfNewComment(
            UUID listingId, String listingTitle, String listingLocality,
            UUID hostUserId, UUID authorUserId, String authorName, String content
    ) {
        if (listingId == null || authorUserId == null) return;

        try {
            Set<UUID> participantIds = new LinkedHashSet<>(commentRepository.findCommenterIds(listingId));
            participantIds.remove(authorUserId);
            if (hostUserId != null) participantIds.remove(hostUserId);
            if (participantIds.isEmpty()) return;

            Set<UUID> blocked = new HashSet<>(blockRepository.findBlockedUserIdsByBlockerId(authorUserId));
            blocked.addAll(blockRepository.findBlockerIdsByBlockedId(authorUserId));

            String preview = content == null ? "" : content.trim();
            if (preview.length() > 90) preview = preview.substring(0, 87) + "…";

            boolean byHost = hostUserId != null && hostUserId.equals(authorUserId);
            String name = authorName != null && !authorName.isBlank() ? authorName : "Someone";
            String room = (listingTitle != null && !listingTitle.isBlank())
                    ? listingTitle
                    : "the room in " + (listingLocality != null ? listingLocality : "your area");
            String title = byHost
                    ? "💬 Host " + name + " replied on " + room
                    : "💬 " + name + " also commented on " + room;
            String body = preview.isEmpty() ? "Open the listing to see the conversation." : "\"" + preview + "\"";

            int sent = 0;
            for (AppUser participant : userRepository.findAllById(participantIds)) {
                if (blocked.contains(participant.getId())) continue;
                if (!preferencesService.allows(participant.getId(), UserNotificationPreferences::getNotifyCommentReplies)) {
                    continue;
                }
                Map<String, String> data = new HashMap<>();
                data.put("type", "LISTING_COMMENT_REPLY");
                data.put("listingId", String.valueOf(listingId));
                data.put("commentAuthorId", String.valueOf(authorUserId));
                data.put("route", "/discover/room/" + listingId);
                data.put("click_action", "FLUTTER_NOTIFICATION_CLICK");

                storeAndPush(participant, title, body, data);
                sent++;
            }
            log.info("[FCM] Notified {} comment participant(s) on listing #{}", sent, listingId);
        } catch (Exception e) {
            log.error("[FCM] Error notifying comment participants on listing #{}: {}", listingId, e.getMessage());
        }
    }

    /** Someone liked a community post. Same "Likes & Comments" switch as room likes. */
    @Async
    public void notifyAuthorOfPostLike(
            AppUser author, UUID postId, String postTitle, UUID likerUserId, String likerName
    ) {
        if (postId == null || author == null) return;
        if (!preferencesService.allows(author.getId(), UserNotificationPreferences::getNotifyLikesComments)) return;

        try {
            String title = "❤️ " + likerName + " liked your post";
            String body = (postTitle == null || postTitle.isBlank())
                    ? "Open it to see who else is joining in."
                    : "\"" + (postTitle.length() > 80 ? postTitle.substring(0, 80) + "…" : postTitle) + "\"";

            Map<String, String> data = new HashMap<>();
            data.put("type", "COMMUNITY_POST_LIKE");
            data.put("postId", String.valueOf(postId));
            data.put("likerUserId", String.valueOf(likerUserId));
            data.put("route", "/community/post/" + postId);
            data.put("click_action", "FLUTTER_NOTIFICATION_CLICK");

            storeAndPush(author, title, body, data);
        } catch (Exception e) {
            log.error("[FCM] Error notifying author #{} about a like on post {}: {}",
                    author.getId(), postId, e.getMessage());
        }
    }

    /** Someone saved the host's room. Same "Likes & Comments" switch as comment alerts. */
    @Async
    public void notifyHostOfListingLike(
            UUID listingId, String listingTitle, String listingLocality,
            AppUser host, UUID likerUserId, String likerName
    ) {
        if (listingId == null || host == null) return;
        if (!preferencesService.allows(host.getId(), UserNotificationPreferences::getNotifyLikesComments)) return;

        try {
            String title = "❤️ " + likerName + " liked " + roomLabel(listingTitle, listingLocality);
            String body = "Open their profile to see if you're a match.";

            Map<String, String> data = new HashMap<>();
            data.put("type", "LISTING_LIKE");
            data.put("listingId", String.valueOf(listingId));
            data.put("likerUserId", String.valueOf(likerUserId));
            data.put("route", "/users/" + likerUserId);
            data.put("click_action", "FLUTTER_NOTIFICATION_CLICK");

            storeAndPush(host, title, body, data);
        } catch (Exception e) {
            log.error("[FCM] Error notifying host #{} about a like on listing #{}: {}",
                    host.getId(), listingId, e.getMessage());
        }
    }

    /**
     * Triggered when a room finder switches the mode on or saves their search area.
     * Finds active listings within {@link #ALERT_RADIUS_KM} of it whose hosts have "Room
     * seekers nearby" switched on, calculates the compatibility match percentage, and
     * notifies them.
     */
    @Async
    public void notifyHostsForNewSeeker(AppUser seeker) {
        if (seeker == null || seeker.getTargetSearchLocation() == null) return;

        try {
            List<Listing> nearbyListings = listingRepository.findActiveListingsWithinRadius(
                    seeker.getTargetSearchLocation(),
                    ALERT_RADIUS_KM * 1000.0,
                    seeker.getId(),
                    com.matcher.matchmate_backend.model.enums.listing.GenderPreference
                            .sqlFilterValue(seeker.effectiveRoomFinderGender())
            );

            log.info("[FCM] Found {} active listings within {} km of seeker #{}",
                    nearbyListings.size(), ALERT_RADIUS_KM, seeker.getId());

            for (Listing listing : nearbyListings) {
                AppUser host = listing.getHostUser();
                if (host == null) continue;

                MatchingHeuristicEngine.MatchResult match = alertMatch(seeker, listing);
                if (match == null) {
                    log.info("[Match] Skipping host #{} for seeker #{}: poor lifestyle fit", host.getId(), seeker.getId());
                    continue;
                }
                Integer matchPercent = match.matchPercentage();

                // Once per host per Room Finder session: this fan-out re-runs on every room-seeker /
                // alert-area save, and a host with several listings near the seeker appears once per listing.
                if (!seekerMatchAlertLedger.claim(host.getId(), seeker.getId(), seeker.getRoomFinderSince())) {
                    log.debug("[Match] Host #{} already alerted about seeker #{}; skipping", host.getId(), seeker.getId());
                    continue;
                }

                String title = matchPercent != null
                        ? "👋 New Roommate Match! (" + matchPercent + "% Match)"
                        : "👋 Someone nearby needs a room";
                String body = seeker.getFullName() + " is looking for a room in your area"
                        + (matchPercent != null ? " (" + matchPercent + "% compatibility match)." : ".");

                Map<String, String> data = new HashMap<>();
                data.put("type", "ROOM_SEEKER_MATCH");
                data.put("seekerUserId", String.valueOf(seeker.getId()));
                if (matchPercent != null) data.put("matchPercentage", String.valueOf(matchPercent));
                data.put("listingId", String.valueOf(listing.getId()));
                data.put("route", "/users/" + seeker.getId());
                data.put("click_action", "FLUTTER_NOTIFICATION_CLICK");
                data.put("title", title);
                data.put("body", body);

                storeAndPush(host, title, body, data);
            }
        } catch (Exception e) {
            log.error("[FCM] Error notifying hosts for seeker #{}: {}", seeker.getId(), e.getMessage());
        }
    }

    /**
     * Someone sent the recipient a chat message. Called from {@code ChatEventListener} for
     * every message; the app itself drops the banner when that conversation is on screen.
     * Skipped when the recipient muted "Messages".
     * <p>
     * Nothing is persisted for this. On Android the push is <em>data-only</em>: the app's
     * background handler draws one conversation-style tray card per sender (every unread
     * message listed, with inline Reply / Mark as read) and clears it once the conversation
     * is read. iOS gets a normal alert with {@code thread-id} = conversation, which the
     * system groups by itself. The in-app "New message" entries come from the conversation's
     * unread count, not from a stored notification.
     */
    @Async
    public void notifyRecipientOfChatMessage(
            AppUser recipient, UUID conversationId, UUID senderId, String senderName, String senderAvatarUrl,
            UUID messageId, String messageText, OffsetDateTime sentAt, String actionRoute
    ) {
        if (recipient == null) return;
        if (isBlank(recipient.getFcmToken()) && isBlank(recipient.getWebFcmToken())) return;
        if (!preferencesService.allows(recipient.getId(), UserNotificationPreferences::getNotifyMessages)) {
            log.debug("[FCM] User #{} muted messages; skipping chat push", recipient.getId());
            return;
        }

        try {
            String text = messageText == null ? "" : messageText.trim();
            String preview = text.length() > 90 ? text.substring(0, 87) + "…" : text;
            // The tray card shows the message itself, so it gets more than the alert line,
            // still bounded (FCM data payloads cap at 4 KB).
            String trayText = text.length() > 600 ? text.substring(0, 597) + "…" : text;

            String title = senderName != null && !senderName.isBlank() ? senderName : "New message";
            String body = preview.isEmpty() ? "Sent you a message." : preview;

            Map<String, String> data = new HashMap<>();
            data.put("type", "CHAT_MESSAGE");
            data.put("conversation_id", String.valueOf(conversationId));
            data.put("sender_id", String.valueOf(senderId));
            data.put("sender_name", senderName != null ? senderName : "");
            // The tray card shows the sender's photo; blank when they have none.
            data.put("sender_avatar_url", senderAvatarUrl != null ? senderAvatarUrl : "");
            data.put("message_id", String.valueOf(messageId));
            data.put("message_text", trayText);
            data.put("sent_at", sentAt != null ? sentAt.toString() : OffsetDateTime.now().toString());
            // A Team message with a button opens where the button does; any other opens the chat.
            data.put("route", actionRoute != null ? actionRoute : "/chat/" + conversationId);
            data.put("click_action", "FLUTTER_NOTIFICATION_CLICK");

            sendChatPush(recipient.getFcmToken(), title, body, data, String.valueOf(conversationId));
            sendWebPush(recipient.getWebFcmToken(), title, body, data);
        } catch (Exception e) {
            log.error("[FCM] Error notifying user #{} about a chat message in conversation #{}: {}",
                    recipient.getId(), conversationId, e.getMessage());
        }
    }

    @Async
    public void notifyRecipientOfMessageReaction(
            AppUser recipient, UUID conversationId, UUID reactorId, String reactorName, String reactorAvatarUrl,
            UUID messageId, String emoji, String messageText
    ) {
        if (recipient == null) return;
        if (!preferencesService.allows(recipient.getId(), UserNotificationPreferences::getNotifyMessages)) {
            log.debug("[FCM] User #{} muted messages; skipping reaction push", recipient.getId());
            return;
        }

        try {
            String text = messageText == null ? "" : messageText.trim();
            String preview = text.length() > 60 ? text.substring(0, 57) + "…" : text;
            String name = reactorName != null && !reactorName.isBlank() ? reactorName : "Someone";
            String title = name + " reacted " + emoji;
            String body = preview.isEmpty()
                    ? "Reacted " + emoji + " to your message"
                    : "Reacted " + emoji + " to: \"" + preview + "\"";

            Map<String, String> data = new HashMap<>();
            data.put("type", "CHAT_MESSAGE_REACTION");
            data.put("conversation_id", String.valueOf(conversationId));
            data.put("reactor_id", String.valueOf(reactorId));
            data.put("reactor_name", name);
            data.put("reactor_avatar_url", reactorAvatarUrl != null ? reactorAvatarUrl : "");
            data.put("sender_id", String.valueOf(reactorId));
            data.put("sender_name", name);
            data.put("sender_avatar_url", reactorAvatarUrl != null ? reactorAvatarUrl : "");
            data.put("message_id", String.valueOf(messageId));
            data.put("message_text", body);
            data.put("original_message_text", text);
            data.put("emoji", emoji);
            data.put("title", title);
            data.put("body", body);
            data.put("route", "/chat/" + conversationId);
            data.put("click_action", "FLUTTER_NOTIFICATION_CLICK");

            try {
                Map<String, Object> wsPayload = new HashMap<>(data);
                wsPayload.put("title", title);
                wsPayload.put("body", body);
                messagingTemplate.convertAndSendToUser(recipient.getId().toString(), "/queue/notifications", wsPayload);
            } catch (Exception e) {
                log.debug("[WebSocket] Could not push reaction notification to user #{}: {}", recipient.getId(), e.getMessage());
            }

            sendChatPush(recipient.getFcmToken(), title, body, data, String.valueOf(conversationId));
            sendWebPush(recipient.getWebFcmToken(), title, body, data);
        } catch (Exception e) {
            log.error("[FCM] Error notifying user #{} about a reaction in conversation #{}: {}",
                    recipient.getId(), conversationId, e.getMessage());
        }
    }

    /**
     * Chat-specific dispatch: data-only with high priority on Android (so the app, not FCM,
     * draws the tray card - see the app's {@code ChatTrayNotifications}), and an alert with
     * {@code thread-id} on iOS.
     */
    @Async
    public void sendChatPush(String fcmToken, String title, String body, Map<String, String> data, String threadId) {
        if (fcmToken == null || fcmToken.isBlank()) return;

        if (FirebaseApp.getApps().isEmpty()) {
            log.info("[FCM] (Mock chat) To: {} | Title: {} | Body: {} | Data: {}", fcmToken, title, body, data);
            return;
        }

        try {
            Message message = Message.builder()
                    .setToken(fcmToken)
                    .putAllData(data)
                    .setAndroidConfig(AndroidConfig.builder()
                            .setPriority(AndroidConfig.Priority.HIGH)
                            .build())
                    .setApnsConfig(ApnsConfig.builder()
                            .putHeader("apns-priority", "10")
                            .setAps(Aps.builder()
                                    .setAlert(ApsAlert.builder().setTitle(title).setBody(body).build())
                                    .setThreadId(threadId)
                                    .setCategory("CHAT_MESSAGE")
                                    .setSound("default")
                                    .build())
                            .build())
                    .build();

            FirebaseMessaging.getInstance().sendAsync(message);
            log.info("[FCM] Successfully queued chat push to token {} from '{}'", fcmToken, title);
        } catch (Exception e) {
            log.warn("[FCM] Failed to dispatch chat push: {}", e.getMessage());
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * Browser push for the website (a notification the browser draws itself while no tab is
     * focused). Clicking it opens {@code route} on mateeazy.in. Separate from the phone token so
     * both can be signed in at once.
     */
    @Async
    public void sendWebPush(String webToken, String title, String body, Map<String, String> data) {
        if (isBlank(webToken)) return;
        if (FirebaseApp.getApps().isEmpty()) {
            log.info("[FCM] (Mock web) To: {} | Title: {} | Body: {}", webToken, title, body);
            return;
        }
        try {
            String route = data != null ? data.get("route") : null;
            String link = "https://mateeazy.in" + (route != null && route.startsWith("/") ? route : "/notifications");
            Message.Builder builder = Message.builder()
                    .setToken(webToken)
                    .setNotification(Notification.builder().setTitle(title).setBody(body).build())
                    .setWebpushConfig(WebpushConfig.builder()
                            .setFcmOptions(WebpushFcmOptions.withLink(link))
                            .build());
            if (data != null && !data.isEmpty()) builder.putAllData(data);
            FirebaseMessaging.getInstance().sendAsync(builder.build());
        } catch (Exception e) {
            log.warn("[FCM] Failed to dispatch web push: {}", e.getMessage());
        }
    }

    private static String roomLabel(String title, String locality) {
        if (title != null && !title.isBlank()) return title;
        return "your room in " + (locality != null ? locality : "your area");
    }
}
