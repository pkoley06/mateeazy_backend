package com.matcher.matchmate_backend.service;

import com.matcher.matchmate_backend.dto.request.WelcomeTemplateRequest;
import com.matcher.matchmate_backend.dto.response.WelcomeTemplateResponse;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.WelcomeTemplate;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.WelcomeTemplateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Sends the Team welcome a few minutes after sign-up, once the role question has been answered. */
@Service
public class WelcomeMessageService {

    private final AppUserRepository userRepository;
    private final WelcomeTemplateRepository templateRepository;
    private final ChatService chatService;

    public WelcomeMessageService(AppUserRepository userRepository,
                                 WelcomeTemplateRepository templateRepository,
                                 ChatService chatService) {
        this.userRepository = userRepository;
        this.templateRepository = templateRepository;
        this.chatService = chatService;
    }

    public List<UUID> dueUserIds() {
        return userRepository.findWelcomeDue(OffsetDateTime.now());
    }

    /** Sends at most once: clearing the due time is part of the same transaction. */
    @Transactional
    public void send(UUID userId) {
        AppUser user = userRepository.findById(userId).orElse(null);
        if (user == null || user.getWelcomeDueAt() == null) return;
        user.setWelcomeDueAt(null);
        userRepository.save(user);
        if (!Boolean.TRUE.equals(user.getIsActive()) || Boolean.TRUE.equals(user.getIsSuspended())) return;

        WelcomeMessage role = user.getWelcomeRole() == null ? WelcomeMessage.OTHER : user.getWelcomeRole();
        WelcomeTemplateResponse template = template(role);
        if (!template.enabled()) return;
        // The push opens the chat, so the guide is read before the button is used.
        chatService.sendAsTeam(userId, WelcomeMessage.fill(template.content(), user.getFullName()),
                template.actionRoute(), template.buttonLabel(), true);
    }

    public List<WelcomeTemplateResponse> templates() {
        return Arrays.stream(WelcomeMessage.values()).map(this::template).toList();
    }

    @Transactional
    public WelcomeTemplateResponse save(WelcomeMessage role, WelcomeTemplateRequest request) {
        String route = AdminChatService.cleanRoute(request.actionRoute());
        String label = null;
        if (route != null) {
            label = request.buttonLabel() == null || request.buttonLabel().isBlank()
                    ? "Open"
                    : request.buttonLabel().trim();
        }
        templateRepository.save(WelcomeTemplate.builder()
                .role(role)
                .content(request.content().strip())
                .buttonLabel(label)
                .actionRoute(route)
                .enabled(request.enabled())
                .updatedAt(OffsetDateTime.now())
                .build());
        return template(role);
    }

    private WelcomeTemplateResponse template(WelcomeMessage role) {
        return templateRepository.findById(role)
                .map(t -> new WelcomeTemplateResponse(
                        role.name(), t.getContent(), t.getButtonLabel(), t.getActionRoute(), t.isEnabled()))
                .orElseGet(() -> new WelcomeTemplateResponse(
                        role.name(), role.text(), role.button(), role.route(), true));
    }
}
