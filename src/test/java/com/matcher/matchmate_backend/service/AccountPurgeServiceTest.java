package com.matcher.matchmate_backend.service;

import com.google.firebase.auth.FirebaseAuth;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.DeletedAccount;
import com.matcher.matchmate_backend.model.enums.auth.AccountStatus;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.DeletedAccountRepository;
import com.matcher.matchmate_backend.repository.ListingCommentLikeRepository;
import com.matcher.matchmate_backend.repository.ListingCommentRepository;
import com.matcher.matchmate_backend.repository.ListingLikeRepository;
import com.matcher.matchmate_backend.repository.ListingRepository;
import com.matcher.matchmate_backend.repository.UserBlockRepository;
import com.matcher.matchmate_backend.storage.StorageService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AccountPurgeServiceTest {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final DeletedAccountRepository deleted = mock(DeletedAccountRepository.class);

    private final AccountPurgeService service = new AccountPurgeService(
            users, mock(ListingRepository.class), mock(ListingCommentRepository.class),
            mock(ListingLikeRepository.class), mock(ListingCommentLikeRepository.class),
            mock(UserBlockRepository.class), mock(StorageService.class), mock(FirebaseAuth.class), deleted);

    private AppUser pending(boolean held) {
        AppUser user = AppUser.builder()
                .id(UUID.randomUUID())
                .accountStatus(AccountStatus.PENDING_DELETION)
                .deletionHold(held)
                .build();
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        return user;
    }

    @Test
    void heldAccountIsKept() {
        AppUser user = pending(true);

        service.purgeUser(user.getId());

        verify(users, never()).delete(any(AppUser.class));
        verifyNoInteractions(deleted);
    }

    @Test
    void purgedAccountLeavesARecord() {
        AppUser user = pending(false);

        service.purgeUser(user.getId());

        verify(users).delete(user);
        ArgumentCaptor<DeletedAccount> record = ArgumentCaptor.forClass(DeletedAccount.class);
        verify(deleted).save(record.capture());
        assertEquals(user.getId(), record.getValue().getUserId());
    }
}
