package com.syncdoc.backend.lock;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class BlockLockRegistry {

    private final ConcurrentHashMap<LockKey, LockEntry> locksByKey = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<LockKey>> keysBySession = new ConcurrentHashMap<>();

    public LockEntry get(LockKey key) {
        return locksByKey.get(key);
    }

    public Collection<LockEntry> allLocks() {
        return List.copyOf(locksByKey.values());
    }

    public void indexSession(String sessionId, LockKey key) {
        keysBySession.computeIfAbsent(sessionId, id -> ConcurrentHashMap.newKeySet()).add(key);
    }

    public void unindexSession(String sessionId, LockKey key) {
        Set<LockKey> keys = keysBySession.get(sessionId);
        if (keys != null) {
            keys.remove(key);
            if (keys.isEmpty()) {
                keysBySession.remove(sessionId, keys);
            }
        }
    }

    public Set<LockKey> drainSessionKeys(String sessionId) {
        Set<LockKey> removed = keysBySession.remove(sessionId);
        return removed == null ? Set.of() : Set.copyOf(removed);
    }

    public boolean putIfAbsent(LockKey key, LockEntry entry) {
        LockEntry prev = locksByKey.putIfAbsent(key, entry);
        if (prev == null) {
            indexSession(entry.sessionId(), key);
            return true;
        }
        return false;
    }

    public boolean replaceExact(LockKey key, LockEntry expected, LockEntry replacement) {
        boolean replaced = locksByKey.replace(key, expected, replacement);
        if (replaced) {
            if (!expected.sessionId().equals(replacement.sessionId())) {
                unindexSession(expected.sessionId(), key);
            }
            indexSession(replacement.sessionId(), key);
        }
        return replaced;
    }

    public boolean removeExact(LockKey key, LockEntry expected) {
        boolean removed = locksByKey.remove(key, expected);
        if (removed) {
            unindexSession(expected.sessionId(), key);
        }
        return removed;
    }

    public List<LockEntry> snapshotForDocument(String documentId) {
        List<LockEntry> result = new ArrayList<>();
        for (LockEntry entry : locksByKey.values()) {
            if (entry.key().documentId().equals(documentId)) {
                result.add(entry);
            }
        }
        return result;
    }
}
