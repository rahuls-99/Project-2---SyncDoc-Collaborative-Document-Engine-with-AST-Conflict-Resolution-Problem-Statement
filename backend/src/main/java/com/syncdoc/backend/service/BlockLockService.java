package com.syncdoc.backend.service;

import com.syncdoc.backend.config.BlockLockProperties;
import com.syncdoc.backend.service.BlockLockModels.LockEntry;
import com.syncdoc.backend.service.BlockLockModels.LockOutcomeStatus;
import com.syncdoc.backend.service.BlockLockModels.LockResult;
import com.syncdoc.backend.service.BlockLockModels.LockSnapshotItem;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class BlockLockService {

    private final BlockLockProperties properties;
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, LockEntry>> locksByDoc =
            new ConcurrentHashMap<>();

    public BlockLockService(BlockLockProperties properties) {
        this.properties = properties;
    }

    public LockResult acquireOrRenew(
            String docId,
            String blockId,
            String actorUserId,
            String senderEmail,
            String sessionId
    ) {
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(Math.max(1, properties.getTtlSeconds()));

        ConcurrentHashMap<String, LockEntry> docLocks =
                locksByDoc.computeIfAbsent(docId, ignored -> new ConcurrentHashMap<>());

        AtomicReference<LockOutcomeStatus> statusRef = new AtomicReference<>();
        AtomicReference<Boolean> changedRef = new AtomicReference<>(Boolean.FALSE);

        LockEntry resultingEntry = docLocks.compute(blockId, (key, existing) -> {
            if (existing == null || existing.isExpired(now)) {
                statusRef.set(LockOutcomeStatus.GRANTED);
                changedRef.set(Boolean.TRUE);
                return new LockEntry(docId, blockId, actorUserId, senderEmail, sessionId, now, expiresAt);
            }

            boolean sameHolder = Objects.equals(existing.holderUserId(), actorUserId);
            if (sameHolder) {
                statusRef.set(LockOutcomeStatus.RENEWED);
                changedRef.set(Boolean.TRUE);
                return new LockEntry(
                        docId,
                        blockId,
                        existing.holderUserId(),
                        senderEmail != null ? senderEmail : existing.senderEmail(),
                        sessionId,
                        existing.acquiredAt(),
                        expiresAt
                );
            }

            statusRef.set(LockOutcomeStatus.CONFLICT);
            changedRef.set(Boolean.FALSE);
            return existing;
        });

        cleanupEmptyDocMap(docId, docLocks);
        return new LockResult(statusRef.get(), docId, blockId, resultingEntry, changedRef.get());
    }

    public LockResult release(String docId, String blockId, String actorUserId) {
        Instant now = Instant.now();
        ConcurrentHashMap<String, LockEntry> docLocks = locksByDoc.get(docId);
        if (docLocks == null) {
            return new LockResult(LockOutcomeStatus.NOT_FOUND, docId, blockId, null, false);
        }

        AtomicReference<LockOutcomeStatus> statusRef = new AtomicReference<>(LockOutcomeStatus.NOT_FOUND);
        AtomicReference<Boolean> changedRef = new AtomicReference<>(Boolean.FALSE);
        AtomicReference<LockEntry> currentRef = new AtomicReference<>();

        docLocks.computeIfPresent(blockId, (key, existing) -> {
            if (existing.isExpired(now)) {
                statusRef.set(LockOutcomeStatus.NOT_FOUND);
                changedRef.set(Boolean.TRUE);
                return null;
            }
            if (!Objects.equals(existing.holderUserId(), actorUserId)) {
                statusRef.set(LockOutcomeStatus.NOT_OWNER);
                currentRef.set(existing);
                return existing;
            }
            statusRef.set(LockOutcomeStatus.RELEASED);
            changedRef.set(Boolean.TRUE);
            return null;
        });

        cleanupEmptyDocMap(docId, docLocks);
        return new LockResult(statusRef.get(), docId, blockId, currentRef.get(), changedRef.get());
    }

    /** Releases all locks owned by a disconnected WebSocket session and returns affected blockIds. */
    public List<String> releaseBySession(String docId, String sessionId) {
        ConcurrentHashMap<String, LockEntry> docLocks = locksByDoc.get(docId);
        if (docLocks == null || sessionId == null) {
            return List.of();
        }

        List<String> releasedBlocks = new ArrayList<>();
        docLocks.forEach((blockId, entry) -> {
            if (Objects.equals(entry.sessionId(), sessionId)) {
                if (docLocks.remove(blockId, entry)) {
                    releasedBlocks.add(blockId);
                }
            }
        });
        cleanupEmptyDocMap(docId, docLocks);
        return releasedBlocks;
    }

    public List<LockSnapshotItem> snapshot(String docId) {
        Instant now = Instant.now();
        ConcurrentHashMap<String, LockEntry> docLocks = locksByDoc.get(docId);
        if (docLocks == null || docLocks.isEmpty()) {
            return List.of();
        }

        List<LockSnapshotItem> active = new ArrayList<>();
        docLocks.forEach((blockId, entry) -> {
            if (entry.isExpired(now)) {
                docLocks.remove(blockId, entry);
            } else {
                active.add(LockSnapshotItem.from(entry));
            }
        });
        cleanupEmptyDocMap(docId, docLocks);
        active.sort(Comparator.comparing(LockSnapshotItem::blockId));
        return active;
    }

    @Scheduled(fixedDelayString = "${syncdoc.lock.cleanup-interval-ms:10000}")
    public void sweepExpiredLocks() {
        Instant now = Instant.now();
        locksByDoc.forEach((docId, docLocks) -> {
            docLocks.forEach((blockId, entry) -> {
                if (entry.isExpired(now)) {
                    docLocks.remove(blockId, entry);
                }
            });
            cleanupEmptyDocMap(docId, docLocks);
        });
    }

    private void cleanupEmptyDocMap(String docId, ConcurrentHashMap<String, LockEntry> docLocks) {
        if (docLocks.isEmpty()) {
            locksByDoc.remove(docId, docLocks);
        }
    }
}
