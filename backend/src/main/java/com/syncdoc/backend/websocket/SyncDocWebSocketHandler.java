package com.syncdoc.backend.websocket;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.syncdoc.backend.lock.LockConflictException;
import com.syncdoc.backend.service.BlockLockService;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class SyncDocWebSocketHandler extends TextWebSocketHandler {

    private final BlockLockService lockService;
    private final LockSessionRegistry sessionRegistry;
    private final LockEventBroadcaster broadcaster;
    private final ObjectMapper objectMapper;

    public SyncDocWebSocketHandler(
            BlockLockService lockService,
            LockSessionRegistry sessionRegistry,
            LockEventBroadcaster broadcaster,
            ObjectMapper objectMapper
    ) {
        this.lockService = lockService;
        this.sessionRegistry = sessionRegistry;
        this.broadcaster = broadcaster;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String userId = extractAuthenticatedUserId(session);
        sessionRegistry.register(session, userId);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        JsonNode root = objectMapper.readTree(message.getPayload());
        String action = root.path("action").asText();
        String userId = sessionRegistry.userIdFor(session.getId());

        try {
            switch (action) {
                case "SUBSCRIBE_DOC" -> {
                    String docId = root.path("documentId").asText();
                    sessionRegistry.subscribe(docId, session.getId());
                    broadcaster.sendSnapshot(session.getId(), docId, lockService.getSnapshot(docId));
                }
                case "RESYNC_REQUEST" -> {
                    String docId = root.path("documentId").asText();
                    broadcaster.sendSnapshot(session.getId(), docId, lockService.getSnapshot(docId));
                }
                case "LOCK_HEARTBEAT" -> {
                    lockService.heartbeatRenew(
                            root.path("documentId").asText(),
                            root.path("blockId").asText(),
                            userId,
                            session.getId(),
                            root.path("lockToken").asText()
                    );
                }
                case "LOCK_ACQUIRE" -> {
                    boolean allowTakeover = root.path("allowSameUserTabTakeover").asBoolean(false);
                    lockService.acquireLock(
                            root.path("documentId").asText(),
                            root.path("blockId").asText(),
                            userId,
                            session.getId(),
                            allowTakeover
                    );
                }
                default -> broadcaster.sendConflict(session.getId(), "UNKNOWN_ACTION", "Unsupported WS action", null);
            }
        } catch (LockConflictException ex) {
            broadcaster.sendConflict(session.getId(), ex.getCode(), ex.getMessage(), ex.getCurrentLock());
            String docId = root.path("documentId").asText("");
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

    private String extractAuthenticatedUserId(WebSocketSession session) {
        Object attr = session.getAttributes().get("userId");
        if (attr != null) {
            return attr.toString();
        }
        return session.getPrincipal() != null ? session.getPrincipal().getName() : "anonymous";
    }
}
