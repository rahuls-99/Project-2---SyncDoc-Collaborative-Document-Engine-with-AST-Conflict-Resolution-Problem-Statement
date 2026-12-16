package com.syncdoc.backend.dto;

import java.time.LocalDateTime;

public record DocDetailResponse(
        String docId,
        String title,
        String ownerUserId,
        Long revision,
        Object ast,
        String rawContent,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
