package com.syncdoc.backend.websocket;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

@Component
public class SyncRoomManager {

    private final ConcurrentHashMap<Long, Set<WebSocketSession>> rooms = new ConcurrentHashMap<>();

    public void join(Long docId, WebSocketSession session) {
        rooms.computeIfAbsent(docId, k -> new CopyOnWriteArraySet<>()).add(session);
    }

    public void leave(Long docId, WebSocketSession session) {
        Set<WebSocketSession> sessions = rooms.get(docId);
        if (sessions != null) {
            sessions.remove(session);
            if (sessions.isEmpty()) {
                rooms.remove(docId);
            }
        }
    }

    public void broadcastBinary(Long docId, WebSocketSession sender, ByteBuffer payload) {
        Set<WebSocketSession> sessions = rooms.get(docId);
        if (sessions == null) {
            return;
        }
        for (WebSocketSession peer : sessions) {
            if (!peer.isOpen() || peer.getId().equals(sender.getId())) {
                continue;
            }
            synchronized (peer) {
                try {
                    peer.sendMessage(new BinaryMessage(payload.duplicate()));
                } catch (IOException ignored) {
                }
            }
        }
    }

    public void broadcastText(Long docId, WebSocketSession sender, String json) {
        Set<WebSocketSession> sessions = rooms.get(docId);
        if (sessions == null) {
            return;
        }
        TextMessage message = new TextMessage(json);
        for (WebSocketSession peer : sessions) {
            if (!peer.isOpen() || peer.getId().equals(sender.getId())) {
                continue;
            }
            synchronized (peer) {
                try {
                    peer.sendMessage(message);
                } catch (IOException ignored) {
                }
            }
        }
    }

    public int participantCount(Long docId) {
        Set<WebSocketSession> sessions = rooms.get(docId);
        return sessions == null ? 0 : sessions.size();
    }
}
