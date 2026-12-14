package com.matcher.matchmate_backend.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record WelcomeTemplateRequest(
        // Short of the 2000 message limit so that a long first name still fits.
        @NotBlank @Size(max = 1900) String content,
        @Size(max = 40) String buttonLabel,
        @Size(max = 300) String actionRoute,
        boolean enabled
) {}
