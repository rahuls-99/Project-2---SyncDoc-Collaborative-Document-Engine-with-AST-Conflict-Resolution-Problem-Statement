package com.syncdoc.backend.dto;

import java.time.Instant;

public record RestoreVersionResponse(
        String docId,
        String restoredFromVersionId,
        String newVersionId,
        int newVersionNumber,
        String label,
        Instant restoredAt
) {
}
