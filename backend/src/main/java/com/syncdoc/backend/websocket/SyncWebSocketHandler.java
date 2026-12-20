package com.syncdoc.backend.websocket;

import com.syncdoc.backend.service.DocUpdatePersistenceService;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PongMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

@Component
public class SyncWebSocketHandler extends AbstractWebSocketHandler {

    private final SyncRoomManager roomManager;
    private final BlockLockService blockLockService;
    private final DocUpdatePersistenceService persistenceService;

    public SyncWebSocketHandler(
            SyncRoomManager roomManager,
            BlockLockService blockLockService,
            DocUpdatePersistenceService persistenceService) {
        this.roomManager = roomManager;
        this.blockLockService = blockLockService;
        this.persistenceService = persistenceService;
    }

    @Override
    public void afterConnectionEstablished(@NonNull WebSocketSession session) {
        Long docId = (Long) session.getAttributes().get("docNumericId");
        String userEmail = (String) session.getAttributes().get("userEmail");
        if (docId == null) {
            return;
        }
        roomManager.join(docId, session);
        roomManager.broadcastText(
                docId,
                session,
                "{\"type\":\"presence:join\",\"user\":\"" + userEmail + "\",\"peers\":" + roomManager.participantCount(docId) + "}");
    }

    @Override
    protected void handleBinaryMessage(@NonNull WebSocketSession session, @NonNull BinaryMessage message) {
        Long docId = (Long) session.getAttributes().get("docNumericId");
        String userEmail = (String) session.getAttributes().get("userEmail");
        if (docId == null) {
            return;
        }
        byte[] bytes = new byte[message.getPayload().remaining()];
        message.getPayload().get(bytes);

        roomManager.broadcastBinary(docId, session, message.getPayload());
        persistenceService.enqueueDelta(docId, userEmail, bytes);
    }

    @Override
    protected void handleTextMessage(@NonNull WebSocketSession session, @NonNull TextMessage message) {
        Long docId = (Long) session.getAttributes().get("docNumericId");
        String payload = message.getPayload();
        if ("{\"type\":\"ping\"}".equals(payload)) {
            synchronized (session) {
                try {
                    session.sendMessage(new TextMessage("{\"type\":\"pong\"}"));
                } catch (Exception ignored) {
                }
            }
            return;
        }
        if (docId != null) {
            roomManager.broadcastText(docId, session, payload);
        }
    }

    @Override
    protected void handlePongMessage(@NonNull WebSocketSession session, @NonNull PongMessage message) {
    }

    @Override
    public void afterConnectionClosed(@NonNull WebSocketSession session, @NonNull CloseStatus status) {
        Long docId = (Long) session.getAttributes().get("docNumericId");
        String userEmail = (String) session.getAttributes().get("userEmail");
        if (docId != null) {
            roomManager.leave(docId, session);
            if (userEmail != null) {
                blockLockService.releaseAllForUser(docId, userEmail);
            }
            roomManager.broadcastText(
                    docId,
                    session,
                    "{\"type\":\"presence:leave\",\"user\":\"" + userEmail + "\",\"peers\":" + roomManager.participantCount(docId) + "}");
        }
    }
}
