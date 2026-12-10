package com.matcher.matchmate_backend.repository;

import com.matcher.matchmate_backend.model.entity.DeletedAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DeletedAccountRepository extends JpaRepository<DeletedAccount, UUID> {
}
