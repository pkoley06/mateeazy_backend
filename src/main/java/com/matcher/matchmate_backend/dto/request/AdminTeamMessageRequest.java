package com.matcher.matchmate_backend.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.UUID;

/** A message from the MateEazy Team: to [userIds], or to every active user when [all] is true. */
@Data
public class AdminTeamMessageRequest {
    @NotBlank
    @Size(max = 2000)
    private String content;
    private Boolean all;
    private List<UUID> userIds;
}
