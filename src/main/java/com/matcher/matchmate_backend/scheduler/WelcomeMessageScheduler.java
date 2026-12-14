package com.matcher.matchmate_backend.scheduler;

import com.matcher.matchmate_backend.service.WelcomeMessageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class WelcomeMessageScheduler {

    private static final Logger log = LoggerFactory.getLogger(WelcomeMessageScheduler.class);

    private final WelcomeMessageService welcomeMessages;

    public WelcomeMessageScheduler(WelcomeMessageService welcomeMessages) {
        this.welcomeMessages = welcomeMessages;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void sendDue() {
        for (UUID userId : welcomeMessages.dueUserIds()) {
            try {
                welcomeMessages.send(userId);
            } catch (RuntimeException e) {
                log.error("Welcome message to {} failed", userId, e);
            }
        }
    }
}
