package com.syncdoc.backend.dto;

public record DeleteBlockRequest(
        String blockId,
        Long version
) {
}
