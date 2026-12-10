package com.matcher.matchmate_backend.controller.admin;

import com.matcher.matchmate_backend.dto.response.AdminPendingDeletionResponse;
import com.matcher.matchmate_backend.dto.response.PageResponse;
import com.matcher.matchmate_backend.model.entity.DeletedAccount;
import com.matcher.matchmate_backend.service.AdminDeletionService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/deletions")
public class AdminDeletionController {

    private final AdminDeletionService deletionService;

    public AdminDeletionController(AdminDeletionService deletionService) {
        this.deletionService = deletionService;
    }

    @GetMapping("/pending")
    public ResponseEntity<PageResponse<AdminPendingDeletionResponse>> pending(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(deletionService.pending(page, size));
    }

    @GetMapping("/deleted")
    public ResponseEntity<PageResponse<DeletedAccount>> deleted(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(deletionService.deleted(page, size));
    }

    @PatchMapping("/{userId}/hold")
    public ResponseEntity<AdminPendingDeletionResponse> setHold(
            @PathVariable UUID userId,
            @RequestBody SetHoldRequest request
    ) {
        return ResponseEntity.ok(deletionService.setHold(userId, request.held(), request.reason()));
    }

    public record SetHoldRequest(boolean held, String reason) {}
}
