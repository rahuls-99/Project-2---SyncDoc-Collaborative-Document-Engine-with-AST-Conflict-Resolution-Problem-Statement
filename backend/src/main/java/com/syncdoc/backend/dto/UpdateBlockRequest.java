package com.syncdoc.backend.dto;

import tools.jackson.databind.JsonNode;

public record UpdateBlockRequest(
        String blockId,
        String type,
        String text,
        String language,
        Integer level,
        JsonNode children,
        Long version
) {
}
