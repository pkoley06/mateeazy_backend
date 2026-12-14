package com.matcher.matchmate_backend.controller.admin;

import com.matcher.matchmate_backend.dto.request.WelcomeTemplateRequest;
import com.matcher.matchmate_backend.dto.response.WelcomeTemplateResponse;
import com.matcher.matchmate_backend.service.WelcomeMessage;
import com.matcher.matchmate_backend.service.WelcomeMessageService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The wording of the message every new user gets from MateEazy Team. */
@RestController
@RequestMapping("/api/v1/admin/chats/welcome")
public class AdminWelcomeController {

    private final WelcomeMessageService welcomeMessages;

    public AdminWelcomeController(WelcomeMessageService welcomeMessages) {
        this.welcomeMessages = welcomeMessages;
    }

    @GetMapping
    public List<WelcomeTemplateResponse> list() {
        return welcomeMessages.templates();
    }

    @PutMapping("/{role}")
    public WelcomeTemplateResponse save(
            @PathVariable WelcomeMessage role,
            @Valid @RequestBody WelcomeTemplateRequest request
    ) {
        return welcomeMessages.save(role, request);
    }
}
