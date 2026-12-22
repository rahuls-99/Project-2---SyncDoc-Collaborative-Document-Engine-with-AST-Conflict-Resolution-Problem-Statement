package com.syncdoc.backend.websocket;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.WebSocketSession;

@Component
public class SyncRoomManager {

    private final ConcurrentHashMap<String, Set<WebSocketSession>> rooms = new ConcurrentHashMap<>();

    public void join(String docId, WebSocketSession session) {
        rooms.computeIfAbsent(docId, k -> ConcurrentHashMap.newKeySet()).add(session);
    }

    public void leave(String docId, WebSocketSession session) {
        rooms.computeIfPresent(docId, (key, peers) -> {
            peers.remove(session);
            return peers.isEmpty() ? null : peers;
        });
    }

    public boolean isRoomEmpty(String docId) {
        Set<WebSocketSession> sessions = rooms.get(docId);
        return sessions == null || sessions.isEmpty();
    }

    public void broadcastExcludingSender(String docId, WebSocketSession sender, byte[] payload) {
        Set<WebSocketSession> peers = rooms.get(docId);
        if (peers == null || peers.isEmpty()) {
            return;
        }
        BinaryMessage message = new BinaryMessage(payload);
        for (WebSocketSession peer : peers) {
            if (peer.isOpen() && !peer.getId().equals(sender.getId())) {
                try {
                    synchronized (peer) {
                        peer.sendMessage(message);
                    }
                } catch (IOException ignored) {
                    leave(docId, peer);
                }
            }
        }
    }
}
