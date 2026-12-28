package com.syncdoc.backend.websocket;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
@Component
public class CursorPresenceRegistry {
    // docId -> (sessionId -> CursorPresenceState)
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, CursorPresenceState>> byDoc =
            new ConcurrentHashMap<>();
    public CursorPresenceState upsert(String sessionId, CursorPresenceState state) {
        byDoc.computeIfAbsent(state.documentId(), ignored -> new ConcurrentHashMap<>())
                .put(sessionId, state);
        return state;
    }
    public Optional<CursorPresenceState> clearSession(String docId, String sessionId) {
        ConcurrentHashMap<String, CursorPresenceState> room = byDoc.get(docId);
        if (room == null) {
            return Optional.empty();
        }
        CursorPresenceState removed = room.remove(sessionId);
        if (room.isEmpty()) {
            byDoc.remove(docId, room);
        }
        return Optional.ofNullable(removed);
    }
    public List<CursorPresenceState> snapshot(String docId) {
        ConcurrentHashMap<String, CursorPresenceState> room = byDoc.get(docId);
        if (room == null || room.isEmpty()) {
            return List.of();
        }
        return List.copyOf(room.values());
    }
    public void removeSessionEverywhere(String sessionId, OnCleared callback) {
        for (var entry : byDoc.entrySet()) {
            String docId = entry.getKey();
            ConcurrentHashMap<String, CursorPresenceState> room = entry.getValue();
            CursorPresenceState removed = room.remove(sessionId);
            if (room.isEmpty()) {
                byDoc.remove(docId, room);
            }
            if (removed != null && callback != null) {
                callback.onCleared(docId, removed);
            }
        }
    }
    @FunctionalInterface
    public interface OnCleared {
        void onCleared(String docId, CursorPresenceState removed);
    }
}
