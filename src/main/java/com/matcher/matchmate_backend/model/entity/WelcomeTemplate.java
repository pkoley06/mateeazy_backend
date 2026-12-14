package com.matcher.matchmate_backend.model.entity;

import com.matcher.matchmate_backend.service.WelcomeMessage;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/** An admin's own wording for one welcome message. */
@Entity
@Table(name = "welcome_templates")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WelcomeTemplate {

    @Id
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private WelcomeMessage role;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(name = "button_label", length = 40)
    private String buttonLabel;

    @Column(name = "action_route", length = 300)
    private String actionRoute;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;
}
