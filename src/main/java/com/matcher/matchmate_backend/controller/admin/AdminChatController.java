package com.matcher.matchmate_backend.controller.admin;

import com.matcher.matchmate_backend.dto.request.AdminTeamMessageRequest;
import com.matcher.matchmate_backend.dto.response.AdminChatResponse;
import com.matcher.matchmate_backend.dto.response.PageResponse;
import com.matcher.matchmate_backend.service.AdminChatService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/** Chat security log and MateEazy Team messaging. Protected by the admin filter chain (ROLE_ADMIN). */
@RestController
@RequestMapping("/api/v1/admin/chats")
public class AdminChatController {

    private final AdminChatService service;

    public AdminChatController(AdminChatService service) {
        this.service = service;
    }

    /** Person-to-person conversations (team=false) or the MateEazy Team inbox (team=true). */
    @GetMapping
    public ResponseEntity<PageResponse<AdminChatResponse>> list(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "false") boolean team,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(service.list(search, team, page, size));
    }

    @GetMapping("/{id}/messages")
    public ResponseEntity<PageResponse<AdminChatResponse.Message>> messages(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size
    ) {
        return ResponseEntity.ok(service.messages(id, page, size));
    }

    @PostMapping("/team")
    public ResponseEntity<Map<String, Integer>> sendAsTeam(@Valid @RequestBody AdminTeamMessageRequest request) {
        return ResponseEntity.ok(Map.of("recipients", service.sendAsTeam(request)));
    }
}
