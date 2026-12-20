package com.matcher.matchmate_backend.scheduler;

import com.matcher.matchmate_backend.service.ListingExpiryNotifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;

/** Daily sweep that reminds hosts whose room's move-in date has passed. */
@Component
public class MoveInExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(MoveInExpiryScheduler.class);
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final ListingExpiryNotifier notifier;

    public MoveInExpiryScheduler(ListingExpiryNotifier notifier) {
        this.notifier = notifier;
    }

    /** 10:00 India time: a sensible hour for a phone to buzz. */
    @Scheduled(cron = "0 0 10 * * *", zone = "Asia/Kolkata")
    public void remindHosts() {
        int sent = notifier.remindAll(LocalDate.now(INDIA));
        if (sent > 0) log.info("MoveInExpiryScheduler: reminded {} host(s)", sent);
    }
}
