package com.matcher.matchmate_backend.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** PUT /api/v1/chat/conversations/{conversationId}/rating */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SubmitRatingRequest {

    @NotNull(message = "Score is required")
    @Min(value = 1, message = "Score must be between 1 and 5")
    @Max(value = 5, message = "Score must be between 1 and 5")
    private Integer score;

    @Size(max = 1000, message = "Comment cannot exceed 1000 characters")
    private String comment;
}
