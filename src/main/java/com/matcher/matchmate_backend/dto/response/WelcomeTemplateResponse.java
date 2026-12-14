package com.matcher.matchmate_backend.dto.response;

public record WelcomeTemplateResponse(
        String role,
        String content,
        String buttonLabel,
        String actionRoute,
        boolean enabled
) {}
