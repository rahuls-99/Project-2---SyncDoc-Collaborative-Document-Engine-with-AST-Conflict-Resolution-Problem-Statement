package com.syncdoc.backend.lock;

import java.time.Instant;

public record LockEntry(
        LockKey key,
        String ownerId,
        String sessionId,
        String lockToken,
        long version,
        Instant expiresAt
) {
    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public LockEntry renewed(String newToken, Instant newExpiresAt) {
        return new LockEntry(key, ownerId, sessionId, newToken, version + 1, newExpiresAt);
    }
}
