package com.syncdoc.backend.websocket;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class SyncRoomManager {

    private final ConcurrentHashMap<String, Set<WebSocketSession>> rooms = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, String>> presenceByDoc =
            new ConcurrentHashMap<>();

    public void join(String docId, String userEmail, WebSocketSession session) {
        rooms.computeIfAbsent(docId, ignored -> ConcurrentHashMap.newKeySet()).add(session);
        presenceByDoc
                .computeIfAbsent(docId, ignored -> new ConcurrentHashMap<>())
                .put(session.getId(), userEmail);
    }

    public void leave(String docId, WebSocketSession session) {
        Set<WebSocketSession> sessions = rooms.get(docId);
        if (sessions != null) {
            sessions.remove(session);
            if (sessions.isEmpty()) {
                rooms.remove(docId, sessions);
            }
        }
        ConcurrentHashMap<String, String> users = presenceByDoc.get(docId);
        if (users != null) {
            users.remove(session.getId());
            if (users.isEmpty()) {
                presenceByDoc.remove(docId, users);
            }
        }
    }

    public boolean isRoomEmpty(String docId) {
        Set<WebSocketSession> sessions = rooms.get(docId);
        return sessions == null || sessions.isEmpty();
    }

    public List<String> onlineUsers(String docId) {
        ConcurrentHashMap<String, String> users = presenceByDoc.get(docId);
        if (users == null || users.isEmpty()) {
            return List.of();
        }
        return users.values().stream().distinct().sorted().toList();
    }

    public void sendText(WebSocketSession session, String jsonPayload) {
        if (!session.isOpen()) {
            return;
        }
        try {
            synchronized (session) {
                session.sendMessage(new TextMessage(jsonPayload));
            }
        } catch (IOException ignored) {
            // Handled by transport close/error lifecycle
        }
    }

    public void broadcastText(String docId, String jsonPayload) {
        Set<WebSocketSession> sessions = rooms.get(docId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        for (WebSocketSession peer : sessions) {
            sendText(peer, jsonPayload);
        }
    }
}
