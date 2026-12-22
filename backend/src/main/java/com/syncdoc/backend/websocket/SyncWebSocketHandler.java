package com.syncdoc.backend.websocket;

import com.syncdoc.backend.entity.DocUpdate;
import com.syncdoc.backend.service.CrdtPersistenceWorker;
import com.syncdoc.backend.service.DocUpdatePersistenceService;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.BinaryWebSocketHandler;

@Component
public class SyncWebSocketHandler extends BinaryWebSocketHandler {

    private final SyncRoomManager roomManager;
    private final DocUpdatePersistenceService persistenceService;
    private final CrdtPersistenceWorker persistenceWorker;

    public SyncWebSocketHandler(
            SyncRoomManager roomManager,
            DocUpdatePersistenceService persistenceService,
            CrdtPersistenceWorker persistenceWorker
    ) {
        this.roomManager = roomManager;
        this.persistenceService = persistenceService;
        this.persistenceWorker = persistenceWorker;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        String docId = (String) session.getAttributes().get("docId");
        if (docId == null || docId.isBlank()) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        roomManager.join(docId, session);

        List<DocUpdate> backlog = persistenceService.loadDeltasAfter(docId, 0L);
        for (DocUpdate item : backlog) {
            if (session.isOpen()) {
                session.sendMessage(new BinaryMessage(item.getDeltaPayload()));
            }
        }
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        String docId = (String) session.getAttributes().get("docId");
        if (docId == null || docId.isBlank()) {
            return;
        }

        String userId = String.valueOf(session.getAttributes().getOrDefault("userId", "unknown"));
        String email = String.valueOf(session.getAttributes().getOrDefault("email", "unknown"));
        String authorEmail = "unknown".equals(email) ? userId : email;

        byte[] delta = new byte[message.getPayload().remaining()];
        message.getPayload().get(delta);

        // 1. Live fan-out first (sender excluded)
        roomManager.broadcastExcludingSender(docId, session, delta);

        // 2. Debounced persistence to MySQL doc_updates
        persistenceWorker.enqueue(
                docId,
                delta,
                email,
                authorEmail,
                "ws-client"
        );
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String docId = (String) session.getAttributes().get("docId");
        if (docId == null || docId.isBlank()) {
            return;
        }

        roomManager.leave(docId, session);

        // Last client disconnect hone par pending CRDT buffer flush karo
        if (roomManager.isRoomEmpty(docId)) {
            persistenceWorker.flushOnLastDisconnect(docId);
        }
    }
}
