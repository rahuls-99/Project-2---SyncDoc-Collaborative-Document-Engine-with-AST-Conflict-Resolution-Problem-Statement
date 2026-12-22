package com.syncdoc.backend.service;

import com.syncdoc.backend.config.BlockLockProperties;
import com.syncdoc.backend.service.BlockLockModels.LockDecision;
import com.syncdoc.backend.service.BlockLockModels.LockEntry;
import com.syncdoc.backend.service.BlockLockModels.LockOutcome;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Service;

@Service
public class BlockLockService {

    private final BlockLockProperties properties;
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, LockEntry>> locksByDoc =
            new ConcurrentHashMap<>();
    private final ScheduledExecutorService sweeper;

    public BlockLockService(BlockLockProperties properties) {
        this.properties = properties;
        this.sweeper = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "block-lock-sweeper");
            t.setDaemon(true);
            return t;
        });
        this.sweeper.scheduleAtFixedRate(
                this::sweepExpiredLocks,
                properties.sweepIntervalMillis(),
                properties.sweepIntervalMillis(),
                TimeUnit.MILLISECONDS
        );
    }

    public LockDecision lockBlock(
            String docId,
            String blockId,
            String callerUserId,
            String senderEmail,
            String sessionId
    ) {
        Objects.requireNonNull(docId, "docId must not be null");
        Objects.requireNonNull(blockId, "blockId must not be null");

        Instant now = Instant.now();
        Instant expiresAt = now.plusMillis(properties.ttlMillis());
        String canonicalHolder = (callerUserId != null && !callerUserId.isBlank())
                ? callerUserId
                : senderEmail;

        LockOutcome[] outcomeRef = new LockOutcome[1];
        boolean[] changedRef = new boolean[1];

        ConcurrentHashMap<String, LockEntry> docLocks =
                locksByDoc.computeIfAbsent(docId, ignored -> new ConcurrentHashMap<>());

        LockEntry resultingEntry = docLocks.compute(blockId, (key, existing) -> {
            if (existing == null || existing.isExpired(now)) {
                outcomeRef[0] = LockOutcome.GRANTED;
                changedRef[0] = true;
                return new LockEntry(
                        docId,
                        blockId,
                        canonicalHolder,
                        senderEmail,
                        sessionId,
                        now,
                        expiresAt
                );
            }

            boolean sameHolder = Objects.equals(existing.holderUserId(), canonicalHolder)
                    || Objects.equals(existing.sessionId(), sessionId);

            if (sameHolder) {
                outcomeRef[0] = LockOutcome.RENEWED;
                changedRef[0] = false;
                return new LockEntry(
                        docId,
                        blockId,
                        canonicalHolder,
                        senderEmail,
                        sessionId,
                        existing.acquiredAt(),
                        expiresAt
                );
            }

            outcomeRef[0] = LockOutcome.DENIED;
            changedRef[0] = false;
            return existing;
        });

        cleanupIfEmpty(docId, docLocks);
        return new LockDecision(outcomeRef[0], docId, blockId, resultingEntry, changedRef[0]);
    }

    public LockDecision unlockBlock(String docId, String blockId, String callerUserId, String sessionId) {
        ConcurrentHashMap<String, LockEntry> docLocks = locksByDoc.get(docId);
        if (docLocks == null) {
            return new LockDecision(LockOutcome.NOT_HELD, docId, blockId, null, false);
        }

        Instant now = Instant.now();
        LockOutcome[] outcomeRef = new LockOutcome[1];
        LockEntry[] removedRef = new LockEntry[1];

        docLocks.compute(blockId, (key, existing) -> {
            if (existing == null || existing.isExpired(now)) {
                outcomeRef[0] = LockOutcome.NOT_HELD;
                return null;
            }

            boolean isHolder = Objects.equals(existing.holderUserId(), callerUserId)
                    || Objects.equals(existing.sessionId(), sessionId);

            if (!isHolder) {
                outcomeRef[0] = LockOutcome.NOT_HELD;
                removedRef[0] = existing;
                return existing;
            }

            outcomeRef[0] = LockOutcome.RELEASED;
            removedRef[0] = existing;
            return null;
        });

        cleanupIfEmpty(docId, docLocks);
        boolean released = outcomeRef[0] == LockOutcome.RELEASED;
        return new LockDecision(outcomeRef[0], docId, blockId, removedRef[0], released);
    }

    public List<LockEntry> releaseBySession(String docId, String sessionId) {
        ConcurrentHashMap<String, LockEntry> docLocks = locksByDoc.get(docId);
        if (docLocks == null || sessionId == null) {
            return List.of();
        }

        List<LockEntry> released = new ArrayList<>();
        docLocks.forEach((blockId, entry) -> {
            if (Objects.equals(entry.sessionId(), sessionId)) {
                if (docLocks.remove(blockId, entry)) {
                    released.add(entry);
                }
            }
        });
        cleanupIfEmpty(docId, docLocks);
        return released;
    }

    public List<LockEntry> snapshot(String docId) {
        ConcurrentHashMap<String, LockEntry> docLocks = locksByDoc.get(docId);
        if (docLocks == null || docLocks.isEmpty()) {
            return List.of();
        }

        Instant now = Instant.now();
        List<LockEntry> active = new ArrayList<>();
        docLocks.forEach((blockId, entry) -> {
            if (entry.isExpired(now)) {
                docLocks.remove(blockId, entry);
            } else {
                active.add(entry);
            }
        });
        cleanupIfEmpty(docId, docLocks);
        return active;
    }

    public void clearDocument(String docId) {
        locksByDoc.remove(docId);
    }

    private void sweepExpiredLocks() {
        Instant now = Instant.now();
        locksByDoc.forEach((docId, docLocks) -> {
            docLocks.forEach((blockId, entry) -> {
                if (entry.isExpired(now)) {
                    docLocks.remove(blockId, entry);
                }
            });
            cleanupIfEmpty(docId, docLocks);
        });
    }

    private void cleanupIfEmpty(String docId, ConcurrentHashMap<String, LockEntry> docLocks) {
        if (docLocks.isEmpty()) {
            locksByDoc.remove(docId, docLocks);
        }
    }

    @PreDestroy
    public void shutdown() {
        sweeper.shutdownNow();
        locksByDoc.clear();
    }
}
