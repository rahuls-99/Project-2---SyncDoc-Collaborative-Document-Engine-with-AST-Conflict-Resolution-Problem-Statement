package com.syncdoc.backend.websocket;
import com.syncdoc.backend.lock.LockConflictException;
import java.util.Base64;
import com.syncdoc.backend.service.BlockLockService;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
@Component
public class SyncWebSocketHandler extends TextWebSocketHandler {
    private final BlockLockService lockService;
    private final LockSessionRegistry sessionRegistry;
    private final LockEventBroadcaster broadcaster;
    private final YjsStateStore yjsStateStore;
    private final ObjectMapper objectMapper;
    public SyncWebSocketHandler(
            BlockLockService lockService,
            LockSessionRegistry sessionRegistry,
            LockEventBroadcaster broadcaster,
            YjsStateStore yjsStateStore,
            ObjectMapper objectMapper
    ) {
        this.lockService = lockService;
        this.sessionRegistry = sessionRegistry;
        this.broadcaster = broadcaster;
        this.yjsStateStore = yjsStateStore;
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
                case "SUBSCRIBE_DOC", "RESYNC_REQUEST" -> {
                    String docId = root.path("documentId").asText();
                    sessionRegistry.subscribe(docId, session.getId());
                    broadcaster.sendSnapshot(session.getId(), docId, lockService.getSnapshot(docId));
                    broadcaster.sendYjsSnapshot(session.getId(), docId, yjsStateStore);
                }
                case "LOCK_ACQUIRE", "LOCK_RENEW" -> {
                    boolean allowTakeover = root.path("allowSameUserTabTakeover").asBoolean(false);
                    lockService.acquireLock(
                            root.path("documentId").asText(),
                            root.path("blockId").asText(),
                            userId,
                            session.getId(),
                            allowTakeover
                    );
                }
                case "LOCK_HEARTBEAT" -> lockService.heartbeatRenew(
                        root.path("documentId").asText(),
                        root.path("blockId").asText(),
                        userId,
                        session.getId(),
                        root.path("lockToken").asText()
                );
                case "YJS_UPDATE" -> {
                    String docId = root.path("documentId").asText("");
                    String updateBase64 = root.path("updateBase64").asText("");
                    String blockId = root.path("blockId").asText("");
                    String clientId = root.path("clientId").asText("");
                    if (docId.isBlank() || updateBase64.isBlank()) {
                        broadcaster.sendConflict(
                                session.getId(),
                                "INVALID_YJS_PAYLOAD",
                                "documentId and updateBase64 are required",
                                null
                        );
                        break;
                    }
                    byte[] decoded;
                    try {
                        decoded = Base64.getDecoder().decode(updateBase64);
                    } catch (IllegalArgumentException ex) {
                        broadcaster.sendConflict(
                                session.getId(),
                                "INVALID_BASE64",
                                "updateBase64 must be valid Base64",
                                null
                        );
                        break;
                    }
                    if (decoded.length > 262_144) {
                        broadcaster.sendConflict(
                                session.getId(),
                                "PAYLOAD_TOO_LARGE",
                                "Yjs update exceeds maximum allowed size",
                                null
                        );
                        break;
                    }
                    sessionRegistry.subscribe(docId, session.getId());
                    yjsStateStore.append(docId, blockId, updateBase64, clientId, userId);
                    broadcaster.broadcastYjsUpdate(
                            docId,
                            blockId,
                            updateBase64,
                            clientId,
                            userId,
                            session.getId()
                    );
                }
                case "LOCK_RELEASE" -> lockService.releaseLocksForSession(session.getId(), "EXPLICIT_RELEASE");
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
        yjsStateStore.releaseInitializerForSession(sessionId);
        sessionRegistry.unregister(sessionId);
    }
    @Override
    public void handleTransportError(WebSocketSession session, @Nullable Throwable exception) {
        String sessionId = session.getId();
        lockService.releaseLocksForSession(sessionId, "WS_TRANSPORT_ERROR");
        yjsStateStore.releaseInitializerForSession(sessionId);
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