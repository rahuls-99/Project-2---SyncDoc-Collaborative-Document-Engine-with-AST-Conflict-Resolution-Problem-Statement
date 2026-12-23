package com.syncdoc.backend.websocket;
import com.syncdoc.backend.service.BlockLockModels.LockBroadcastEvent;
import com.syncdoc.backend.service.BlockLockModels.LockOutcomeStatus;
import com.syncdoc.backend.service.BlockLockModels.LockResult;
import com.syncdoc.backend.service.BlockLockModels.LockSnapshotItem;
import com.syncdoc.backend.service.BlockLockService;
import com.syncdoc.backend.service.CrdtPersistenceWorker;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
@Component
public class SyncWebSocketHandler extends AbstractWebSocketHandler {
    private static final Pattern TYPE_PATTERN = Pattern.compile("\"type\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern BLOCK_ID_PATTERN = Pattern.compile("\"blockId\"\\s*:\\s*\"([^\"]+)\"");
    private final SyncRoomManager roomManager;
    private final BlockLockService blockLockService;
    private final CrdtPersistenceWorker persistenceWorker;
    public SyncWebSocketHandler(
            SyncRoomManager roomManager,
            BlockLockService blockLockService,
            CrdtPersistenceWorker persistenceWorker
    ) {
        this.roomManager = roomManager;
        this.blockLockService = blockLockService;
        this.persistenceWorker = persistenceWorker;
    }
    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String docId = (String) session.getAttributes().get("docId");
        String email = (String) session.getAttributes().get("email");
        roomManager.join(docId, email, session);
        LockBroadcastEvent snapshot = new LockBroadcastEvent(
                "LOCK_SNAPSHOT",
                docId,
                null,
                "SNAPSHOT",
                null,
                blockLockService.snapshot(docId)
        );
        roomManager.sendText(session, toJson(snapshot));
    }
    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        String docId = (String) session.getAttributes().get("docId");
        String email = (String) session.getAttributes().get("email");
        ByteBuffer payload = message.getPayload();
        byte[] bytes = new byte[payload.remaining()];
        payload.get(bytes);
        persistenceWorker.enqueue(docId, bytes, email, email, "ws-client");
    }
    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String docId = (String) session.getAttributes().get("docId");
        String email = (String) session.getAttributes().get("email");
        String payload = message.getPayload();
        String type = extractString(TYPE_PATTERN, payload);
        String blockId = extractString(BLOCK_ID_PATTERN, payload);
        if (type == null || blockId == null || blockId.isBlank()) {
            return;
        }
        if ("LOCK_BLOCK".equals(type)) {
            LockResult result = blockLockService.acquireOrRenew(
                    docId, blockId, email, email, session.getId()
            );
            handleAcquireResult(docId, session, result);
        } else if ("UNLOCK_BLOCK".equals(type)) {
            LockResult result = blockLockService.release(docId, blockId, email);
            handleReleaseResult(docId, session, result);
        }
    }
    private void handleAcquireResult(String docId, WebSocketSession requester, LockResult result) {
        if (result.status() == LockOutcomeStatus.CONFLICT) {
            LockBroadcastEvent conflict = new LockBroadcastEvent(
                    "LOCK_CONFLICT",
                    docId,
                    result.blockId(),
                    result.status().name(),
                    result.currentLock() != null ? LockSnapshotItem.from(result.currentLock()) : null,
                    blockLockService.snapshot(docId)
            );
            roomManager.sendText(requester, toJson(conflict));
            return;
        }
        if (result.stateChanged()) {
            LockBroadcastEvent update = new LockBroadcastEvent(
                    "LOCK_STATE",
                    docId,
                    result.blockId(),
                    result.status().name(),
                    result.currentLock() != null ? LockSnapshotItem.from(result.currentLock()) : null,
                    blockLockService.snapshot(docId)
            );
            roomManager.broadcastText(docId, toJson(update));
        }
    }
    private void handleReleaseResult(String docId, WebSocketSession requester, LockResult result) {
        if (result.status() == LockOutcomeStatus.NOT_OWNER) {
            LockBroadcastEvent denied = new LockBroadcastEvent(
                    "LOCK_CONFLICT",
                    docId,
                    result.blockId(),
                    result.status().name(),
                    result.currentLock() != null ? LockSnapshotItem.from(result.currentLock()) : null,
                    blockLockService.snapshot(docId)
            );
            roomManager.sendText(requester, toJson(denied));
            return;
        }
        if (result.stateChanged()) {
            LockBroadcastEvent update = new LockBroadcastEvent(
                    "LOCK_STATE",
                    docId,
                    result.blockId(),
                    result.status().name(),
                    null,
                    blockLockService.snapshot(docId)
            );
            roomManager.broadcastText(docId, toJson(update));
        }
    }
    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String docId = (String) session.getAttributes().get("docId");
        roomManager.leave(docId, session);
        List<String> released = blockLockService.releaseBySession(docId, session.getId());
        if (!released.isEmpty()) {
            LockBroadcastEvent update = new LockBroadcastEvent(
                    "LOCK_STATE",
                    docId,
                    released.get(released.size() - 1),
                    "SESSION_RELEASED",
                    null,
                    blockLockService.snapshot(docId)
            );
            roomManager.broadcastText(docId, toJson(update));
        }
    }
    private static String extractString(Pattern pattern, String text) {
        if (text == null) {
            return null;
        }
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }
    private static String toJson(LockBroadcastEvent event) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\"type\":").append(jsonStr(event.type()))
          .append(",\"docId\":").append(jsonStr(event.docId()))
          .append(",\"blockId\":").append(jsonStr(event.blockId()))
          .append(",\"status\":").append(jsonStr(event.status()))
          .append(",\"lock\":");
        if (event.lock() == null) {
            sb.append("null");
        } else {
            LockSnapshotItem l = event.lock();
            sb.append("{\"blockId\":").append(jsonStr(l.blockId()))
              .append(",\"holderUserId\":").append(jsonStr(l.holderUserId()))
              .append(",\"senderEmail\":").append(jsonStr(l.senderEmail()))
              .append(",\"acquiredAt\":").append(jsonStr(l.acquiredAt() != null ? l.acquiredAt().toString() : null))
              .append(",\"expiresAt\":").append(jsonStr(l.expiresAt() != null ? l.expiresAt().toString() : null))
              .append("}");
        }
        sb.append(",\"locks\":[");
        List<LockSnapshotItem> locks = event.locks();
        if (locks != null) {
            for (int i = 0; i < locks.size(); i++) {
                if (i > 0) sb.append(',');
                LockSnapshotItem l = locks.get(i);
                sb.append("{\"blockId\":").append(jsonStr(l.blockId()))
                  .append(",\"holderUserId\":").append(jsonStr(l.holderUserId()))
                  .append(",\"senderEmail\":").append(jsonStr(l.senderEmail()))
                  .append(",\"acquiredAt\":").append(jsonStr(l.acquiredAt() != null ? l.acquiredAt().toString() : null))
                  .append(",\"expiresAt\":").append(jsonStr(l.expiresAt() != null ? l.expiresAt().toString() : null))
                  .append("}");
            }
        }
        sb.append("]}");
        return sb.toString();
    }
    private static String jsonStr(String value) {
        if (value == null) return "null";
        return "\"" + value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r") + "\"";
    }
}