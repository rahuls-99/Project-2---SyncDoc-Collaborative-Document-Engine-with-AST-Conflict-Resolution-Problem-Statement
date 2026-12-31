package com.syncdoc.backend.websocket;

import com.syncdoc.backend.lock.LockConflictException;
import com.syncdoc.backend.service.BlockLockService;
import com.syncdoc.backend.service.CrdtPersistenceWorker;
import java.util.Base64;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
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
    private final CursorPresenceRegistry cursorPresenceRegistry;
    private final CrdtPersistenceWorker crdtPersistenceWorker;
    private final ObjectMapper objectMapper;

    public SyncWebSocketHandler(
            BlockLockService lockService,
            LockSessionRegistry sessionRegistry,
            LockEventBroadcaster broadcaster,
            YjsStateStore yjsStateStore,
            CursorPresenceRegistry cursorPresenceRegistry,
            CrdtPersistenceWorker crdtPersistenceWorker,
            ObjectMapper objectMapper
    ) {
        this.lockService = lockService;
        this.sessionRegistry = sessionRegistry;
        this.broadcaster = broadcaster;
        this.yjsStateStore = yjsStateStore;
        this.cursorPresenceRegistry = cursorPresenceRegistry;
        this.crdtPersistenceWorker = crdtPersistenceWorker;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessionRegistry.register(session, extractAuthenticatedUserId(session));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        JsonNode root = objectMapper.readTree(message.getPayload());
        String action = root.path("action").asText("").trim().toUpperCase(Locale.ROOT).replace('-', '_');
        String userId = sessionRegistry.userIdFor(session.getId());
        try {
            switch (action) {
                case "SUBSCRIBE_DOC", "RESYNC_REQUEST" -> {
                    String docId = root.path("documentId").asText();
                    sessionRegistry.subscribe(docId, session.getId());
                    broadcaster.sendSnapshot(session.getId(), docId, lockService.getSnapshot(docId));
                    broadcaster.sendYjsSnapshot(session.getId(), docId, yjsStateStore);
                    broadcaster.sendCursorSnapshot(session.getId(), docId, cursorPresenceRegistry.snapshot(docId));
                
                }
                case "LOCK_ACQUIRE", "LOCK_RENEW" -> {
                    String docId = root.path("documentId").asText("").trim();
                    String blockId = root.path("blockId").asText("").trim();
                    if (docId.isBlank() || blockId.isBlank()) {
                        broadcaster.sendConflict(
                                session.getId(),
                                "INVALID_LOCK_PAYLOAD",
                                "documentId and blockId are required",
                                null
                        );
                        break;
                    }
                    sessionRegistry.subscribe(docId, session.getId());
                    lockService.acquireLock(
                            docId,
                            blockId,
                            userId,
                            session.getId(),
                            root.path("allowSameUserTabTakeover").asBoolean(false)
                    );
                    broadcaster.sendSnapshot(session.getId(), docId, lockService.getSnapshot(docId));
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
                    String blockId = root.path("blockId").asText("").trim();
                    if (blockId.isBlank()) {
                        blockId = "root";
                    }
                    String clientId = root.path("clientId").asText("");
                    if (docId.isBlank() || updateBase64.isBlank()) {
                        broadcaster.sendConflict(session.getId(), "INVALID_YJS_PAYLOAD", "documentId and updateBase64 are required", null);
                        break;
                    }
                    byte[] decoded;
                    try {
                        decoded = Base64.getDecoder().decode(updateBase64);
                    } catch (IllegalArgumentException ex) {
                        broadcaster.sendConflict(session.getId(), "INVALID_BASE64", "updateBase64 must be valid Base64", null);
                        break;
                    }
                    if (decoded.length > 262_144) {
                        broadcaster.sendConflict(session.getId(), "PAYLOAD_TOO_LARGE", "Yjs update exceeds maximum allowed size", null);
                        break;
                    }
                    sessionRegistry.subscribe(docId, session.getId());
                    yjsStateStore.append(docId, blockId, updateBase64, clientId, userId);
                    crdtPersistenceWorker.enqueue(
                            docId,
                            decoded,
                            userId,
                            userId,
                            userId,
                            "ws-client"
                    );
                    broadcaster.broadcastYjsUpdate(docId, blockId, updateBase64, clientId, userId, session.getId());
                }
                case "CURSOR_UPDATE" -> {
                    String docId = root.path("documentId").asText("").trim();
                    String blockId = root.path("blockId").asText("").trim();
                    if (docId.isBlank()) {
                        broadcaster.sendConflict(session.getId(), "INVALID_CURSOR_PAYLOAD", "documentId is required", null);
                        break;
                    }
                    int anchor = root.path("anchor").asInt(0);
                    int focus = root.path("focus").asInt(anchor);
                    String color = root.path("color").asText("");
                    String displayName = extractDisplayName(session, userId);
                    sessionRegistry.subscribe(docId, session.getId());
                    CursorPresenceState state = CursorPresenceState.of(
                            docId, blockId, userId, displayName, anchor, focus, color
                    );
                    cursorPresenceRegistry.upsert(session.getId(), state);
                    broadcaster.broadcastCursorUpdate(state, session.getId());
                }
                case "CURSOR_CLEAR" -> {
                    String docId = root.path("documentId").asText("").trim();
                    if (docId.isBlank()) {
                        cursorPresenceRegistry.removeSessionEverywhere(
                                session.getId(),
                                (clearedDocId, removed) -> broadcaster.broadcastCursorClear(
                                        clearedDocId, removed.userId(), "BLUR", session.getId()
                                )
                        );
                    } else {
                        cursorPresenceRegistry.clearSession(docId, session.getId())
                                .ifPresent(removed -> broadcaster.broadcastCursorClear(
                                        docId, removed.userId(), "BLUR", session.getId()
                                ));
                    }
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
        cleanupSession(session, "WS_DISCONNECT_" + status.getCode());
    }

    @Override
    public void handleTransportError(WebSocketSession session, @Nullable Throwable exception) {
        cleanupSession(session, "WS_TRANSPORT_ERROR");
    }

    private void cleanupSession(WebSocketSession session, String reason) {
        String sessionId = session.getId();
        Set<String> candidateDocs = new HashSet<>();
        cursorPresenceRegistry.removeSessionEverywhere(
                sessionId,
                (docId, removed) -> {
                    candidateDocs.add(docId);
                    broadcaster.broadcastCursorClear(docId, removed.userId(), reason, sessionId);
                }
        );
        lockService.releaseLocksForSession(sessionId, reason);
        yjsStateStore.releaseInitializerForSession(sessionId);
        sessionRegistry.unregister(sessionId);
        for (String docId : candidateDocs) {
            if (cursorPresenceRegistry.snapshot(docId).isEmpty()) {
                crdtPersistenceWorker.flushOnLastDisconnect(docId);
            }
        }
    }

    private String extractAuthenticatedUserId(WebSocketSession session) {
        Object attr = session.getAttributes().get("userId");
        if (attr != null && !attr.toString().isBlank()) {
            return attr.toString();
        }
        return session.getPrincipal() != null ? session.getPrincipal().getName() : "anonymous";
    }

    private String extractDisplayName(WebSocketSession session, String fallbackUserId) {
        for (String key : new String[]{"displayName", "name", "userName", "email"}) {
            Object val = session.getAttributes().get(key);
            if (val != null && !val.toString().isBlank()) {
                return val.toString();
            }
        }
        return fallbackUserId;
    }
}
