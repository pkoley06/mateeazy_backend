package com.matcher.matchmate_backend.service;

import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.Listing;
import com.matcher.matchmate_backend.repository.ListingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Tells a host that their open room still shows a move-in date that has passed, so they can
 * update the date or list a fresh room. A stale date misleads seekers. Each room is reminded
 * once per date: the mark is cleared when the host changes the date.
 */
@Service
public class ListingExpiryNotifier {

    public static final String TYPE = "LISTING_MOVE_IN_EXPIRED";
    private static final Logger log = LoggerFactory.getLogger(ListingExpiryNotifier.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final ListingRepository listingRepository;
    private final UserNotificationService inboxService;
    private final NotificationService notificationService;
    private final SimpMessagingTemplate messagingTemplate;

    public ListingExpiryNotifier(
            ListingRepository listingRepository,
            UserNotificationService inboxService,
            NotificationService notificationService,
            SimpMessagingTemplate messagingTemplate
    ) {
        this.listingRepository = listingRepository;
        this.inboxService = inboxService;
        this.notificationService = notificationService;
        this.messagingTemplate = messagingTemplate;
    }

    /** Reminds every host whose open room has an expired move-in date. Returns how many were told. */
    public int remindAll(LocalDate today) {
        int sent = 0;
        for (Listing due : listingRepository.findMoveInExpiredNotNotified(today)) {
            try {
                if (remindHost(due.getId(), today)) sent++;
            } catch (Exception e) {
                // One bad room must not stop the rest.
                log.error("Move-in reminder failed for listing {}: {}", due.getId(), e.getMessage(), e);
            }
        }
        return sent;
    }

    @Transactional
    public boolean remindHost(UUID listingId, LocalDate today) {
        Listing listing = listingRepository.findById(listingId).orElse(null);
        if (listing == null || !Boolean.TRUE.equals(listing.getIsAvailable())) return false;
        if (listing.getMoveInDate() == null || !listing.getMoveInDate().isBefore(today)) return false;
        if (listing.getMoveInExpiredNotifiedAt() != null) return false;

        AppUser host = listing.getHostUser();
        // Mark first: a host who cannot be reached today should not be retried every day.
        listing.setMoveInExpiredNotifiedAt(OffsetDateTime.now());
        listingRepository.save(listing);
        if (host == null || !Boolean.TRUE.equals(host.getIsActive()) || Boolean.TRUE.equals(host.getIsSuspended())) {
            return false;
        }

        String place = listing.getLocalityName() != null && !listing.getLocalityName().isBlank()
                ? listing.getLocalityName() : listing.getTitle();
        String title = "Your room's move-in date has passed";
        String body = "The move-in date for your room in " + place + " was "
                + listing.getMoveInDate().format(DATE)
                + ". Update it or list a new room so seekers see accurate details.";

        Map<String, String> data = new HashMap<>();
        data.put("type", TYPE);
        data.put("listingId", listing.getId().toString());
        data.put("route", "/discover/room/" + listing.getId());
        data.put("click_action", "FLUTTER_NOTIFICATION_CLICK");

        UUID stored = inboxService.record(host.getId(), TYPE, title, body, data);
        if (stored != null) data.put("notificationId", stored.toString());
        try {
            Map<String, Object> ws = new HashMap<>(data);
            ws.put("title", title);
            ws.put("body", body);
            messagingTemplate.convertAndSendToUser(host.getId().toString(), "/queue/notifications", ws);
        } catch (Exception e) {
            log.debug("[WebSocket] Could not push move-in reminder to user #{}: {}", host.getId(), e.getMessage());
        }
        notificationService.sendWebPush(host.getWebFcmToken(), title, body, data);
        notificationService.sendPush(host.getFcmToken(), title, body, data);
        return true;
    }
}
