package com.matcher.matchmate_backend.service;

import com.matcher.matchmate_backend.dto.response.AdminPendingDeletionResponse;
import com.matcher.matchmate_backend.dto.response.PageResponse;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.DeletedAccount;
import com.matcher.matchmate_backend.model.enums.auth.AccountStatus;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.DeletedAccountRepository;
import jakarta.transaction.Transactional;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Admin view of account deletions: who is waiting, who is held, who is gone. */
@Service
public class AdminDeletionService {

    private final AppUserRepository userRepository;
    private final DeletedAccountRepository deletedAccountRepository;

    public AdminDeletionService(AppUserRepository userRepository, DeletedAccountRepository deletedAccountRepository) {
        this.userRepository = userRepository;
        this.deletedAccountRepository = deletedAccountRepository;
    }

    /** Soonest purge first. */
    public PageResponse<AdminPendingDeletionResponse> pending(int page, int size) {
        var pageable = pageRequest(page, size, Sort.by(Sort.Direction.ASC, "scheduledPurgeAt"));
        return PageResponse.of(
                userRepository.findByAccountStatus(AccountStatus.PENDING_DELETION, pageable),
                AdminDeletionService::toResponse);
    }

    /** Newest first. */
    public PageResponse<DeletedAccount> deleted(int page, int size) {
        var pageable = pageRequest(page, size, Sort.by(Sort.Direction.DESC, "purgedAt"));
        return PageResponse.of(deletedAccountRepository.findAll(pageable), account -> account);
    }

    /**
     * Holding keeps the account's data past the grace period (for a legal reason, which is
     * recorded). Releasing lets the next nightly purge delete it if the period has lapsed.
     */
    @Transactional
    public AdminPendingDeletionResponse setHold(UUID userId, boolean held, String reason) {
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (user.getAccountStatus() != AccountStatus.PENDING_DELETION) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This account is not waiting for deletion");
        }
        String trimmed = reason == null ? "" : reason.trim();
        if (held && !StringUtils.hasText(trimmed)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A reason is required to keep an account");
        }
        if (trimmed.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Reason is limited to 500 characters");
        }
        user.setDeletionHold(held);
        user.setDeletionHoldReason(held ? trimmed : null);
        user.setDeletionHoldAt(held ? OffsetDateTime.now() : null);
        return toResponse(userRepository.save(user));
    }

    private static PageRequest pageRequest(int page, int size, Sort sort) {
        return PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 100), sort);
    }

    private static AdminPendingDeletionResponse toResponse(AppUser user) {
        return new AdminPendingDeletionResponse(
                user.getId(),
                user.getFullName(),
                user.getAvatarUrl(),
                user.getEmail(),
                user.getPhoneNumber(),
                user.getDeletionRequestedAt(),
                user.getScheduledPurgeAt(),
                Boolean.TRUE.equals(user.getDeletionHold()),
                user.getDeletionHoldReason(),
                user.getDeletionHoldAt(),
                Boolean.TRUE.equals(user.getIsSuspended()));
    }
}
