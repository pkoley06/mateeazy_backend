package com.matcher.matchmate_backend.repository;

import com.matcher.matchmate_backend.model.entity.WelcomeTemplate;
import com.matcher.matchmate_backend.service.WelcomeMessage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WelcomeTemplateRepository extends JpaRepository<WelcomeTemplate, WelcomeMessage> {
}
