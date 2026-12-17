package com.syncdoc.backend.dto;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;

public record BlockMutationResponse(
        String docId,
        String blockId,
        Long version,
        Long revision,
        JsonNode ast,
        LocalDateTime updatedAt
) {
}
