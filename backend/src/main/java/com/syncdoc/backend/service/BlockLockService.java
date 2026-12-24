package com.syncdoc.backend.service;
import com.syncdoc.backend.lock.BlockLockRegistry;
import com.syncdoc.backend.lock.LockBroadcastEvent;
import com.syncdoc.backend.lock.LockConflictException;
import com.syncdoc.backend.lock.LockEntry;
import com.syncdoc.backend.lock.LockEventType;
import com.syncdoc.backend.lock.LockKey;
import com.syncdoc.backend.websocket.LockEventBroadcaster;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
@Service
public class BlockLockService {
    private static final Duration DEFAULT_TTL = Duration.ofSeconds(30);
    private final BlockLockRegistry registry;
    private final LockEventBroadcaster broadcaster;
    public BlockLockService(BlockLockRegistry registry, LockEventBroadcaster broadcaster) {
        this.registry = registry;
        this.broadcaster = broadcaster;
    }
    public LockEntry acquireLock(
            String documentId,
            String blockId,
            String userId,
            String sessionId,
            boolean allowSameUserTabTakeover
    ) {
        LockKey key = new LockKey(documentId, blockId);
        Instant now = Instant.now();
        while (true) {
            LockEntry existing = registry.get(key);
            if (existing == null) {
                LockEntry fresh = new LockEntry(key, userId, sessionId, newToken(), 1L, now.plus(DEFAULT_TTL));
                if (registry.putIfAbsent(key, fresh)) {
                    broadcaster.broadcast(new LockBroadcastEvent(
                            LockEventType.LOCKED, documentId, blockId, userId, fresh.lockToken(),
                            fresh.version(), fresh.expiresAt(), "ACQUIRED"
                    ));
                    return fresh;
                }
                continue;
            }
            if (existing.isExpired(now)) {
                LockEntry takeover = new LockEntry(
                        key, userId, sessionId, newToken(), existing.version() + 1, now.plus(DEFAULT_TTL)
                );
                if (registry.replaceExact(key, existing, takeover)) {
                    broadcaster.broadcast(new LockBroadcastEvent(
                            LockEventType.LOCKED, documentId, blockId, userId, takeover.lockToken(),
                            takeover.version(), takeover.expiresAt(), "TAKEOVER_AFTER_EXPIRY"
                    ));
                    return takeover;
                }
                continue;
            }
            if (existing.ownerId().equals(userId)) {
                if (existing.sessionId().equals(sessionId) || allowSameUserTabTakeover) {
                    LockEntry updated = new LockEntry(
                            key, userId, sessionId, newToken(), existing.version() + 1, now.plus(DEFAULT_TTL)
                    );
                    if (registry.replaceExact(key, existing, updated)) {
                        broadcaster.broadcast(new LockBroadcastEvent(
                                LockEventType.RENEWED, documentId, blockId, userId, updated.lockToken(),
                                updated.version(), updated.expiresAt(), "SESSION_UPDATED"
                        ));
                        return updated;
                    }
                    continue;
                }
                throw new LockConflictException(
                        "DUPLICATE_TAB_CONFLICT",
                        "Block is locked by another active tab of this user",
                        existing
                );
            }
            throw new LockConflictException(
                    "LOCK_HELD",
                    "Block is currently locked by another collaborator",
                    existing
            );
        }
    }
    public LockEntry heartbeatRenew(
            String documentId,
            String blockId,
            String userId,
            String sessionId,
            String lockToken
    ) {
        LockKey key = new LockKey(documentId, blockId);
        Instant now = Instant.now();
        while (true) {
            LockEntry current = registry.get(key);
            if (current == null || current.isExpired(now)) {
                throw new LockConflictException(
                        "LOCK_EXPIRED_OR_MISSING",
                        "Lock expired or no longer exists; resync required",
                        current
                );
            }
            if (!current.ownerId().equals(userId)
                    || !current.sessionId().equals(sessionId)
                    || !current.lockToken().equals(lockToken)) {
                throw new LockConflictException(
                        "STALE_HEARTBEAT",
                        "Stale lockToken, mismatched owner, or superseded session",
                        current
                );
            }
            LockEntry renewed = current.renewed(current.lockToken(), now.plus(DEFAULT_TTL));
            if (registry.replaceExact(key, current, renewed)) {
                broadcaster.broadcast(new LockBroadcastEvent(
                        LockEventType.RENEWED, documentId, blockId, userId, renewed.lockToken(),
                        renewed.version(), renewed.expiresAt(), "HEARTBEAT"
                ));
                return renewed;
            }
        }
    }
    public void validateMutationAuthority(
            String documentId,
            String blockId,
            String userId,
            String lockToken,
            long expectedVersion
    ) {
        LockKey key = new LockKey(documentId, blockId);
        Instant now = Instant.now();
        LockEntry current = registry.get(key);
        if (current == null || current.isExpired(now)) {
            throw new LockConflictException(
                    "LOCK_EXPIRED",
                    "Cannot mutate block without an active lock",
                    current
            );
        }
        if (!current.ownerId().equals(userId)
                || !current.lockToken().equals(lockToken)
                || current.version() != expectedVersion) {
            throw new LockConflictException(
                    "VERSION_OR_OWNER_MISMATCH",
                    "Stale mutation rejected; fetch latest lock snapshot",
                    current
            );
        }
    }
    public List<LockBroadcastEvent> releaseLocksForSession(String sessionId, String reason) {
        Set<LockKey> candidateKeys = registry.drainSessionKeys(sessionId);
        if (candidateKeys.isEmpty()) {
            return List.of();
        }
        List<LockBroadcastEvent> releasedEvents = new ArrayList<>();
        for (LockKey key : candidateKeys) {
            LockEntry current = registry.get(key);
            if (current != null && sessionId.equals(current.sessionId()) && registry.removeExact(key, current)) {
                LockBroadcastEvent event = new LockBroadcastEvent(
                        LockEventType.RELEASED,
                        key.documentId(),
                        key.blockId(),
                        current.ownerId(),
                        current.lockToken(),
                        current.version() + 1,
                        Instant.now(),
                        reason
                );
                releasedEvents.add(event);
                broadcaster.broadcast(event);
            }
        }
        return releasedEvents;
    }
    public int sweepExpiredLocks() {
        Instant now = Instant.now();
        int expiredCount = 0;
        for (LockEntry entry : registry.allLocks()) {
            if (entry.isExpired(now) && registry.removeExact(entry.key(), entry)) {
                expiredCount++;
                broadcaster.broadcast(new LockBroadcastEvent(
                        LockEventType.EXPIRED,
                        entry.key().documentId(),
                        entry.key().blockId(),
                        entry.ownerId(),
                        entry.lockToken(),
                        entry.version() + 1,
                        now,
                        "TTL_EXPIRED"
                ));
            }
        }
        return expiredCount;
    }
    public List<LockEntry> getSnapshot(String documentId) {
        return registry.snapshotForDocument(documentId);
    }
    private String newToken() {
        return UUID.randomUUID().toString();
    }
}