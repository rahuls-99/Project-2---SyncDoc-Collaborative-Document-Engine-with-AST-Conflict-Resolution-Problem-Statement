package com.syncdoc.backend.dto;

import java.time.LocalDateTime;

public record DocSummaryResponse(
        String docId,
        String title,
        String ownerUserId,
        Long revision,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
