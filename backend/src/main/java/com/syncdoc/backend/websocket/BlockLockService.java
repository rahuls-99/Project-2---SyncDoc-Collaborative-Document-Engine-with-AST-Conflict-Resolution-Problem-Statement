package com.syncdoc.backend.websocket;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

@Service
public class BlockLockService {

    private record LockOwner(String userEmail, long acquiredAtEpochMs) {}

    private final Map<String, LockOwner> locks = new ConcurrentHashMap<>();

    public boolean tryAcquire(Long docId, String blockId, String userEmail) {
        String key = docId + ":" + blockId;
        LockOwner existing = locks.get(key);
        if (existing == null || existing.userEmail().equals(userEmail)) {
            locks.put(key, new LockOwner(userEmail, System.currentTimeMillis()));
            return true;
        }
        return false;
    }

    public void release(Long docId, String blockId, String userEmail) {
        String key = docId + ":" + blockId;
        locks.computeIfPresent(key, (k, owner) -> owner.userEmail().equals(userEmail) ? null : owner);
    }

    public void releaseAllForUser(Long docId, String userEmail) {
        String prefix = docId + ":";
        locks.entrySet().removeIf(entry ->
                entry.getKey().startsWith(prefix) && entry.getValue().userEmail().equals(userEmail));
    }

    public String ownerOf(Long docId, String blockId) {
        LockOwner owner = locks.get(docId + ":" + blockId);
        return owner == null ? null : owner.userEmail();
    }
}
