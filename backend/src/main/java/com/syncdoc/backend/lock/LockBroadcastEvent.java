package com.syncdoc.backend.lock;

import java.time.Instant;

public record LockBroadcastEvent(
        LockEventType type,
        String documentId,
        String blockId,
        String ownerId,
        String lockToken,
        long version,
        Instant expiresAt,
        String reason
) {}
