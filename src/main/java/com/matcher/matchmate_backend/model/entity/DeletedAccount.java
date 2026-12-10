package com.matcher.matchmate_backend.model.entity;

import com.matcher.matchmate_backend.model.enums.auth.PrimaryAuthProvider;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Proof that an account was purged (V38). Holds no personal details on purpose. */
@Entity
@Table(name = "deleted_accounts")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeletedAccount {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "primary_auth_provider", length = 32)
    private PrimaryAuthProvider primaryAuthProvider;

    @Column(name = "account_created_at")
    private OffsetDateTime accountCreatedAt;

    @Column(name = "deletion_requested_at")
    private OffsetDateTime deletionRequestedAt;

    @Column(name = "purged_at", nullable = false)
    private OffsetDateTime purgedAt;
}
