package com.syncdoc.backend.websocket;
import org.springframework.stereotype.Component;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
@Component
public class YjsStateStore {
    public record StoredUpdate(
            String blockId,
            String updateBase64,
            String clientId,
            String actorUserId,
            long sequence
    ) {}
    private static final int MAX_UPDATES_PER_DOC = 500;
    private final ConcurrentHashMap<String, Deque<StoredUpdate>> docs = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> sequences = new ConcurrentHashMap<>();
    public StoredUpdate append(String documentId, String blockId, String updateBase64, String clientId, String actorUserId) {
        long seq = sequences.merge(documentId, 1L, Long::sum);
        StoredUpdate item = new StoredUpdate(
                blockId == null ? "" : blockId,
                updateBase64,
                clientId == null ? "" : clientId,
                actorUserId == null ? "anonymous" : actorUserId,
                seq
        );
        Deque<StoredUpdate> deque = docs.computeIfAbsent(documentId, k -> new ArrayDeque<>());
        synchronized (deque) {
            if (deque.size() >= MAX_UPDATES_PER_DOC) {
                deque.pollFirst();
            }
            deque.addLast(item);
        }
        return item;
    }
    public List<StoredUpdate> snapshot(String documentId) {
        Deque<StoredUpdate> deque = docs.get(documentId);
        if (deque == null) {
            return List.of();
        }
        synchronized (deque) {
            return new ArrayList<>(deque);
        }
    }
    public Map<String, Object> snapshotPayload(String documentId) {
        List<StoredUpdate> updates = snapshot(documentId);
        long latestSeq = updates.isEmpty() ? 0L : updates.get(updates.size() - 1).sequence();
        return Map.of(
                "type", "YJS_SNAPSHOT",
                "documentId", documentId,
                "latestSequence", latestSeq,
                "updates", updates
        );
    }
}