package com.syncdoc.backend.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.syncdoc.backend.service.BlockLockModels.LockDecision;
import com.syncdoc.backend.service.BlockLockModels.LockDeniedPayload;
import com.syncdoc.backend.service.BlockLockModels.LockEntry;
import com.syncdoc.backend.service.BlockLockModels.LockSnapshotPayload;
import com.syncdoc.backend.service.BlockLockModels.LockStatePayload;
import com.syncdoc.backend.service.BlockLockService;
import com.syncdoc.backend.service.CrdtPersistenceWorker;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

@Component
public class SyncWebSocketHandler extends AbstractWebSocketHandler {

    private final SyncRoomManager roomManager;
    private final CrdtPersistenceWorker persistenceWorker;
    private final BlockLockService blockLockService;
    private final ObjectMapper objectMapper;

    public SyncWebSocketHandler(
            SyncRoomManager roomManager,
            CrdtPersistenceWorker persistenceWorker,
            BlockLockService blockLockService,
            ObjectMapper objectMapper
    ) {
        this.roomManager = roomManager;
        this.persistenceWorker = persistenceWorker;
        this.blockLockService = blockLockService;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        String docId = extractDocId(session);
        roomManager.join(docId, session);

        List<LockEntry> activeLocks = blockLockService.snapshot(docId);
        String snapshotJson = objectMapper.writeValueAsString(
                new LockSnapshotPayload("LOCK_SNAPSHOT", docId, activeLocks)
        );
        roomManager.sendText(session, snapshotJson);
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        String docId = extractDocId(session);
        String userId = attrAsString(session, "userId");
        String email = attrAsString(session, "userEmail");
        String authorEmail = attrAsString(session, "authorEmail");
        byte[] payload = new byte[message.getPayload().remaining()];
        message.getPayload().get(payload);

        persistenceWorker.enqueue(docId, payload, userId, email, authorEmail, "ws-client");
        roomManager.broadcastBinary(docId, payload, session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String docId = extractDocId(session);
        String callerUserId = attrAsString(session, "userId");
        String senderEmail = attrAsString(session, "userEmail");

        JsonNode root = objectMapper.readTree(message.getPayload());
        String type = root.path("type").asText("");
        String blockId = root.path("blockId").asText("");
        if (blockId.isBlank()) {
            return;
        }

        switch (type) {
            case "LOCK_BLOCK" -> {
                LockDecision decision = blockLockService.lockBlock(
                        docId,
                        blockId,
                        callerUserId,
                        senderEmail,
                        session.getId()
                );
                switch (decision.outcome()) {
                    case GRANTED, RENEWED -> {
                        if (decision.stateChanged()) {
                            String stateJson = objectMapper.writeValueAsString(
                                    new LockStatePayload("LOCK_STATE", docId, blockId, "LOCKED", decision.activeLock())
                            );
                            roomManager.broadcastText(docId, stateJson, null);
                        } else {
                            String ackJson = objectMapper.writeValueAsString(
                                    new LockStatePayload("LOCK_STATE", docId, blockId, "LOCKED", decision.activeLock())
                            );
                            roomManager.sendText(session, ackJson);
                        }
                    }
                    case DENIED -> {
                        LockEntry holder = decision.activeLock();
                        String deniedJson = objectMapper.writeValueAsString(
                                new LockDeniedPayload(
                                        "LOCK_DENIED",
                                        docId,
                                        blockId,
                                        holder != null ? holder.holderUserId() : null,
                                        holder != null ? holder.senderEmail() : null,
                                        holder != null ? holder.expiresAt() : null
                                )
                        );
                        roomManager.sendText(session, deniedJson);
                    }
                    default -> {}
                }
            }
            case "UNLOCK_BLOCK" -> {
                LockDecision decision = blockLockService.unlockBlock(
                        docId,
                        blockId,
                        callerUserId,
                        session.getId()
                );
                if (decision.stateChanged()) {
                    String stateJson = objectMapper.writeValueAsString(
                            new LockStatePayload("LOCK_STATE", docId, blockId, "UNLOCKED", null)
                    );
                    roomManager.broadcastText(docId, stateJson, null);
                }
            }
            default -> {}
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        String docId = extractDocId(session);
        List<LockEntry> released = blockLockService.releaseBySession(docId, session.getId());
        for (LockEntry entry : released) {
            String stateJson = objectMapper.writeValueAsString(
                    new LockStatePayload("LOCK_STATE", docId, entry.blockId(), "UNLOCKED", null)
            );
            roomManager.broadcastText(docId, stateJson, session.getId());
        }

        roomManager.leave(docId, session);
        if (roomManager.isRoomEmpty(docId)) {
            persistenceWorker.flushOnLastDisconnect(docId);
            blockLockService.clearDocument(docId);
        }
    }

    private String extractDocId(WebSocketSession session) {
        Object attr = session.getAttributes().get("docId");
        if (attr != null) {
            return attr.toString();
        }
        String path = session.getUri() != null ? session.getUri().getPath() : "";
        int idx = path.lastIndexOf('/');
        return idx >= 0 ? path.substring(idx + 1) : path;
    }

    private String attrAsString(WebSocketSession session, String key) {
        Object val = session.getAttributes().get(key);
        return val != null ? val.toString() : "";
    }
}
