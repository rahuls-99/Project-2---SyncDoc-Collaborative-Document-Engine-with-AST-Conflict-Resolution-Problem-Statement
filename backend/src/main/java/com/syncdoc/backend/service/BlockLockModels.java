package com.syncdoc.backend.service;

import java.time.Instant;
import java.util.List;

public final class BlockLockModels {

    private BlockLockModels() {}

    public record LockEntry(
            String docId,
            String blockId,
            String holderUserId,
            String senderEmail,
            String sessionId,
            Instant acquiredAt,
            Instant expiresAt
    ) {
        public boolean isExpired(Instant now) {
            return expiresAt == null || !expiresAt.isAfter(now);
        }
    }

    public enum LockOutcome {
        GRANTED,
        RENEWED,
        DENIED,
        RELEASED,
        NOT_HELD
    }

    public record LockDecision(
            LockOutcome outcome,
            String docId,
            String blockId,
            LockEntry activeLock,
            boolean stateChanged
    ) {}

    public record LockSnapshotPayload(
            String type,
            String docId,
            List<LockEntry> locks
    ) {}

    public record LockStatePayload(
            String type,
            String docId,
            String blockId,
            String status,
            LockEntry entry
    ) {}

    public record LockDeniedPayload(
            String type,
            String docId,
            String blockId,
            String holderUserId,
            String senderEmail,
            Instant expiresAt
    ) {}
}
