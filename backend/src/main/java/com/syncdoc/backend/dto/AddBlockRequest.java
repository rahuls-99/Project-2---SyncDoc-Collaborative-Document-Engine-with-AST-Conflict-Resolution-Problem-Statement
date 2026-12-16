package com.syncdoc.backend.dto;

import tools.jackson.databind.JsonNode;

public record AddBlockRequest(
        String parentId,
        JsonNode block,
        Long version
) {
}
