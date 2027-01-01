package com.syncdoc.backend.websocket;
import com.syncdoc.backend.lock.LockConflictException;
import com.syncdoc.backend.service.BlockLockService;
import com.syncdoc.backend.service.ValidationAuditService;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
@Component
public class SyncDocWebSocketHandler extends TextWebSocketHandler {
    private final BlockLockService lockService;
    private final LockSessionRegistry sessionRegistry;
    private final LockEventBroadcaster broadcaster;
    private final ObjectMapper objectMapper;
    private final ValidationAuditService auditService;
    public SyncDocWebSocketHandler(
            BlockLockService lockService,
            LockSessionRegistry sessionRegistry,
            LockEventBroadcaster broadcaster,
            ObjectMapper objectMapper,
            ValidationAuditService auditService
    ) {
        this.lockService = lockService;
        this.sessionRegistry = sessionRegistry;
        this.broadcaster = broadcaster;
        this.objectMapper = objectMapper;
        this.auditService = auditService;
    }
    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String userId = extractAuthenticatedUserId(session);
        sessionRegistry.register(session, userId);
    }
    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        JsonNode root;
        try {
            root = objectMapper.readTree(message.getPayload());
        } catch (Exception ex) {
            recordWsAudit(null, null, "WS_MALFORMED_JSON", "Invalid WebSocket JSON payload");
            broadcaster.sendConflict(session.getId(), "INVALID_PAYLOAD", "Malformed JSON frame", null);
            return;
        }
        String action = root.path("action").asText("").trim();
        String userId = sessionRegistry.userIdFor(session.getId());
        String docId = root.path("documentId").asText("").trim();
        String blockId = root.path("blockId").asText("").trim();
        try {
            switch (action) {
                case "SUBSCRIBE_DOC" -> {
                    if (docId.isBlank()) {
                        rejectInvalidPayload(session, null, null, "documentId is required");
                        return;
                    }
                    sessionRegistry.subscribe(docId, session.getId());
                    broadcaster.sendSnapshot(session.getId(), docId, lockService.getSnapshot(docId));
                }
                case "RESYNC_REQUEST" -> {
                    if (docId.isBlank()) {
                        rejectInvalidPayload(session, null, null, "documentId is required");
                        return;
                    }
                    broadcaster.sendSnapshot(session.getId(), docId, lockService.getSnapshot(docId));
                }
                case "LOCK_HEARTBEAT" -> {
                    if (docId.isBlank() || blockId.isBlank()) {
                        rejectInvalidPayload(session, docId, blockId, "documentId and blockId are required");
                        return;
                    }
                    lockService.heartbeatRenew(
                            docId,
                            blockId,
                            userId,
                            session.getId(),
                            root.path("lockToken").asText()
                    );
                }
                case "LOCK_ACQUIRE" -> {
                    if (docId.isBlank() || blockId.isBlank()) {
                        rejectInvalidPayload(session, docId, blockId, "documentId and blockId are required");
                        return;
                    }
                    sessionRegistry.subscribe(docId, session.getId());
                    boolean allowTakeover = root.path("allowSameUserTabTakeover").asBoolean(false);
                    lockService.acquireLock(
                            docId,
                            blockId,
                            userId,
                            session.getId(),
                            allowTakeover
                    );
                }
                default -> {
                    recordWsAudit(docId, blockId, "WS_UNKNOWN_ACTION", "Unsupported WS action: " + action);
                    broadcaster.sendConflict(session.getId(), "UNKNOWN_ACTION", "Unsupported WS action", null);
                }
            }
        } catch (LockConflictException ex) {
            recordWsAudit(docId, blockId, ex.getCode(), ex.getMessage());
            broadcaster.sendConflict(session.getId(), ex.getCode(), ex.getMessage(), ex.getCurrentLock());
            if (!docId.isBlank()) {
                broadcaster.sendSnapshot(session.getId(), docId, lockService.getSnapshot(docId));
            }
        }
    }
    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String sessionId = session.getId();
        lockService.releaseLocksForSession(sessionId, "WS_DISCONNECT_" + status.getCode());
        sessionRegistry.unregister(sessionId);
    }
    private void rejectInvalidPayload(
            WebSocketSession session,
            String docId,
            String blockId,
            String message
    ) {
        recordWsAudit(docId, blockId, "WS_INVALID_PAYLOAD", message);
        broadcaster.sendConflict(session.getId(), "INVALID_PAYLOAD", message, null);
    }
    private void recordWsAudit(String docId, String blockId, String code, String message) {
        if (auditService == null) {
            return;
        }
        try {
            auditService.recordFailure(docId, blockId, code, 400, "/ws/syncdoc", message);
        } catch (Exception ignored) {
        }
    }
    private String extractAuthenticatedUserId(WebSocketSession session) {
        Object attr = session.getAttributes().get("userId");
        if (attr != null) {
            return attr.toString();
        }
        return session.getPrincipal() != null ? session.getPrincipal().getName() : "anonymous";
    }
}
