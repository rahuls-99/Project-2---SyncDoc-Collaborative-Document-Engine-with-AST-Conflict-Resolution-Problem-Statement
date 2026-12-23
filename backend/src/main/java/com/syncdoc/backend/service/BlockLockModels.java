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
            return !expiresAt.isAfter(now);
        }
    }

    public record LockSnapshotItem(
            String blockId,
            String holderUserId,
            String senderEmail,
            Instant acquiredAt,
            Instant expiresAt
    ) {
        public static LockSnapshotItem from(LockEntry entry) {
            return new LockSnapshotItem(
                    entry.blockId(),
                    entry.holderUserId(),
                    entry.senderEmail(),
                    entry.acquiredAt(),
                    entry.expiresAt()
            );
        }
    }

    public enum LockOutcomeStatus {
        GRANTED,
        RENEWED,
        CONFLICT,
        RELEASED,
        NOT_OWNER,
        NOT_FOUND
    }

    public record LockResult(
            LockOutcomeStatus status,
            String docId,
            String blockId,
            LockEntry currentLock,
            boolean stateChanged
    ) {}

    public record LockClientEvent(
            String type,      // "LOCK_BLOCK" | "UNLOCK_BLOCK"
            String blockId
    ) {}

    public record LockBroadcastEvent(
            String type,      // "LOCK_STATE" | "LOCK_CONFLICT" | "LOCK_SNAPSHOT"
            String docId,
            String blockId,
            String status,
            LockSnapshotItem lock,
            List<LockSnapshotItem> locks
    ) {}
}
