package com.syncdoc.backend.websocket;
import com.syncdoc.backend.lock.LockBroadcastEvent;
import com.syncdoc.backend.lock.LockEntry;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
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
    public void broadcast(LockBroadcastEvent event) {
        String payload = toJson(Map.of("type", "LOCK_EVENT", "event", event));
        for (String sessionId : sessionRegistry.subscribers(event.documentId())) {
            sendSafe(sessionId, payload);
        }
    }
    public void sendSnapshot(String sessionId, String documentId, List<LockEntry> locks) {
        String payload = toJson(Map.of(
                "type", "LOCK_SNAPSHOT",
                "documentId", documentId,
                "locks", locks
        ));
        sendSafe(sessionId, payload);
    }
    public void sendConflict(String sessionId, String code, String message, LockEntry currentLock) {
        String payload = toJson(Map.of(
                "type", "LOCK_CONFLICT",
                "status", 409,
                "code", code,
                "message", message,
                "currentLock", currentLock
        ));
        sendSafe(sessionId, payload);
    }
    public void sendYjsSnapshot(String sessionId, String documentId, YjsStateStore yjsStateStore) {
        String payload = toJson(yjsStateStore.snapshotPayload(documentId, sessionId));
        sendSafe(sessionId, payload);
    }
    private void sendSafe(String sessionId, String json) {
        WebSocketSession session = sessionRegistry.session(sessionId);
        if (session != null && session.isOpen()) {
            try {
                synchronized (session) {
                    session.sendMessage(new TextMessage(json));
                }
            } catch (Exception ignored) {
                // Closed/broken sockets are cleaned up by afterConnectionClosed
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