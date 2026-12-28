package com.syncdoc.backend.websocket;
import com.syncdoc.backend.lock.LockBroadcastEvent;
import com.syncdoc.backend.lock.LockEntry;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;
@Component
public class LockEventBroadcaster {
    private final LockSessionRegistry sessionRegistry;
    private final ObjectMapper objectMapper;
    public LockEventBroadcaster(LockSessionRegistry sessionRegistry, ObjectMapper objectMapper) {
        this.sessionRegistry = sessionRegistry;
        this.objectMapper = objectMapper;
    }
    public void broadcastYjsUpdate(
            String documentId,
            String blockId,
            String updateBase64,
            String clientId,
            String actorUserId,
            String excludeSessionId
    ) {
        String payload = toJson(Map.of(
                "type", "YJS_UPDATE",
                "documentId", documentId,
                "blockId", blockId == null ? "" : blockId,
                "updateBase64", updateBase64,
                "clientId", clientId == null ? "" : clientId,
                "actorUserId", actorUserId == null ? "anonymous" : actorUserId
        ));
        for (String sessionId : sessionRegistry.subscribers(documentId)) {
            if (!sessionId.equals(excludeSessionId)) {
                sendSafe(sessionId, payload);
            }
        }
    }
    public void broadcastDocumentUpdated(String documentId, long revision, String updatedBy) {
        String payload = toJson(Map.of(
                "type", "DOC_UPDATED",
                "documentId", documentId,
                "revision", revision,
                "updatedBy", updatedBy == null ? "" : updatedBy
        ));
        for (String sessionId : sessionRegistry.subscribers(documentId)) {
            sendSafe(sessionId, payload);
        }
    }
    public void broadcast(LockBroadcastEvent event) {
        String payload = toJson(Map.of("type", "LOCK_EVENT", "event", event));
        for (String sessionId : sessionRegistry.subscribers(event.documentId())) {
            sendSafe(sessionId, payload);
        }
    }
    public void sendSnapshot(String sessionId, String documentId, List<LockEntry> locks) {
        sendSafe(sessionId, toJson(Map.of(
                "type", "LOCK_SNAPSHOT",
                "documentId", documentId,
                "locks", locks
        )));
    }
    public void sendCursorSnapshot(String sessionId, String documentId, List<CursorPresenceState> cursors) {
        sendSafe(sessionId, toJson(Map.of(
                "type", "CURSOR_SNAPSHOT",
                "documentId", documentId,
                "cursors", cursors
        )));
    }
    public void broadcastCursorUpdate(CursorPresenceState state, String excludeSessionId) {
        String payload = toJson(Map.of(
                "type", "CURSOR_UPDATE",
                "documentId", state.documentId(),
                "blockId", state.blockId(),
                "userId", state.userId(),
                "displayName", state.displayName(),
                "anchor", state.anchor(),
                "focus", state.focus(),
                "color", state.color(),
                "updatedAt", state.updatedAt()
        ));
        for (String sessionId : sessionRegistry.subscribers(state.documentId())) {
            if (!sessionId.equals(excludeSessionId)) {
                sendSafe(sessionId, payload);
            }
        }
    }
    public void broadcastCursorClear(String documentId, String userId, String reason, String excludeSessionId) {
        String payload = toJson(Map.of(
                "type", "CURSOR_CLEAR",
                "documentId", documentId,
                "userId", userId == null ? "anonymous" : userId,
                "reason", reason == null ? "BLUR" : reason
        ));
        for (String sessionId : sessionRegistry.subscribers(documentId)) {
            if (!sessionId.equals(excludeSessionId)) {
                sendSafe(sessionId, payload);
            }
        }
    }
    public void sendConflict(String sessionId, String code, String message, LockEntry currentLock) {
        sendSafe(sessionId, toJson(Map.of(
                "type", "LOCK_CONFLICT",
                "status", 409,
                "code", code,
                "message", message,
                "currentLock", currentLock
        )));
    }
    public void sendYjsSnapshot(String sessionId, String documentId, YjsStateStore yjsStateStore) {
        sendSafe(sessionId, toJson(yjsStateStore.snapshotPayload(documentId, sessionId)));
    }
    private void sendSafe(String sessionId, String json) {
        WebSocketSession session = sessionRegistry.session(sessionId);
        if (session != null && session.isOpen()) {
            try {
                synchronized (session) {
                    session.sendMessage(new TextMessage(json));
                }
            } catch (Exception ignored) {
            }
        }
    }
    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize WS payload", e);
        }
    }
}
