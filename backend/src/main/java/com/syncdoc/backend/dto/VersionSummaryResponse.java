package com.syncdoc.backend.dto;

import java.time.Instant;

public record VersionSummaryResponse(
        String versionId,
        int versionNumber,
        String createdBy,
        Instant createdAt,
        String label
) {
}
